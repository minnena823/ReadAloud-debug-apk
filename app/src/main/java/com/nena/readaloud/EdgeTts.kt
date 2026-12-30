package com.nena.readaloud

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

object AudioDecode {
    fun decode(data: ByteArray): Pair<FloatArray, Int> {
        val ex = MediaExtractor()
        ex.setDataSource(object : MediaDataSource() {
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (position >= data.size) return -1
                val n = minOf(size, data.size - position.toInt())
                System.arraycopy(data, position.toInt(), buffer, offset, n)
                return n
            }

            override fun getSize(): Long = data.size.toLong()
            override fun close() {}
        })
        var track = -1
        for (i in 0 until ex.trackCount) {
            if ((ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                track = i
                break
            }
        }
        if (track < 0) throw IllegalStateException("无法解码返回的音频")
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        var sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 24000
        var ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        val pcm = ByteArrayOutputStream()
        var inDone = false
        var outDone = false
        try {
            while (!outDone) {
                if (!inDone) {
                    val i = codec.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10000)
                if (o >= 0) {
                    val buf = codec.getOutputBuffer(o)!!
                    val arr = ByteArray(info.size)
                    buf.position(info.offset)
                    buf.get(arr)
                    pcm.write(arr)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
        } finally {
            try {
                codec.stop()
                codec.release()
                ex.release()
            } catch (e: Throwable) {
            }
        }
        val b = pcm.toByteArray()
        val c = ch.coerceAtLeast(1)
        val frames = b.size / 2 / c
        val out = FloatArray(frames)
        for (i in 0 until frames) {
            var sum = 0f
            for (k in 0 until c) {
                val p = (i * c + k) * 2
                sum += (((b[p + 1].toInt() shl 8) or (b[p].toInt() and 0xFF)).toShort()) / 32768f
            }
            out[i] = sum / c
        }
        if (frames < 100) throw IllegalStateException("解码出的音频太短")
        return Pair(out, sr)
    }
}

class MiniWs(private val host: String, private val path: String, private val headers: Map<String, String>) {
    private var sock: SSLSocket? = null
    private lateinit var ins: InputStream
    private lateinit var outs: OutputStream

    private fun readLine(): String {
        val b = StringBuilder()
        while (true) {
            val c = ins.read()
            if (c < 0) throw IOException("连接中断")
            if (c == '\n'.code) break
            if (c != '\r'.code) b.append(c.toChar())
        }
        return b.toString()
    }

    private fun readFully(buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = ins.read(buf, off, buf.size - off)
            if (n < 0) throw IOException("连接中断")
            off += n
        }
    }

    fun connect() {
        val s = SSLSocketFactory.getDefault().createSocket(host, 443) as SSLSocket
        s.soTimeout = 25000
        s.startHandshake()
        sock = s
        ins = BufferedInputStream(s.inputStream)
        outs = s.outputStream
        val key = Base64.encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)
        val sb = StringBuilder("GET $path HTTP/1.1\r\nHost: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n")
        for ((k, v) in headers) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        outs.write(sb.toString().toByteArray())
        outs.flush()
        val first = readLine()
        if (!first.contains(" 101")) throw IOException("握手失败:$first")
        while (readLine().isNotEmpty()) {
        }
    }

    private fun frame(op: Int, p: ByteArray) {
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        val o = ByteArrayOutputStream()
        o.write(0x80 or op)
        when {
            p.size < 126 -> o.write(0x80 or p.size)
            p.size < 65536 -> {
                o.write(0x80 or 126)
                o.write(p.size shr 8)
                o.write(p.size and 0xFF)
            }
            else -> {
                o.write(0x80 or 127)
                for (i in 7 downTo 0) o.write(((p.size.toLong() shr (8 * i)) and 0xFF).toInt())
            }
        }
        o.write(mask)
        for (i in p.indices) o.write(p[i].toInt() xor mask[i % 4].toInt())
        outs.write(o.toByteArray())
        outs.flush()
    }

    fun sendText(s: String) = frame(1, s.toByteArray(Charsets.UTF_8))

    fun receive(): Pair<Int, ByteArray>? {
        var op0 = -1
        val buf = ByteArrayOutputStream()
        while (true) {
            val b0 = ins.read()
            if (b0 < 0) return null
            val b1 = ins.read()
            if (b1 < 0) return null
            val fin = (b0 and 0x80) != 0
            val op = b0 and 0x0F
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) len = ((ins.read() shl 8) or ins.read()).toLong()
            else if (len == 127L) {
                len = 0
                for (i in 0 until 8) len = (len shl 8) or ins.read().toLong()
            }
            val mk = if ((b1 and 0x80) != 0) ByteArray(4).also { readFully(it) } else null
            val data = ByteArray(len.toInt())
            readFully(data)
            if (mk != null) for (i in data.indices) data[i] = (data[i].toInt() xor mk[i % 4].toInt()).toByte()
            if (op == 8) return null
            if (op == 9) {
                frame(0xA, data)
                continue
            }
            if (op == 0xA) continue
            if (op != 0) op0 = op
            buf.write(data)
            if (fin) return Pair(op0, buf.toByteArray())
        }
    }

    fun close() {
        try {
            sock?.close()
        } catch (e: Throwable) {
        }
    }
}

object EdgeTts {
    private const val TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"

    private fun gec(): String {
        var t = System.currentTimeMillis() / 1000 + 11644473600L
        t -= t % 300
        t *= 10_000_000L
        val h = MessageDigest.getInstance("SHA-256").digest((t.toString() + TOKEN).toByteArray(Charsets.US_ASCII))
        return h.joinToString("") { String.format("%02X", it) }
    }

