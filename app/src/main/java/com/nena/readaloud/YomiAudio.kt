package com.nena.readaloud

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** 单词的在线发音:按 Yomitan 的做法,先 JapanesePod101,没有再试 Jisho */
object YomiAudio {
    /** JapanesePod101 在没有录音时返回的“无音频”占位文件 */
    private const val NO_AUDIO = "ae6398b5a27bc8c0a771df6c907ade794be15518174773c58c7c7ddd17098906"

    private fun sp(ctx: Context) = ctx.getSharedPreferences("yomi", Context.MODE_PRIVATE)
    fun useJpod(ctx: Context): Boolean = sp(ctx).getBoolean("audio_jpod", true)
    fun useJisho(ctx: Context): Boolean = sp(ctx).getBoolean("audio_jisho", true)
    fun autoPlay(ctx: Context): Boolean = sp(ctx).getBoolean("audio_auto", false)
    fun set(ctx: Context, key: String, v: Boolean) = sp(ctx).edit().putBoolean(key, v).apply()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun isKana(s: String) = s.isNotEmpty() && s.all { it in 'ぁ'..'ヿ' }

    fun jpodUrl(term: String, reading: String): String {
        var kanji = term
        var kana = reading.ifEmpty { term }
        if (kanji == kana && isKana(kanji)) kanji = ""
        val q = ArrayList<String>()
        if (kanji.isNotEmpty()) q.add("kanji=" + enc(kanji))
        if (kana.isNotEmpty()) q.add("kana=" + enc(kana))
        return "https://assets.languagepod101.com/dictionary/japanese/audiomp3.php?" + q.joinToString("&")
    }

    private fun get(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android)")
            if (c.responseCode != 200) null else c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun sha256(b: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun jisho(term: String, reading: String): ByteArray? {
        val page = get("https://jisho.org/search/" + enc(term))?.toString(Charsets.UTF_8) ?: return null
        val id = "id=\"audio_" + term + ":" + reading.ifEmpty { term } + "\""
        val at = page.indexOf(id)
        if (at < 0) return null
        val block = page.substring(at, page.indexOf("</audio>", at).let { if (it < 0) page.length else it })
        var src = Regex("<source[^>]*src=\"([^\"]+)\"").find(block)?.groupValues?.get(1) ?: return null
        if (src.startsWith("//")) src = "https:$src"
        return get(src)
    }

    /** 下载(或取缓存)发音文件;找不到返回 null。须在后台线程调用 */
    fun fetch(ctx: Context, term: String, reading: String): File? {
        val dir = File(ctx.cacheDir, "yomi").apply { mkdirs() }
        val name = "yomi_" + sha256((term + "\n" + reading).toByteArray()).take(16) + ".mp3"
        val f = File(dir, name)
        if (f.length() > 0) return f
        val tries = ArrayList<() -> ByteArray?>()
        if (useJpod(ctx)) tries.add { get(jpodUrl(term, reading))?.takeIf { sha256(it) != NO_AUDIO } }
        if (useJisho(ctx)) tries.add { jisho(term, reading) }
        for (t in tries) {
            val b = try {
                t()
            } catch (e: Exception) {
                null
            }
            // 有些情况下服务器返回网页而不是音频
            if (b != null && b.size > 500 && b[0] != '<'.code.toByte()) {
                f.writeBytes(b)
                return f
            }
        }
        return null
    }

    private var player: MediaPlayer? = null

    fun play(f: File) {
        stop()
        try {
            val p = MediaPlayer()
            p.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            p.setDataSource(f.absolutePath)
            p.setOnCompletionListener { stop() }
            p.prepare()
            p.start()
            player = p
        } catch (e: Exception) {
            stop()
        }
    }

    fun stop() {
        try {
            player?.release()
        } catch (e: Exception) {
        }
        player = null
    }
}
