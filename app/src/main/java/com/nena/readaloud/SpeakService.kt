package com.nena.readaloud

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.util.Locale

class SpeakService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val CH = "speak"
        const val NID = 11
        const val A_START = "start"
        const val A_TOGGLE = "toggle"
        const val A_NEXT = "next"
        const val A_PREV = "prev"
        const val A_STOP = "stop"
        var instance: SpeakService? = null
    }

    interface Listener {
        fun onState()
        fun onPosition()
        fun onChapter()
    }

    inner class LocalBinder : Binder() {
        val service: SpeakService get() = this@SpeakService
    }

    private val binder = LocalBinder()
    private val handler = Handler(Looper.getMainLooper())
    var listener: Listener? = null
    var book: Book? = null
    var content: BookContent? = null
    var chapter = 0
    var para = 0
    var paras: List<String> = emptyList()
    var playing = false
        private set
    var engineName = ""
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingPlay = false
    private var gen = 0
    private var isFg = false
    private var wake: PowerManager.WakeLock? = null
    private var overlay: Overlay? = null
    private var focusReq: AudioFocusRequest? = null
    private var playStart = 0L

    private fun flushListen() {
        if (playStart > 0L) {
            Store.stats.listenMs += SystemClock.elapsedRealtime() - playStart
            playStart = 0L
        }
    }

    val overlayShown: Boolean get() = overlay?.shown == true

    private val focusListener = AudioManager.OnAudioFocusChangeListener { c ->
        if (c == AudioManager.AUDIOFOCUS_LOSS || c == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            handler.post { if (playing) pause() }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        listener = null
        if (!playing && !overlayShown) stopAll()
        return false
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH, "朗读", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "readaloud:tts")
        val google = "com.google.android.tts"
        val hasGoogle = try {
            packageManager.getPackageInfo(google, 0)
            true
        } catch (e: Exception) {
            false
        }
        engineName = if (hasGoogle) "Google 语音合成" else "系统默认引擎"
        tts = if (hasGoogle) TextToSpeech(applicationContext, this, google) else TextToSpeech(applicationContext, this)
    }

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            Toast.makeText(this, "语音引擎初始化失败,请检查系统「文字转语音」设置", Toast.LENGTH_LONG).show()
            return
        }
        t.setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        )
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                handler.post { done(utteranceId) }
            }

            override fun onError(utteranceId: String?) {
                handler.post { done(utteranceId) }
            }
        })
        ttsReady = true
        applyLanguage()
        if (pendingPlay) {
            pendingPlay = false
            play()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()
        when (intent?.action) {
            A_TOGGLE -> if (playing) pause() else play()
            A_NEXT -> stepPara(1)
            A_PREV -> stepPara(-1)
            A_STOP -> stopAll()
        }
        return START_NOT_STICKY
    }

    private fun startFg() {
        try {
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            ServiceCompat.startForeground(this, NID, buildNotification(), type)
            isFg = true
        } catch (e: Exception) {
        }
    }

    private fun buildNotification(): Notification {
        fun act(a: String, req: Int): PendingIntent = PendingIntent.getService(
            this, req, Intent(this, SpeakService::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val open = PendingIntent.getActivity(
            this, 9,
            Intent(this, ReaderActivity::class.java).putExtra("id", book?.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val c = content
        val sub = if (c != null && chapter < c.count) c.titles[chapter] else ""
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(book?.title ?: "朗读")
            .setContentText(sub)
            .setContentIntent(open)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(android.R.drawable.ic_media_previous, "上一段", act(A_PREV, 1))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "暂停" else "播放", act(A_TOGGLE, 2)
            )
            .addAction(android.R.drawable.ic_media_next, "下一段", act(A_NEXT, 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", act(A_STOP, 4))
            .build()
    }

    private fun updateNotif() {
        if (!isFg) return
        try {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NID, buildNotification())
        } catch (e: Exception) {
        }
    }

    private fun refreshUi() {
        listener?.onState()
        updateNotif()
        overlay?.refresh()
    }

    fun open(b: Book, c: BookContent, ch: Int, p: Int) {
        if (playing) pause()
        val old = content
        if (old != null && old !== c) old.close()
        book = b
        content = c
        loadChapter(ch.coerceIn(0, maxOf(0, c.count - 1)), p)
    }

    fun loadChapter(c: Int, p: Int) {
        val ct = content ?: return
        chapter = c
        paras = try {
            ct.paragraphs(c)
        } catch (e: Exception) {
            emptyList()
        }
        para = if (paras.isEmpty()) 0 else p.coerceIn(0, paras.size - 1)
        applyLanguage()
        listener?.onChapter()
    }

    fun applyLanguage() {
        val t = tts ?: return
        if (!ttsReady) return
        val loc = Prefs.locale() ?: detect()
        val r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            Toast.makeText(this, "缺少「" + loc.displayName + "」语音包,请到系统「文字转语音」设置中下载", Toast.LENGTH_LONG).show()
        }
    }

    private fun detect(): Locale {
        val sb = StringBuilder()
        for (p in paras) {
            sb.append(p)
            if (sb.length > 500) break
        }
        var kana = 0
        var han = 0
        var hangul = 0
        for (c in sb) {
            if (c in '\u3040'..'\u30FF') kana++
            else if (c in '\u4E00'..'\u9FFF') han++
            else if (c in '\uAC00'..'\uD7AF') hangul++
        }
        val n = maxOf(sb.length, 1)
        return when {
            kana * 100 / n >= 3 -> Locale.JAPAN
            hangul * 100 / n >= 10 -> Locale.KOREA
            han * 100 / n >= 10 -> Locale.SIMPLIFIED_CHINESE
            else -> Locale.US
        }
    }

    fun play() {
        if (content == null) return
        if (!ttsReady) {
            pendingPlay = true
            return
        }
        playing = true
        if (playStart == 0L) playStart = SystemClock.elapsedRealtime()
        Store.touchDay()
        requestFocus()
        if (wake?.isHeld != true) wake?.acquire(6 * 3600 * 1000L)
        speakCurrent()
        refreshUi()
    }

    fun pause() {
        pendingPlay = false
        if (playing) {
            flushListen()
            playing = false
            gen++
            tts?.stop()
            abandonFocus()
            if (wake?.isHeld == true) wake?.release()
            saveProgress()
        }
        refreshUi()
    }

    fun toggle() {
        if (playing) pause() else play()
    }

    private fun finishBook() {
        flushListen()
        playing = false
        gen++
        abandonFocus()
        if (wake?.isHeld == true) wake?.release()
        para = maxOf(0, paras.size - 1)
        saveProgress()
        Toast.makeText(this, "已读完", Toast.LENGTH_SHORT).show()
        refreshUi()
    }

    private fun speakCurrent() {
        if (!playing) return
        val c = content ?: return
        var guard = 0
        while (true) {
            while (para < paras.size && !paras[para].any { it.isLetterOrDigit() }) para++
            if (para < paras.size) break
            if (chapter + 1 >= c.count || guard++ > 3000) {
                finishBook()
                return
            }
            loadChapter(chapter + 1, 0)
        }
        val t = tts ?: return
        val pieces = split(paras[para])
        gen++
        val g = gen
        t.setSpeechRate(Prefs.rate)
        t.setPitch(Prefs.pitch)
        for ((i, pc) in pieces.withIndex()) {
            val last = if (i == pieces.lastIndex) 1 else 0
            t.speak(pc, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "$g:$para:$last")
        }
        listener?.onPosition()
        updateNotif()
        overlay?.refresh()
    }

    private fun split(s: String): List<String> {
        val max = minOf(TextToSpeech.getMaxSpeechInputLength(), 3000)
        if (s.length <= max) return listOf(s)
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in s) {
            sb.append(ch)
            if ((sb.length >= max - 200 && "。！？!?；;.…".indexOf(ch) >= 0) || sb.length >= max) {
                out.add(sb.toString())
                sb.setLength(0)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    private fun done(id: String?) {
        if (!playing || id == null) return
        val parts = id.split(':')
        if (parts.size < 3 || parts[0].toIntOrNull() != gen) return
        if (parts[2] != "1") return
        paras.getOrNull(para)?.let { p -> Store.stats.readChars += p.count { !it.isWhitespace() } }
        para++
        if (para % 8 == 0) saveProgress()
        speakCurrent()
    }

    private fun afterMove() {
        if (playing) speakCurrent() else {
            listener?.onPosition()
            updateNotif()
            overlay?.refresh()
        }
    }

    fun seek(p: Int) {
        if (p in paras.indices) {
            para = p
            afterMove()
        }
    }

    fun stepPara(d: Int) {
        val c = content ?: return
        val np = para + d
        if (np < 0) {
            if (chapter > 0) loadChapter(chapter - 1, Int.MAX_VALUE) else para = 0
        } else if (np >= paras.size) {
            if (chapter + 1 < c.count) loadChapter(chapter + 1, 0)
        } else {
            para = np
        }
        afterMove()
    }

    fun gotoChapter(i: Int) {
        val c = content ?: return
        loadChapter(i.coerceIn(0, c.count - 1), 0)
        afterMove()
    }

    fun jump(ch: Int, p: Int) {
        val c = content ?: return
        loadChapter(ch.coerceIn(0, c.count - 1), p)
        afterMove()
    }

    fun applyParams() {
        if (playing) speakCurrent()
    }

    fun rememberPosition(p: Int) {
        if (!playing && p in paras.indices) {
            para = p
            saveProgress()
        }
    }

    fun saveProgress() {
        val b = book ?: return
        b.chapter = chapter
        b.para = para
        b.modified = System.currentTimeMillis()
        Store.save()
    }

    fun setOverlay(on: Boolean): Boolean {
        if (on) {
            if (!Settings.canDrawOverlays(this)) return false
            if (overlay == null) overlay = Overlay(this)
            overlay?.show()
            overlay?.refresh()
        } else {
            overlay?.hide()
            if (!playing && listener == null) stopAll()
        }
        return true
    }

    private fun requestFocus() {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) {
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                .setOnAudioFocusChangeListener(focusListener).build()
            focusReq = r
            am.requestAudioFocus(r)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonFocus() {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) {
            focusReq?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(focusListener)
        }
    }

    fun stopAll() {
        pause()
        overlay?.hide()
        isFg = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        instance = null
        flushListen()
        saveProgress()
        overlay?.hide()
        tts?.stop()
        tts?.shutdown()
        content?.close()
        if (wake?.isHeld == true) wake?.release()
        super.onDestroy()
    }
}
