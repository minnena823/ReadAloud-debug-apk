package com.nena.readaloud

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import java.util.concurrent.ConcurrentHashMap
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class Speaker(val sid: Int, val name: String, val lang: String)

class VoiceModel(
    val id: String, val name: String, val type: String, val langs: List<String>,
    val size: String, val desc: String, val speakers: List<Speaker> = emptyList()
)

interface TtsVoice {
    val id: String
    fun generate(text: String, sid: Int, speed: Float): Pair<FloatArray, Int>
    fun release()
}

class PlusVoice(override val id: String, private var handle: Long, private val sr: Int, private val baseLen: Float, private val info: String = "") : TtsVoice {
    private val lock = ReentrantLock()
    private var okOnce = false

    override fun generate(text: String, sid: Int, speed: Float): Pair<FloatArray, Int> = lock.withLock {
        if (handle == 0L) throw IllegalStateException("音库已释放")
        val ls = (baseLen / speed).coerceIn(0.5f, 2.5f)
        try {
            val r = Pair(PiperPlusNative.synth(handle, text, sid, ls), sr)
            if (r.first.isEmpty() || sr <= 0) {
                val msg = "piper-plus 合成返回了空音频(采样率 " + sr + ",样本数 " + r.first.size + ")。声音编号 " + sid +
                    ",length_scale " + ls + "。\n" + info
                Voices.appCtx?.let { Voices.recordError(it, "合成结果为空", msg) }
                throw IllegalStateException(msg)
            }
            if (!okOnce) {
                okOnce = true
                Voices.clearMarker()
            }
            r
        } catch (e: Throwable) {
            throw IllegalStateException(Voices.describe(e))
        }
    }

    override fun release() {
        lock.withLock {
            if (handle != 0L) {
                PiperPlusNative.free(handle)
                handle = 0L
            }
        }
    }
}

class SherpaVoice(
    override val id: String, private val tts: OfflineTts, private val info: String = "",
    private val keys: Set<String>? = null, private val maxKey: Int = 1, private val hasFst: Boolean = false
) : TtsVoice {
    private val keepPunct = "，。！？、；：,.!?;:…—"

    private fun clean(text: String): String {
        val ks = keys ?: return if (text.any { it.isLetterOrDigit() }) text else ""
        val low = text.lowercase()
        val sb = StringBuilder()
        var core = 0
        var i = 0
        while (i < text.length) {
            var matched = 0
            var l = minOf(maxKey, low.length - i)
            while (l >= 1) {
                if (ks.contains(low.substring(i, i + l))) {
                    matched = l
                    break
                }
                l--
            }
            if (matched > 0) {
                sb.append(text, i, i + matched)
                core += matched
                i += matched
            } else {
                val ch = text[i]
                if (hasFst && ch.isDigit()) {
                    sb.append(ch)
                    core++
                } else if (keepPunct.indexOf(ch) >= 0) {
                    sb.append(ch)
                }
                i++
            }
        }
        return if (core > 0) sb.toString() else ""
    }

    private val lock = ReentrantLock()
    private var okOnce = false
    private val nSpk: Int = try {
        tts.numSpeakers()
    } catch (e: Throwable) {
        0
    }

    override fun generate(text: String, sid: Int, speed: Float): Pair<FloatArray, Int> = lock.withLock {
        val s = if (nSpk > 0 && (sid < 0 || sid >= nSpk)) 0 else sid
        val cleaned = clean(text)
        if (cleaned.isEmpty()) {
            val sr0 = try {
                tts.sampleRate()
            } catch (e: Throwable) {
                22050
            }
            return@withLock Pair(FloatArray(maxOf(sr0 / 5, 1)), sr0)
        }
        val fin = java.util.concurrent.atomic.AtomicBoolean(false)
        val wd = Thread {
            try {
                Thread.sleep(20000)
                if (!fin.get()) Voices.watchdog(id, text)
            } catch (e: InterruptedException) {
            }
        }
        wd.isDaemon = true
        wd.start()
        try {
            val a = tts.generate(text = cleaned, sid = s, speed = speed)
            if (a.samples.isEmpty() || a.sampleRate <= 0) {
                val msg = "合成返回了空音频(采样率 " + a.sampleRate + ",样本数 " + a.samples.size + ")。声音编号 " + s +
                    ",语速 " + speed + "。\n" + info
                Voices.appCtx?.let { Voices.recordError(it, "合成结果为空", msg) }
                throw IllegalStateException(msg)
            }
            if (!okOnce) {
                okOnce = true
                Voices.clearMarker()
            }
            Pair(a.samples, a.sampleRate)
        } catch (e: Throwable) {
            throw IllegalStateException(Voices.describe(e))
        } finally {
            fin.set(true)
            wd.interrupt()
        }
    }

    override fun release() {
        lock.withLock {
            try {
                tts.release()
            } catch (e: Throwable) {
            }
        }
    }
}

object Voices {
    const val DEFAULT_MIRROR = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"