    private fun ts(): String {
        val f = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date())
    }

    private fun esc(s: String): String = s.filter { it.code >= 32 || it == '\n' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun synth(text: String, voice: String, speed: Float): Pair<FloatArray, Int> {
        var last: Exception? = null
        val cid = UUID.randomUUID().toString().replace("-", "")
        val targets = listOf(
            Pair("api.msedgeservices.com", "/tts/cognitiveservices/websocket/v1?Ocp-Apim-Subscription-Key=$TOKEN&Sec-MS-GEC=${gec()}&Sec-MS-GEC-Version=1-143.0.3650.75&ConnectionId=$cid"),
            Pair("speech.platform.bing.com", "/consumer/speech/synthesize/readaloud/edge/v1?TrustedClientToken=$TOKEN&Sec-MS-GEC=${gec()}&Sec-MS-GEC-Version=1-143.0.3650.75&ConnectionId=$cid")
        )
        for ((host, path) in targets) {
            val ws = MiniWs(host, path, mapOf("Origin" to "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold", "User-Agent" to UA, "Pragma" to "no-cache", "Cache-Control" to "no-cache", "Cookie" to "muid=" + UUID.randomUUID().toString().replace("-", "").uppercase() + ";"))
            try {
                ws.connect()
                ws.sendText("X-Timestamp:" + ts() + "\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n" +
                    "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n")
                val pct = ((speed - 1f) * 100f).toInt().coerceIn(-90, 200)
                val rate = (if (pct >= 0) "+" else "") + pct + "%"
                val lang = voice.split("-").take(2).joinToString("-").ifEmpty { "zh-CN" }
                ws.sendText("X-RequestId:" + UUID.randomUUID().toString().replace("-", "") + "\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:" + ts() + "Z\r\nPath:ssml\r\n\r\n" +
                    "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$lang'><voice name='$voice'><prosody pitch='+0Hz' rate='$rate' volume='+0%'>" + esc(text) + "</prosody></voice></speak>")
                val audio = ByteArrayOutputStream()
                while (true) {
                    val m = ws.receive() ?: break
                    if (m.first == 1) {
                        if (String(m.second, Charsets.UTF_8).contains("Path:turn.end")) break
                    } else {
                        val d = m.second
                        if (d.size < 2) continue
                        val hl = ((d[0].toInt() and 0xFF) shl 8) or (d[1].toInt() and 0xFF)
                        if (2 + hl > d.size) continue
                        val head = String(d, 2, hl, Charsets.UTF_8)
                        if (head.contains("Path:audio")) audio.write(d, 2 + hl, d.size - 2 - hl)
                    }
                }
                val bytes = audio.toByteArray()
                if (bytes.size < 500) throw IOException("没有收到音频数据")
                return AudioDecode.decode(bytes)
            } catch (e: Exception) {
                last = e
            } finally {
                ws.close()
            }
        }
        throw IOException("Edge 服务连接失败:" + (last?.message ?: ""))
    }
}

object BcutTts {
    private val H = mapOf("Connection" to "Keep-Alive", "Accept-Language" to "zh-CN,en,*", "User-Agent" to "Mozilla/5.0")
    private var firstVoice: String? = null

    private fun get(url: String): ByteArray {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        try {
            c.connectTimeout = 10000
            c.readTimeout = 40000
            for ((k, v) in H) c.setRequestProperty(k, v)
            if (c.responseCode !in 200..299) throw IOException("服务器返回 " + c.responseCode)
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun defaultVoice(): String {
        firstVoice?.let { return it }
        val j = org.json.JSONObject(String(get("https://member.bilibili.com/x/mvp/material/list?type=27&mobi_app=pc_bcut&platform=android&build=2180020"), Charsets.UTF_8))
        val list = j.getJSONObject("data").getJSONArray("list")
        for (i in 0 until list.length()) {
            val ch = list.getJSONObject(i).optJSONArray("children") ?: continue
            if (ch.length() > 0) {
                val v = ch.getJSONObject(0).optString("voice")
                if (v.isNotEmpty()) {
                    firstVoice = v
                    return v
                }
            }
        }
        throw IOException("没有取到可用的声音列表")
    }

    fun synth(text: String, voice0: String): Pair<FloatArray, Int> {
        val voice = voice0.ifBlank { defaultVoice() }
        val body = org.json.JSONObject()
        body.put("model_id", "tts_bcut_pc")
        body.put("raw_data", org.json.JSONArray().put(text))
        body.put(
            "raw_params",
            org.json.JSONObject().put("format", "mp3").put("logid", UUID.randomUUID().toString()).put("method", 0).put("pitch_rate", 0)
                .put("sample_rate", 24000).put("speech_rate", 0).put("task_type", 0).put("voice", voice).put("voice_engine", "bili").put("volume", 50)
        )
        val c = java.net.URL("https://member.bilibili.com/x/material/rubick-interface/sync-task").openConnection() as java.net.HttpURLConnection
        val resp: String
        try {
            c.connectTimeout = 10000
            c.readTimeout = 40000
            c.requestMethod = "POST"
            c.doOutput = true
            for ((k, v) in H) c.setRequestProperty(k, v)
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode !in 200..299) throw IOException("服务器返回 " + c.responseCode)
            resp = c.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
        val url = org.json.JSONObject(resp).getJSONObject("data").getJSONObject("result").getJSONArray("results").getJSONObject(0).getString("url")
        return AudioDecode.decode(get(url))
    }
}
