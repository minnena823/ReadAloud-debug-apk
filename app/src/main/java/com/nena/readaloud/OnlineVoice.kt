package com.nena.readaloud

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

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

    private fun request(text: String, speed: Float): Pair<FloatArray, Int> {
        val azure = cfg.optString("kind") == "azure"
        val key = cfg.optString("key")
        val voice = cfg.optString("voice")
        val url: String
        val body: ByteArray
        if (azure) {
            val region = cfg.optString("endpoint").trim()
            url = "https://$region.tts.speech.microsoft.com/cognitiveservices/v1"
            val lang = voice.split("-").take(2).joinToString("-").ifEmpty { "zh-CN" }
            val pct = ((speed - 1f) * 100f).toInt()
            val rate = (if (pct >= 0) "+" else "") + pct + "%"
            body = ("<speak version='1.0' xml:lang='" + lang + "'><voice name='" + voice + "'><prosody rate='" + rate + "'>" +
                esc(text) + "</prosody></voice></speak>").toByteArray(Charsets.UTF_8)
        } else {
            val base = cfg.optString("endpoint").trim().trimEnd('/')
            url = if (base.endsWith("/audio/speech")) base else "$base/audio/speech"
            val o = org.json.JSONObject()
            o.put("model", cfg.optString("model", "tts-1"))
            o.put("input", text)
            o.put("voice", voice)
            o.put("response_format", "pcm")
            o.put("speed", speed.coerceIn(0.25f, 4f).toDouble())
            body = o.toString().toByteArray(Charsets.UTF_8)
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10000
            conn.readTimeout = 40000
            conn.requestMethod = "POST"
            conn.doOutput = true
            if (azure) {
                conn.setRequestProperty("Ocp-Apim-Subscription-Key", key)
                conn.setRequestProperty("Content-Type", "application/ssml+xml")
                conn.setRequestProperty("X-Microsoft-OutputFormat", "raw-24khz-16bit-mono-pcm")
                conn.setRequestProperty("User-Agent", "Vleaf")
            } else {
                conn.setRequestProperty("Authorization", "Bearer $key")
                conn.setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = try {
                    conn.errorStream?.bufferedReader()?.readText()?.take(300) ?: ""
                } catch (e: Exception) {
                    ""
                }
                throw IllegalStateException("服务器返回 $code:$err")
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            var sr = 24000
            val ct = conn.contentType ?: ""
            Regex("rate=(\\d+)").find(ct)?.let { sr = it.groupValues[1].toInt() }
            var off = 0
            if (bytes.size > 44 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()) {
                sr = (bytes[24].toInt() and 0xFF) or ((bytes[25].toInt() and 0xFF) shl 8) or
                    ((bytes[26].toInt() and 0xFF) shl 16) or ((bytes[27].toInt() and 0xFF) shl 24)
                off = 44
            }
            if (bytes.size - off < 200) throw IllegalStateException("返回的音频太短(" + bytes.size + " 字节)")
            val n = (bytes.size - off) / 2
            val out = FloatArray(n)
            for (i in 0 until n) {
                val lo = bytes[off + 2 * i].toInt() and 0xFF
                val hi = bytes[off + 2 * i + 1].toInt()
                out[i] = ((hi shl 8) or lo).toShort() / 32768f
            }
            return Pair(out, sr)
        } finally {
            conn.disconnect()
        }
    }

    override fun release() {}
}