    private val kokoroSpeakers = listOf(
        Speaker(47, "晓晓 zf_xiaoxiao(女)", "zh"), Speaker(45, "晓贝 zf_xiaobei(女)", "zh"),
        Speaker(46, "晓妮 zf_xiaoni(女)", "zh"), Speaker(48, "晓伊 zf_xiaoyi(女)", "zh"),
        Speaker(50, "云希 zm_yunxi(男)", "zh"), Speaker(49, "云健 zm_yunjian(男)", "zh"),
        Speaker(51, "云夏 zm_yunxia(男)", "zh"), Speaker(52, "云扬 zm_yunyang(男)", "zh"),
        Speaker(37, "jf_alpha(女)", "ja"), Speaker(38, "jf_gongitsune(女)", "ja"),
        Speaker(39, "jf_nezumi(女)", "ja"), Speaker(40, "jf_tebukuro(女)", "ja"),
        Speaker(41, "jm_kumo(男)", "ja"),
        Speaker(3, "af_heart(女)", "en"), Speaker(2, "af_bella(女)", "en"), Speaker(6, "af_nicole(女)", "en"),
        Speaker(9, "af_sarah(女)", "en"), Speaker(11, "am_adam(男)", "en"), Speaker(16, "am_michael(男)", "en"),
        Speaker(21, "bf_emma(英式女)", "en"), Speaker(26, "bm_george(英式男)", "en")
    )

    private val all = listOf(
        VoiceModel(
            "kokoro-multi-lang-v1_0", "Kokoro 多语种 v1.0", "kokoro", listOf("zh", "en", "ja"), "约 330MB 以上",
            "中文和英文效果最好,有 8 个中文声音。日语声音为实验性,假名朗读尚可,汉字读音可能不准。",
            kokoroSpeakers
        ),
        VoiceModel(
            "piperplus-tsukuyomi-chan", "piper-plus 日语(つくよみちゃん)", "piperplus", listOf("ja"),
            "模型约 40MB + 词典约 23MB(下载后解压约 100MB)",
            "专门的日语读音处理(OpenJTalk),汉字读音和语调远好于 Kokoro 的日语。需要联网到 HuggingFace 下载;声音来自つくよみちゃん语料,公开分享时请按官方要求署名「Piper Plus:つくよみちゃん」。"
        ),
        VoiceModel(
            "vits-melo-tts-zh_en", "MeloTTS 中英", "vits", listOf("zh", "en"), "约 163MB",
            "单一声音,中英混读自然,体积适中。"
        ),
        VoiceModel(
            "vits-piper-zh_CN-chaowen-medium", "Piper 中文 chaowen", "vits", listOf("zh"), "约 60-80MB",
            "轻量中文声音,速度快。"
        ),
        VoiceModel(
            "vits-piper-zh_CN-xiao_ya-medium", "Piper 中文 xiao_ya", "vits", listOf("zh"), "约 60-80MB",
            "轻量中文女声。"
        ),
        VoiceModel(
            "sherpa-onnx-vits-zh-ll", "VITS 中文 5 声音(ll)", "vits", listOf("zh"), "约 113MB",
            "5 个中文声音,支持数字、日期、电话号码读法。带词典和分词,断句比 Piper 中文更自然。",
            listOf(Speaker(0, "声音 1", "zh"), Speaker(1, "声音 2", "zh"), Speaker(2, "声音 3", "zh"), Speaker(3, "声音 4", "zh"), Speaker(4, "声音 5", "zh"))
        ),
        VoiceModel(
            "vits-zh-hf-fanchen-wnj", "VITS 中文男声(wnj)", "vits", listOf("zh"), "约 114MB",
            "单一中文男声,带词典,16kHz。"
        ),
        VoiceModel(
            "vits-piper-en_US-amy-low", "Piper 英文 amy", "vits", listOf("en"), "约 60MB",
            "轻量英文女声。"
        ),
        VoiceModel(
            "vits-piper-en_US-ryan-high", "Piper 英文 ryan(高音质)", "vits", listOf("en"), "约 120MB",
            "英文男声,音质较高。"
        )
    )

    // 所有 Kokoro 音库排在最下面,其余保持原有相对顺序(sortedBy 是稳定排序)
    private val baseList: List<VoiceModel> = all.sortedBy {
        when {
            it.id == "sherpa-onnx-vits-zh-ll" || it.id == "vits-zh-hf-fanchen-wnj" -> -1
            it.type == "kokoro" -> 1
            else -> 0
        }
    }

    private fun orderIds(): List<String> =
        (appCtx?.getSharedPreferences("voices", Context.MODE_PRIVATE)?.getString("order", "") ?: "").split(",").filter { it.isNotEmpty() }

