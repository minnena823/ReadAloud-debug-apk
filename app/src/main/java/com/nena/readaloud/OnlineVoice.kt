package com.nena.readaloud

import android.util.Base64
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class OnlineVoice(override val id: String, private val cfg: org.json.JSONObject) : TtsVoice {
    override fun generate(text: String, sid: Int, speed: Float): Pair<FloatArray, Int> {
        var last: Exception? = null
        for (attempt in 0..1) {
            try {
                return request(text, speed)
            } catch (e: IOException) {
                last = e
                try {
                    Thread.sleep(500)
                } catch (x: InterruptedException) {
                }
            }
        }
        throw IllegalStateException("网络请求失败:" + (last?.message ?: last?.javaClass?.simpleName ?: ""))
    }

    private fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun http(url: String, method: String, headers: Map<String, String>, body: ByteArray?): Pair<ByteArray, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10000
            conn.readTimeout = 60000
            conn.requestMethod = method
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = try {
                    conn.errorStream?.bufferedReader()?.readText()?.take(300) ?: ""
                } catch (e: Exception) {
                    ""
                }
                throw IllegalStateException("服务器返回 $code:$err")
            }
            return Pair(conn.inputStream.use { it.readBytes() }, conn.contentType ?: "")
        } finally {
            conn.disconnect()
        }
    }

    private fun le32(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun pcm16(b: ByteArray, off: Int, len: Int, channels: Int): FloatArray {
        val frames = len / 2 / channels
        val out = FloatArray(frames)
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                val p = off + (i * channels + c) * 2
                sum += (((b[p + 1].toInt() shl 8) or (b[p].toInt() and 0xFF)).toShort()) / 32768f
            }
            out[i] = sum / channels
        }
        return out
    }

    private fun decodeAudio(bytes: ByteArray, defSr: Int): Pair<FloatArray, Int> {
        if (bytes.size < 200) throw IllegalStateException("返回的音频太短(" + bytes.size + " 字节)")
        if (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()) {
            var sr = defSr
            var ch = 1
            var bits = 16
            var p = 12
            while (p + 8 <= bytes.size) {
                val tag = String(bytes, p, 4, Charsets.ISO_8859_1)
                var len = le32(bytes, p + 4)
                if (tag == "fmt ") {
                    ch = (bytes[p + 10].toInt() and 0xFF).coerceAtLeast(1)
                    sr = le32(bytes, p + 12)
                    bits = (bytes[p + 22].toInt() and 0xFF)
                } else if (tag == "data") {
                    if (len < 0 || p + 8 + len > bytes.size) len = bytes.size - p - 8
                    if (bits != 16) throw IllegalStateException("暂不支持 $bits 位音频,请让服务返回 16 位 WAV")
                    return Pair(pcm16(bytes, p + 8, len, ch), sr)
                }
                p += 8 + len + (len and 1)
            }
            throw IllegalStateException("无法解析返回的 WAV")
        }
        if (bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) {
            throw IllegalStateException("服务返回的是 MP3,请改成 WAV/PCM 输出")
        }
        return Pair(pcm16(bytes, 0, bytes.size, 1), defSr)
    }

    private fun langOf(t: String): String {
        var kana = 0
        var han = 0
        for (c in t) {
            if (c in '\u3040'..'\u30FF') kana++ else if (c in '\u4E00'..'\u9FFF') han++
        }
        return if (kana > 0) "ja" else if (han > 0) "zh" else "en"
    }

    private fun request(text: String, speed: Float): Pair<FloatArray, Int> {
        val kind = cfg.optString("kind")
        val key = cfg.optString("key")
        val voice = cfg.optString("voice")
        val base = cfg.optString("endpoint").trim().trimEnd('/')
        when (kind) {
            "edge" -> return EdgeTts.synth(text, voice.ifBlank { "zh-CN-XiaoxiaoNeural" }, speed)
            "bcut" -> return BcutTts.synth(text, voice)
            "voicevox" -> {
                val sp = voice.trim().toIntOrNull() ?: 1
                val q = http(base + "/audio_query?text=" + enc(text) + "&speaker=" + sp, "POST", emptyMap(), ByteArray(0))
                val o = org.json.JSONObject(String(q.first, Charsets.UTF_8))
                o.put("speedScale", speed.coerceIn(0.5f, 2f).toDouble())
                val w = http(base + "/synthesis?speaker=" + sp, "POST", mapOf("Content-Type" to "application/json"), o.toString().toByteArray(Charsets.UTF_8))
                return decodeAudio(w.first, 24000)
            }
            "vitsapi" -> {
                val api = cfg.optString("model", "vits").trim().ifEmpty { "vits" }
                val len = (1f / speed.coerceIn(0.4f, 3f))
                val url = base + "/voice/" + api + "?text=" + enc(text) + "&id=" + enc(voice.trim().ifEmpty { "0" }) + "&format=wav&lang=auto&length=" + len
                return decodeAudio(http(url, "GET", emptyMap(), null).first, 22050)
            }
            "sovits" -> {
                val o = org.json.JSONObject()
                o.put("text", text)
                o.put("text_lang", langOf(text))
                o.put("ref_audio_path", voice)
                o.put("prompt_text", cfg.optString("model"))
                o.put("prompt_lang", cfg.optString("refLang", "zh").ifEmpty { "zh" })
                o.put("text_split_method", "cut5")
                o.put("batch_size", 1)
                o.put("media_type", "wav")
                o.put("streaming_mode", false)
                o.put("speed_factor", speed.coerceIn(0.5f, 2f).toDouble())
                val r = http(base + "/tts", "POST", mapOf("Content-Type" to "application/json"), o.toString().toByteArray(Charsets.UTF_8))
                return decodeAudio(r.first, 32000)
            }
            "volc" -> {
                val o = org.json.JSONObject()
                o.put("app", org.json.JSONObject().put("appid", cfg.optString("endpoint").trim()).put("token", key).put("cluster", cfg.optString("model", "volcano_tts").ifEmpty { "volcano_tts" }))
                o.put("user", org.json.JSONObject().put("uid", "vleaf"))
                o.put("audio", org.json.JSONObject().put("voice_type", voice).put("encoding", "wav").put("rate", 24000).put("speed_ratio", speed.coerceIn(0.5f, 2f).toDouble()))
                o.put("request", org.json.JSONObject().put("reqid", java.util.UUID.randomUUID().toString()).put("text", text).put("text_type", "plain").put("operation", "query"))
                val r = http("https://openspeech.bytedance.com/api/v1/tts", "POST", mapOf("Content-Type" to "application/json", "Authorization" to "Bearer;$key"), o.toString().toByteArray(Charsets.UTF_8))
                val j = org.json.JSONObject(String(r.first, Charsets.UTF_8))
                if (j.optInt("code") != 3000) throw IllegalStateException("火山引擎返回 " + j.optInt("code") + ":" + j.optString("message"))
                return decodeAudio(Base64.decode(j.optString("data"), Base64.DEFAULT), 24000)
            }
        }
        val azure = kind == "azure"
        val url: String
        val body: ByteArray
        if (azure) {
            url = "https://$base.tts.speech.microsoft.com/cognitiveservices/v1"
            val lang = voice.split("-").take(2).joinToString("-").ifEmpty { "zh-CN" }
            val pct = ((speed - 1f) * 100f).toInt()
            val rate = (if (pct >= 0) "+" else "") + pct + "%"
            body = ("<speak version='1.0' xml:lang='" + lang + "'><voice name='" + voice + "'><prosody rate='" + rate + "'>" +
                esc(text) + "</prosody></voice></speak>").toByteArray(Charsets.UTF_8)
        } else {
            url = if (base.endsWith("/audio/speech")) base else "$base/audio/speech"
            val o = org.json.JSONObject()
            o.put("model", cfg.optString("model", "tts-1"))
            o.put("input", text)
            o.put("voice", voice)
            o.put("response_format", "pcm")
            o.put("speed", speed.coerceIn(0.25f, 4f).toDouble())
            body = o.toString().toByteArray(Charsets.UTF_8)
        }
        val headers = HashMap<String, String>()
        if (azure) {
            headers["Ocp-Apim-Subscription-Key"] = key
            headers["Content-Type"] = "application/ssml+xml"
            headers["X-Microsoft-OutputFormat"] = "raw-24khz-16bit-mono-pcm"
            headers["User-Agent"] = "Vleaf"
        } else {
            headers["Authorization"] = "Bearer $key"
            headers["Content-Type"] = "application/json"
        }
        val r = http(url, "POST", headers, body)
        var sr = 24000
        Regex("rate=(\\d+)").find(r.second)?.let { sr = it.groupValues[1].toInt() }
        return decodeAudio(r.first, sr)
    }

    override fun release() {}
}