    fun setOrder(ctx: Context, shown: List<String>) {
        val rest = list.map { it.id }.filter { it !in shown }
        ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).edit().putString("order", (shown + rest).joinToString(",")).apply()
    }

    val list: List<VoiceModel>
        get() {
            val base = edgeModels() + baseList + onlineModels()
            val o = orderIds()
            if (o.isEmpty()) return base
            return base.withIndex().sortedBy { (i, m) ->
                val k = o.indexOf(m.id)
                if (k >= 0) k else if (m.id.startsWith("online:edge:")) -1000 + i else 1000 + i
            }.map { it.value }
        }

    fun isPiper(m: VoiceModel?): Boolean = m != null && (m.type == "piperplus" || m.id.startsWith("vits-piper"))

    fun polish(x: FloatArray, sr: Int, trimStart: Boolean, fadeInMs: Int, fadeOutMs: Int, tailThr: Float): FloatArray {
        if (x.size < sr / 10) return x
        var a = 0
        var b = x.size
        if (trimStart) {
            while (a < b && Math.abs(x[a]) < 0.01f) a++
            a = maxOf(0, a - sr / 100)
        }
        while (b > a && Math.abs(x[b - 1]) < tailThr) b--
        b = minOf(x.size, b + sr * 60 / 1000)
        if (b - a < sr / 10) return x
        val y = x.copyOfRange(a, b)
        val fi = minOf(sr * fadeInMs / 1000, y.size / 4)
        val fo = minOf(sr * fadeOutMs / 1000, y.size / 3)
        for (i in 0 until fi) y[i] *= (0.5f - 0.5f * Math.cos(Math.PI * i / fi).toFloat())
        for (i in 0 until fo) y[y.size - 1 - i] *= (0.5f - 0.5f * Math.cos(Math.PI * i / fo).toFloat())
        var sum = 0.0
        for (t in y) sum += Math.abs(t)
        val mean = sum / y.size
        if (mean > 0.0005) {
            var g = (0.085 / mean).toFloat().coerceIn(0.8f, 1.5f)
            var peak = 0f
            for (t in y) peak = maxOf(peak, Math.abs(t))
            if (peak * g > 0.97f) g = 0.97f / peak
            for (i in y.indices) y[i] *= g
        }
        return y
    }

    fun tailStretch(): Float {
        val c = appCtx ?: return 1.8f
        return c.getSharedPreferences("voices", Context.MODE_PRIVATE).getFloat("tail_stretch", 1.8f)
    }

    fun setTailStretch(ctx: Context, v: Float) {
        ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).edit().putFloat("tail_stretch", v).apply()
    }

    fun stretchTail(x: FloatArray, sr: Int, factor: Float): FloatArray {
        if (factor <= 1.05f) return x
        val tail = minOf(x.size / 2, sr * 280 / 1000)
        if (tail < sr / 20) return x
        val head = x.size - tail
        val st = wsola(x.copyOfRange(head, x.size), sr, factor)
        val out = FloatArray(head + st.size)
        System.arraycopy(x, 0, out, 0, head)
        System.arraycopy(st, 0, out, head, st.size)
        return out
    }

    private fun wsola(x: FloatArray, sr: Int, f: Float): FloatArray {
        val win = sr * 30 / 1000
        val hopS = win / 2
        val hopA = maxOf(1, (hopS / f).toInt())
        val tol = sr * 8 / 1000
        val outLen = (x.size * f).toInt() + win * 2
        val out = FloatArray(outLen)
        val norm = FloatArray(outLen)
        val hann = FloatArray(win) { (0.5 - 0.5 * Math.cos(2.0 * Math.PI * it / (win - 1))).toFloat() }
        var posA = 0
        var posS = 0
        var nat = 0
        var written = 0
        while (posS + win < outLen && posA + win + tol < x.size) {
            var best = posA
            if (posS > 0) {
                var bc = -Float.MAX_VALUE
                var d = -tol
                while (d <= tol) {
                    val s = posA + d
                    if (s >= 0 && s + win < x.size && nat + win < x.size) {
                        var c = 0f
                        var i = 0
                        while (i < win) {
                            c += x[s + i] * x[nat + i]
                            i += 4
                        }
                        if (c > bc) {
                            bc = c
                            best = s
                        }
                    }
                    d += 4
                }
            }
            if (best + win > x.size) break
            for (i in 0 until win) {
                out[posS + i] += x[best + i] * hann[i]
                norm[posS + i] += hann[i]
            }
            nat = best + hopS
            written = posS + win
            posA += hopA
            posS += hopS
        }
        val res = FloatArray(written)
        for (i in 0 until written) res[i] = out[i] / maxOf(norm[i], 0.2f)
        return res
    }

    fun rowOrder(): List<String> =
        (appCtx?.getSharedPreferences("voices", Context.MODE_PRIVATE)?.getString("row_order", "") ?: "").split(",").filter { it.isNotEmpty() }

    fun setRowOrder(ctx: Context, shown: List<String>) {
        val rest = rowOrder().filter { it !in shown }
        ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).edit().putString("row_order", (shown + rest).joinToString(",")).apply()
    }

    private fun logFile(ctx: Context) = File(ctx.filesDir, "voice_error_log.txt")

    fun errorLog(ctx: Context): String = try {
        val f = logFile(ctx)
        if (f.exists()) f.readText() else ""
    } catch (e: Exception) {
        ""
    }

    fun clearErrorLog(ctx: Context) {
        try {
            logFile(ctx).delete()
            errFile(ctx).delete()
        } catch (e: Exception) {
        }
    }

    fun pauseScale(): Float {
        val c = appCtx ?: return 1f
        return c.getSharedPreferences("voices", Context.MODE_PRIVATE).getFloat("pause_scale", 0f)
    }

    fun setPauseScale(ctx: Context, v: Float) {
        ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).edit().putFloat("pause_scale", v).apply()
    }

    private fun onlineArr(ctx: Context): org.json.JSONArray = try {
        org.json.JSONArray(ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).getString("online", "[]"))
    } catch (e: Exception) {
        org.json.JSONArray()
    }

    fun addOnline(ctx: Context, o: org.json.JSONObject) {
        val a = onlineArr(ctx)
        a.put(o)
        ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).edit().putString("online", a.toString()).apply()
    }

    fun removeOnline(ctx: Context, id: String) {
        val a = onlineArr(ctx)
        val b = org.json.JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") != id) b.put(a.getJSONObject(i))
        ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).edit().putString("online", b.toString()).apply()
    }

    private val EDGE = listOf(
        arrayOf("zh-CN-XiaoxiaoNeural", "Edge 晓晓(女)", "zh"),
        arrayOf("zh-CN-XiaoyiNeural", "Edge 晓伊(女)", "zh"),
        arrayOf("zh-CN-YunxiNeural", "Edge 云希(男)", "zh"),
        arrayOf("zh-CN-YunyangNeural", "Edge 云扬(男)", "zh"),
        arrayOf("zh-CN-YunjianNeural", "Edge 云健(男)", "zh"),
        arrayOf("ja-JP-NanamiNeural", "Edge Nanami 七海(女)", "ja"),
        arrayOf("ja-JP-KeitaNeural", "Edge Keita 圭太(男)", "ja"),
        arrayOf("en-US-AvaNeural", "Edge Ava(女)", "en"),
        arrayOf("en-US-EmmaNeural", "Edge Emma(女)", "en"),
        arrayOf("en-GB-SoniaNeural", "Edge Sonia 英式(女)", "en"),
        arrayOf("en-US-GuyNeural", "Edge Guy(男)", "en"),
        arrayOf("en-US-BrianNeural", "Edge Brian(男)", "en"),
        arrayOf("en-GB-RyanNeural", "Edge Ryan 英式(男)", "en")
    )

    fun edgeModels(): List<VoiceModel> = EDGE.map {
        VoiceModel("online:edge:" + it[0], it[1], "online", listOf(it[2]), "在线", "Edge TTS · " + it[0] + "。免密钥,需要联网,朗读的文字会发送给微软。")
    }

    fun onlineConfig(id: String): org.json.JSONObject? {
        if (id.startsWith("online:edge:")) {
            val vn = id.removePrefix("online:edge:")
            return org.json.JSONObject().put("id", id).put("kind", "edge").put("voice", vn).put("lang", vn.substringBefore('-'))
        }
        val c = appCtx ?: return null
        val a = onlineArr(c)
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") == id) return a.getJSONObject(i)
        return null
    }

    fun onlineModels(): List<VoiceModel> {
        val c = appCtx ?: return emptyList()
        val a = onlineArr(c)
        val out = ArrayList<VoiceModel>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val kind = when (o.optString("kind")) {
                "azure" -> "Azure 语音服务"
                "edge" -> "Edge TTS"
                "bcut" -> "必剪 BCUT TTS"
                "volc" -> "火山引擎"
                "voicevox" -> "VOICEVOX"
                "vitsapi" -> "vits-simple-api"
                "sovits" -> "GPT-SoVITS"
                else -> "OpenAI 兼容接口"
            }
            out.add(
                VoiceModel(
                    o.getString("id"), o.optString("name", "在线音库"), "online", listOf(o.optString("lang", "zh")), "在线",
                    kind + " · " + o.optString("voice") + "。需要联网,朗读的文字会发送给服务商。"
                )
            )
        }
        return out
    }

    fun find(id: String): VoiceModel? = list.firstOrNull { it.id == id }

    fun dir(ctx: Context, m: VoiceModel): File = File(File(ctx.filesDir, "voices"), m.id)

    fun dictDir(ctx: Context): File = File(File(ctx.filesDir, "voices"), "_dic")

    fun installed(ctx: Context, m: VoiceModel): Boolean =
        m.type == "online" || File(dir(ctx, m), ".ok").exists() && (m.type != "piperplus" || File(dictDir(ctx), "sys.dic").exists())

    fun delete(ctx: Context, m: VoiceModel) {
        if (m.type == "online") removeOnline(ctx, m.id)
        dir(ctx, m).deleteRecursively()
        for (k in listOf("zh", "ja", "en")) if (Prefs.voice(k) == m.id) Prefs.setVoice(k, "")
    }

    fun defaultSid(m: VoiceModel, key: String): Int =
        m.speakers.firstOrNull { it.lang == key }?.sid ?: 0

    @Volatile
    var busyId: String = ""

    private class Counting(i: InputStream, val onBytes: (Long) -> Unit) : FilterInputStream(i) {
        var n = 0L
        override fun read(): Int {
            val r = super.read()
            if (r >= 0) {
                n++
                onBytes(n)
            }
            return r
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val r = super.read(b, off, len)
            if (r > 0) {
                n += r
                onBytes(n)
            }
            return r
        }
    }

    private fun open(first: String): HttpURLConnection {
        var u = URL(first)
        var hops = 0
        while (true) {
            val conn = u.openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 30000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "curl/8.5.0")
            val code = conn.responseCode
            if (code in 300..399 && hops++ < 6) {
                val loc = conn.getHeaderField("Location") ?: throw IllegalStateException("重定向失败")
                u = URL(u, loc)
                conn.disconnect()
                continue
            }
            if (code != 200) throw IllegalStateException("下载失败 HTTP $code ($first)")
            return conn
        }
    }

    private fun fetchFile(url: String, dest: File, progress: (Long, Long) -> Unit) {
        val conn = open(url)
        val total = conn.contentLengthLong
        conn.inputStream.use { i ->
            dest.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                var n = 0L
                while (true) {
                    val r = i.read(buf)
                    if (r < 0) break
                    o.write(buf, 0, r)
                    n += r
                    progress(n, total)
                }
            }
        }
    }

    private fun downloadPlus(ctx: Context, m: VoiceModel, progress: (Long, Long) -> Unit) {
        var hf = Prefs.hfBase.trim().ifEmpty { "https://huggingface.co/" }
        if (!hf.endsWith("/")) hf += "/"
        val root = File(ctx.filesDir, "voices")
        root.mkdirs()
        if (!File(dir(ctx, m), ".ok").exists()) {
            val tmp = File(root, m.id + ".part")
            tmp.deleteRecursively()
            tmp.mkdirs()
            val base = hf + "ayousanz/piper-plus-tsukuyomi-chan/resolve/main/"
            fetchFile(base + "config.json", File(tmp, "config.json"), progress)
            fetchFile(base + "tsukuyomi-chan-6lang-fp16.onnx", File(tmp, "model.onnx"), progress)
            val target = dir(ctx, m)
            target.deleteRecursively()
            if (!tmp.renameTo(target)) throw IllegalStateException("保存失败")
            File(target, ".ok").writeText("1")
        }
        if (!File(dictDir(ctx), "sys.dic").exists()) {
            val part = File(root, "_dic.part")
            part.deleteRecursively()
            part.mkdirs()
            val partPath = part.canonicalPath
            val urls = listOf(
                "https://github.com/r9y9/open_jtalk/releases/download/v1.11.1/open_jtalk_dic_utf_8-1.11.tar.gz",
                "https://sourceforge.net/projects/open-jtalk/files/Dictionary/open_jtalk_dic-1.11/open_jtalk_dic_utf_8-1.11.tar.gz/download"
            )
            var lastErr = ""
            var ok = false
            for (u in urls) {
                try {
                    part.deleteRecursively()
                    part.mkdirs()
                    val conn = open(u)
                    val total = conn.contentLengthLong
                    val counting = Counting(conn.inputStream) { progress(it, total) }
                    TarArchiveInputStream(GzipCompressorInputStream(BufferedInputStream(counting, 1 shl 16))).use { tar ->
                        while (true) {
                            val e = tar.nextTarEntry ?: break
                            val name = e.name.replace('\\', '/').removePrefix("./")
                            if (name.isEmpty()) continue
                            val out = File(part, name)
                            if (!out.canonicalPath.startsWith(partPath)) continue
                            if (e.isDirectory) {
                                out.mkdirs()
                            } else if (e.isFile) {
                                out.parentFile?.mkdirs()
                                out.outputStream().use { o -> tar.copyTo(o, 1 shl 16) }
                            }
                        }
                    }
                    ok = true
                    break
                } catch (e: Exception) {
                    lastErr = e.message ?: e.javaClass.simpleName
                }
            }
            if (!ok) throw IllegalStateException("词典下载失败:$lastErr")
            var src = part
            if (!File(src, "sys.dic").exists()) {
                src = part.listFiles { x -> x.isDirectory && File(x, "sys.dic").exists() }?.firstOrNull()
                    ?: throw IllegalStateException("词典包里找不到 sys.dic")
            }
            val dd = dictDir(ctx)
            dd.deleteRecursively()
            if (!src.renameTo(dd)) throw IllegalStateException("词典保存失败")
            part.deleteRecursively()
        }
    }

    fun download(ctx: Context, m: VoiceModel, progress: (Long, Long) -> Unit) {
        if (m.type == "piperplus") {
            downloadPlus(ctx, m, progress)
            return
        }
        var url = Prefs.mirror.trim().ifEmpty { DEFAULT_MIRROR }
        if (!url.endsWith("/")) url += "/"
        val conn = open(url + m.id + ".tar.bz2")
        val total = conn.contentLengthLong
        conn.inputStream.use { extract(ctx, m, it, total, progress) }
    }

    fun extract(ctx: Context, m: VoiceModel, input: InputStream, total: Long, progress: (Long, Long) -> Unit) {
        val root = File(ctx.filesDir, "voices")
        root.mkdirs()
        val tmp = File(root, m.id + ".part")
        tmp.deleteRecursively()
        tmp.mkdirs()
        val tmpPath = tmp.canonicalPath
        val counting = Counting(input) { progress(it, total) }
        var files = 0
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(counting, 1 shl 16))).use { tar ->
            while (true) {
                val e = tar.nextTarEntry ?: break
                var name = e.name.replace('\\', '/').removePrefix("./")
                val slash = name.indexOf('/')
                if (slash < 0) continue
                name = name.substring(slash + 1)
                if (name.isEmpty()) continue
                val out = File(tmp, name)
                if (!out.canonicalPath.startsWith(tmpPath)) continue
                if (e.isDirectory) {
                    out.mkdirs()
                } else if (e.isFile) {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { o -> tar.copyTo(o, 1 shl 16) }
                    files++
                }
            }
        }
        if (files == 0) {
            tmp.deleteRecursively()
            throw IllegalStateException("压缩包里没有文件,请确认是 sherpa-onnx 的 tar.bz2 模型包")
        }
        val target = dir(ctx, m)
        target.deleteRecursively()
        if (!tmp.renameTo(target)) throw IllegalStateException("保存失败")
        File(target, ".ok").writeText("1")
    }

    @Volatile
    var appCtx: Context? = null

    fun plusScale(): Float {
        val c = appCtx ?: return 1.3f
        return c.getSharedPreferences("voices", Context.MODE_PRIVATE).getFloat("plus_scale", 1.3f)
    }

    fun setPlusScale(ctx: Context, v: Float) {
        ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).edit().putFloat("plus_scale", v).apply()
    }

    fun watchdog(id: String, text: String) {
        val c = appCtx ?: return
        recordError(c, "合成超过 20 秒仍无响应", "音库 " + id + " 的合成调用 20 秒没有返回,可能卡在原生库里。\n正在合成的文字:" + text.take(60))
    }

    fun nativeReport(ctx: Context): String {
        val sb = StringBuilder("APK 内 arm64-v8a 原生库:\n")
        try {
            java.util.zip.ZipFile(ctx.applicationInfo.sourceDir).use { z ->
                val es = z.entries().toList().filter { it.name.startsWith("lib/arm64-v8a/") && it.name.endsWith(".so") }
                if (es.isEmpty()) sb.append("(没有找到)\n")
                for (e in es) {
                    sb.append(e.name.substringAfterLast('/')).append("  ").append(e.size / 1024).append("KB")
                    val bytes = z.getInputStream(e).use { it.readBytes() }
                    val s = String(bytes, Charsets.ISO_8859_1)
                    if (s.contains("OrtGetApiBase")) sb.append("  [含 OrtGetApiBase]")
                    if (s.contains("libonnxruntime.so")) sb.append("  [引用 libonnxruntime.so]")
                    if (s.contains("libc++_shared.so")) sb.append("  [引用 libc++_shared.so]")
                    sb.append('\n')
                }
            }
        } catch (e: Throwable) {
            sb.append("读取失败:").append(describe(e))
        }
        return sb.toString()
    }

    fun describe(e: Throwable): String {
        val sb = StringBuilder(e.javaClass.simpleName)
        if (!e.message.isNullOrBlank()) sb.append(": ").append(e.message)
        var c = e.cause
        var n = 0
        while (c != null && n < 3) {
            sb.append(" <- ").append(c.javaClass.simpleName)
            if (!c.message.isNullOrBlank()) sb.append(": ").append(c.message)
            c = c.cause
            n++
        }
        return sb.toString()
    }

    fun load(ctx: Context, m: VoiceModel): TtsVoice {
        val app = ctx.applicationContext
        appCtx = app
        markLoading(app, m)
        try {
            return loadInner(app, m)
        } catch (e: Throwable) {
            clearMarker()
            val d = describe(e)
            recordError(app, "加载「" + m.name + "」失败", d + "\n\n" + nativeReport(app))
            throw IllegalStateException(d)
        }
    }

    // ---------- 报错记录 / 闪退检测 ----------
    @Volatile
    private var markerFile: File? = null

    private fun markLoading(ctx: Context, m: VoiceModel) {
        try {
            val f = File(ctx.filesDir, "voice_loading.txt")
            f.writeText(m.id)
            markerFile = f
        } catch (e: Exception) {
        }
    }

    fun clearMarker() {
        try {
            markerFile?.delete()
        } catch (e: Exception) {
        }
    }

    private fun exitInfo(ctx: Context): String {
        if (Build.VERSION.SDK_INT < 30) return ""
        return try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val list = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 3)
            val sb = StringBuilder()
            for (e in list) {
                sb.append("\n[系统记录] 退出原因码 ").append(e.reason).append(",状态 ").append(e.status)
                    .append(",说明:").append(e.description ?: "").append('\n')
                if (e.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE) {
                    try {
                        val bytes = e.traceInputStream?.use { it.readBytes() } ?: ByteArray(0)
                        val runs = ArrayList<String>()
                        val cur = StringBuilder()
                        for (b in bytes) {
                            val ch = b.toInt() and 0xFF
                            if (ch in 32..126) {
                                cur.append(ch.toChar())
                            } else {
                                if (cur.length >= 5) runs.add(cur.toString())
                                cur.setLength(0)
                            }
                        }
                        if (cur.length >= 5) runs.add(cur.toString())
                        val keep = runs.filter {
                            it.contains("SIG") || it.contains("bort") || it.contains("fault") || it.contains("Fatal") ||
                                it.contains("what") || it.contains("terminat") || it.contains("uncaught") ||
                                it.contains("xception") || it.contains("Ort") || it.contains("sherpa") ||
                                it.contains("onnx") || it.contains("espeak") || it.contains("piper") ||
                                (it.contains(".so") && !it.contains("/apex/") && !it.contains("/system/"))
                        }.distinct().take(60)
                        sb.append(keep.joinToString("\n")).append('\n')
                    } catch (t: Throwable) {
                        sb.append("(读取崩溃堆栈失败:").append(t.message).append(")\n")
                    }
                    break
                }
            }
            sb.toString()
        } catch (t: Throwable) {
            ""
        }
    }

    private fun logTail(): String = try {
        val p = ProcessBuilder("logcat", "-d", "-t", "1500", "-v", "brief").redirectErrorStream(true).start()
        val lines = p.inputStream.bufferedReader().readLines()
        val re = Regex("(?i)sherpa|onnx|\\bort\\b|espeak|abort|fatal|exception|signal|piper|terminat|uncaught")
        lines.filter { re.containsMatchIn(it) }.takeLast(70).joinToString("\n")
    } catch (t: Throwable) {
        "(读取系统日志失败:" + t.message + ")"
    }

    fun recoverFromCrash(ctx: Context) {
        try {
            val f = File(ctx.filesDir, "voice_loading.txt")
            if (!f.exists()) return
            val id = f.readText().trim()
            f.delete()
            val m = find(id) ?: return
            for (k in listOf("zh", "ja", "en")) if (Prefs.voice(k) == id) Prefs.setVoice(k, "")
            val base = "上次加载或朗读该音库时,应用发生了原生库崩溃(没有 Java 报错信息)。已自动把使用它的语言改回系统语音,避免反复闪退。\n" +
                "常见原因:原生库冲突或模型与运行库不兼容。请把这段文字发给开发者。\n"
            val title = "「" + m.name + "」导致应用闪退"
            recordError(ctx, title, base + "(正在收集详细信息…)")
            Thread {
                val extra = exitInfo(ctx) + "\n[应用日志摘录]\n" + logTail()
                recordError(ctx, title, base + extra)
            }.start()
        } catch (e: Exception) {
        }
    }

    @Volatile
    var onErrorListener: (() -> Unit)? = null

    private fun errFile(ctx: Context) = File(ctx.filesDir, "voice_error.txt")

    fun lastError(ctx: Context): String = try {
        val f = errFile(ctx)
        if (f.exists()) f.readText() else ""
    } catch (e: Exception) {
        ""
    }

    fun clearError(ctx: Context) {
        try {
            errFile(ctx).delete()
        } catch (e: Exception) {
        }
    }

    fun recordError(ctx: Context, title: String, detail: String) {
        val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        val text = time + "\n" + title + "\n\n" + detail
        try {
            errFile(ctx).writeText(text)
        } catch (e: Exception) {
        }
        try {
            val lf = logFile(ctx)
            val old = if (lf.exists()) lf.readText() else ""
            lf.writeText((text + "\n\n━━━━━━━━━━━━\n\n" + old).take(80000))
        } catch (e: Exception) {
        }
        mainH.post { onErrorListener?.invoke() }
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(NotificationChannel("voice_err", "音库提示", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val pi = PendingIntent.getActivity(
                ctx, 31,
                Intent(ctx, VoiceActivity::class.java).putExtra("showError", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = NotificationCompat.Builder(ctx, "voice_err")
                .setSmallIcon(R.drawable.ic_stat_logo)
                .setContentTitle(title)
                .setContentText("点开查看完整原因")
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(41, n)
        } catch (e: Exception) {
        }
    }

    // ---------- 后台下载 / 导入(切换页面也不中断) ----------
    val status = ConcurrentHashMap<String, String>()

    @Volatile
    var onChange: (() -> Unit)? = null
    private val mainH = Handler(Looper.getMainLooper())
    private var lastTick = 0L

    private fun fire() {
        mainH.post { onChange?.invoke() }
    }

    private fun mb(n: Long): String = String.format(java.util.Locale.US, "%.1fMB", n / 1048576.0)

    private fun tick(m: VoiceModel, done: Long, total: Long) {
        val now = System.currentTimeMillis()
        if (now - lastTick < 700) return
        lastTick = now
        status[m.id] = if (total > 0) {
            "下载并解压中 " + mb(done) + " / " + mb(total) + "(" + (done * 100 / total) + "%)"
        } else {
            "下载并解压中 " + mb(done)
        }
        fire()
    }

    private fun finish(m: VoiceModel, err: String) {
        busyId = ""
        if (err.isEmpty()) status.remove(m.id) else status[m.id] = "失败:" + err
        fire()
    }

    fun startDownload(ctx: Context, m: VoiceModel): Boolean {
        if (busyId.isNotEmpty()) return false
        val app = ctx.applicationContext
        busyId = m.id
        status[m.id] = "连接中…"
        fire()
        DownloadService.start(app)
        Thread {
            var err = ""
            try {
                download(app, m) { d, t -> tick(m, d, t) }
            } catch (e: Throwable) {
                err = describe(e)
            }
            finish(m, err)
        }.start()
        return true
    }

    fun startImport(ctx: Context, m: VoiceModel, uri: Uri): Boolean {
        if (busyId.isNotEmpty()) return false
        val app = ctx.applicationContext
        busyId = m.id
        status[m.id] = "导入中…"
        fire()
        DownloadService.start(app)
        Thread {
            var err = ""
            try {
                val ins = app.contentResolver.openInputStream(uri) ?: throw IllegalStateException("无法读取文件")
                ins.use { extract(app, m, it, -1L) { d, t -> tick(m, d, t) } }
            } catch (e: Throwable) {
                err = describe(e)
            }
            finish(m, err)
        }.start()
        return true
    }

    private fun loadInner(ctx: Context, m: VoiceModel): TtsVoice {
        if (m.type == "online") {
            val o = onlineConfig(m.id) ?: throw IllegalStateException("在线音库的配置不存在")
            clearMarker()
            return OnlineVoice(m.id, o)
        }
        try {
            System.loadLibrary("onnxruntime")
        } catch (e: Throwable) {
        }
        val d = dir(ctx, m)
        if (m.type == "piperplus") {
            val cfgFile = File(d, "config.json")
            val baseLen = try {
                org.json.JSONObject(cfgFile.readText()).optJSONObject("inference")?.optDouble("length_scale", 1.0)?.toFloat() ?: 1f
            } catch (e: Exception) {
                1f
            }
            val h = PiperPlusNative.create(
                File(d, "model.onnx").absolutePath, cfgFile.absolutePath, dictDir(ctx).absolutePath
            )
            val dd = dictDir(ctx)
            val pinfo = "模型:" + File(d, "model.onnx").length() / 1024 + "KB;config.json:" + (if (cfgFile.exists()) "存在" else "缺失") +
                ";字典目录:" + (if (dd.isDirectory) "存在,共 " + (dd.list()?.size ?: 0) + " 项(" + (dd.list()?.sorted()?.take(12)?.joinToString(",") ?: "") + ")" else "不存在") +
                ";句柄:" + h
            return PlusVoice(m.id, h, PiperPlusNative.sampleRate(h), if (baseLen > 0f) baseLen else 1f, pinfo)
        }
        fun path(n: String) = File(d, n).absolutePath
        val onnx = d.listFiles { x -> x.isFile && x.name.endsWith(".onnx") }?.firstOrNull()?.absolutePath
            ?: throw IllegalStateException("找不到 .onnx 模型文件")
        val tokens = path("tokens.txt")
        val espeak = File(d, "espeak-ng-data").takeIf { it.isDirectory }?.absolutePath ?: ""
        val dict = File(d, "dict").takeIf { it.isDirectory }?.absolutePath ?: ""
        val lex = (d.listFiles { x -> x.isFile && x.name.startsWith("lexicon") && x.name.endsWith(".txt") }
            ?.sortedBy { it.name } ?: emptyList()).joinToString(",") { it.absolutePath }
        val fsts = (d.listFiles { x ->
            x.isFile && x.name.endsWith(".fst") &&
                (x.name.contains("date") || x.name.contains("number") || x.name.contains("phone"))
        }?.sortedBy { it.name } ?: emptyList()).joinToString(",") { it.absolutePath }
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val model = if (m.type == "kokoro") {
            OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = onnx, voices = path("voices.bin"), tokens = tokens, dataDir = espeak, lexicon = lex
                ),
                numThreads = threads, debug = false, provider = "cpu"
            )
        } else {
            OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = onnx, lexicon = lex, tokens = tokens, dataDir = espeak, dictDir = dict,
                    noiseScale = 0.5f, noiseScaleW = 0.35f
                ),
                numThreads = threads, debug = false, provider = "cpu"
            )
        }
        val cfg = OfflineTtsConfig(model = model, ruleFsts = fsts)
        val espDir = File(d, "espeak-ng-data")
        val info = "模型目录:" + (d.list()?.sorted()?.take(30)?.joinToString(",") ?: "(空)") +
            "\nespeak-ng-data:" + (if (espDir.isDirectory) "存在,共 " + (espDir.list()?.size ?: 0) + " 项" else "不存在") +
            ";lexicon:" + (if (lex.isEmpty()) "无" else "有") + ";dict:" + (if (dict.isEmpty()) "无" else "有")
        var keySet: Set<String>? = null
        var maxKey = 1
        if (m.type == "vits" && lex.isNotEmpty()) {
            try {
                val set = HashSet<String>()
                for (p in lex.split(",")) {
                    File(p).forEachLine { line ->
                        val sp = line.indexOf(' ')
                        val key = (if (sp > 0) line.substring(0, sp) else line).lowercase()
                        if (key.isNotEmpty()) {
                            set.add(key)
                            if (key.length > maxKey) maxKey = key.length
                        }
                    }
                }
                if (set.isNotEmpty()) keySet = set
            } catch (e: Throwable) {
            }
        }
        return SherpaVoice(m.id, OfflineTts(config = cfg), info, keySet, maxKey, fsts.isNotEmpty())
    }
}
