package com.nena.readaloud

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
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
import androidx.core.app.ServiceCompat
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class SpeakService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val CH = "speak2"
        const val CH_MIN = "speak_min"
        const val NID = 11
        const val A_START = "start"
        const val A_TOGGLE = "toggle"
        const val A_NEXT = "next"
        const val A_PREV = "prev"
        const val A_STOP = "stop"
        const val A_FAV = "fav"
        const val A_MODE = "mode"
        const val A_OVERLAY = "overlay"
        const val A_OVERLAY_OFF = "overlay_off"
        private const val CH_OVERLAY = "overlay_logo"
        const val A_PLAYLIST = "playlist"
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

    private class Item(
        val ch: Int, val p: Int, val s: Int, val len: Int,
        val pcm: FloatArray?, val sr: Int, val end: Boolean
    )

    private val binder = LocalBinder()
    private val handler = Handler(Looper.getMainLooper())
    var listener: Listener? = null
    var book: Book? = null
    var content: BookContent? = null
    var chapter = 0
    var para = 0
    var sent = 0
    var paras: List<String> = emptyList()
    var playing = false
        private set
    var engineName = ""
    private var systemEngineName = ""
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingPlay = false
    @Volatile
    private var gen = 0
    private var isFg = false
    private var wake: PowerManager.WakeLock? = null
    private var overlay: Overlay? = null
    private var focusReq: AudioFocusRequest? = null
    private var playStart = 0L
    private var counter = 0
    private var sherpa: TtsVoice? = null
    private var useSherpa = false
    private var loadingVoice = false
    private var piperMode = false
    private var piperKind = 0
    private var screenRx: android.content.BroadcastReceiver? = null
    private var session: MediaSession? = null
    var plIds: List<String> = emptyList()
        private set
    private var plOrder: List<Int> = emptyList()
    private var plPos = -1
    val plActive: Boolean get() = plPos >= 0 && plPos < plOrder.size

    val overlayShown: Boolean get() = overlay?.shown == true

    private fun flushListen() {
        if (playStart > 0L) {
            val dt = SystemClock.elapsedRealtime() - playStart
            Store.stats.listenMs += dt
            val k = Store.todayKey()
            Store.stats.dailyMs[k] = (Store.stats.dailyMs[k] ?: 0L) + dt
            playStart = 0L
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { c ->
        if (c == AudioManager.AUDIOFOCUS_LOSS || c == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            handler.post { if (playing) pause() }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        listener = null
        if (!playing && !overlayShown && !loadingVoice) stopAll()
        return false
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        Voices.appCtx = applicationContext
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH, "朗读", NotificationManager.IMPORTANCE_LOW)
            ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            ch.setShowBadge(false)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
            val chOv = NotificationChannel(CH_OVERLAY, "悬浮窗", NotificationManager.IMPORTANCE_LOW)
            chOv.setShowBadge(false)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(chOv)
            val chMin = NotificationChannel(CH_MIN, "朗读(不在状态栏显示图标)", NotificationManager.IMPORTANCE_MIN)
            chMin.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            chMin.setShowBadge(false)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(chMin)
        }
        try {
            registerReceiver(object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context?, i: Intent?) {
                    if (playing && getSharedPreferences("settings_hub", MODE_PRIVATE).getBoolean("lock_mode", false)) showLock()
                }
            }.also { screenRx = it }, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF))
        } catch (e: Throwable) {
        }
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "readaloud:tts")
        try {
            val ms = MediaSession(this, "ReadAloud")
            ms.setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    handler.post { play() }
                }

                override fun onPause() {
                    handler.post { pause() }
                }

                override fun onSkipToNext() {
                    handler.post { stepSent(1) }
                }

                override fun onSkipToPrevious() {
                    handler.post { stepSent(-1) }
                }

                override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                    if (action == A_FAV) handler.post {
                        toggleFavorite()
                        refreshUi()
                    } else if (action == "mode") handler.post {
                        setPlMode((Prefs.plMode + 1) % 3)
                        Toast.makeText(this@SpeakService, modeName(), Toast.LENGTH_SHORT).show()
                        refreshUi()
                    }
                }
            })
            ms.isActive = true
            session = ms
        } catch (e: Throwable) {
        }
        val google = "com.google.android.tts"
        val hasGoogle = try {
            packageManager.getPackageInfo(google, 0)
            true
        } catch (e: Exception) {
            false
        }
        systemEngineName = if (hasGoogle) "Google 语音合成" else "系统默认引擎"
        engineName = systemEngineName
        tts = if (hasGoogle) TextToSpeech(applicationContext, this, google) else TextToSpeech(applicationContext, this)
    }

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            Toast.makeText(this, "系统语音引擎初始化失败(仍可使用离线音库)", Toast.LENGTH_LONG).show()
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
            A_NEXT -> stepSent(1)
            A_PREV -> stepSent(-1)
            A_FAV -> {
                toggleFavorite()
                refreshUi()
            }
            A_MODE -> {
                setPlMode((Prefs.plMode + 1) % 3)
                Toast.makeText(this, modeName(), Toast.LENGTH_SHORT).show()
                refreshUi()
            }
            A_STOP -> stopAll()
            A_OVERLAY -> setOverlay(Prefs.overlay)
            A_OVERLAY_OFF -> {
                Prefs.overlay = false
                setOverlay(false)
            }
            A_PLAYLIST -> startPlaylist(
                intent?.getStringArrayExtra("ids")?.toList() ?: emptyList(), intent?.getIntExtra("start", 0) ?: 0
            )
            A_START -> if (Prefs.overlay && Settings.canDrawOverlays(this) && !overlayShown) setOverlay(true)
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

    private var artBook: String? = null
    private var art: android.graphics.Bitmap? = null

    private fun albumArt(): android.graphics.Bitmap? {
        val b = book
        val key = b?.id ?: ""
        if (artBook != key || art == null) {
            art = try {
                (if (b != null) Covers.load(b) else null) ?: ShareCard.logo(this, 256)
            } catch (e: Throwable) {
                null
            }
            artBook = key
        }
        return art
    }

    private fun showLock() {
        val i = Intent(this, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(i)
        } catch (e: Throwable) {
        }
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                val ch = NotificationChannel("lock_fsi", "锁屏控制页", NotificationManager.IMPORTANCE_HIGH)
                ch.setSound(null, null)
                ch.enableVibration(false)
                ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                nm.createNotificationChannel(ch)
            }
            val pi = PendingIntent.getActivity(this, 77, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "lock_fsi") else Notification.Builder(this)
            b.setSmallIcon(R.drawable.ic_stat_vleaf).setContentTitle(book?.title ?: "朗读").setFullScreenIntent(pi, true)
                .setContentIntent(pi).setAutoCancel(true).setCategory(Notification.CATEGORY_ALARM)
            nm.notify(78, b.build())
            handler.postDelayed({ nm.cancel(78) }, 5000)
        } catch (e: Throwable) {
        }
    }

    private fun showAuthor(): Boolean =
        getSharedPreferences("settings_hub", MODE_PRIVATE).getBoolean("notif_author", true)

    private fun modeIcon(): Int = when (Prefs.plMode) {
        1 -> R.drawable.ic_shuffle
        2 -> R.drawable.ic_repeat
        else -> R.drawable.ic_toc
    }

    fun modeName(): String = arrayOf("顺序播放", "乱序播放", "单本循环")[Prefs.plMode.coerceIn(0, 2)]

    private fun updateSession() {
        val ms = session ?: return
        try {
            val b = book
            val md = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, b?.title ?: "朗读")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, if (showAuthor()) (b?.author ?: "") else "")
            albumArt()?.let { md.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
            ms.setMetadata(md.build())
            val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
            val fav = b?.favorite == true
            ms.setPlaybackState(
                PlaybackState.Builder().setActions(actions)
                    .addCustomAction(PlaybackState.CustomAction.Builder("mode", modeName(), modeIcon()).build())
                    .addCustomAction(
                        PlaybackState.CustomAction.Builder(
                            A_FAV, if (fav) "已收藏" else "收藏", if (fav) R.drawable.ic_heart_fill else R.drawable.ic_heart
                        ).build()
                    )
                    .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build()
            )
            ms.isActive = SettingsHub.notifBar(this)
        } catch (e: Throwable) {
        }
    }

    private fun buildNotification(): Notification {
        fun act(a: String, req: Int): PendingIntent = PendingIntent.getService(
            this, req, Intent(this, SpeakService::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        fun action(res: Int, label: String, a: String, req: Int): Notification.Action =
            Notification.Action.Builder(Icon.createWithResource(this, res), label, act(a, req)).build()

        val open = PendingIntent.getActivity(
            this, 9,
            Intent(this, ReaderActivity::class.java).putExtra("id", book?.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        updateSession()
        // 悬浮窗开着但没在朗读时,发一条普通通知,让顶部显示本应用的黑白图标
        if (overlayShown && !playing) {
            val n = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH_OVERLAY) else Notification.Builder(this)
            n.setSmallIcon(R.drawable.ic_stat_vleaf)
                .setColor(0xFF1B1B1B.toInt())
                .setContentTitle("悬浮窗已开启")
                .setContentText(book?.title ?: "书叶集")
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
            if (book != null) n.addAction(action(R.drawable.ic_play, "播放", A_TOGGLE, 2))
            n.addAction(action(R.drawable.ic_close, "关闭悬浮窗", A_OVERLAY_OFF, 6))
            return n.build()
        }
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, if (SettingsHub.statusIcon(this)) CH else CH_MIN) else Notification.Builder(this)
        val fav = book?.favorite == true
        val bar = SettingsHub.notifBar(this)
        b.setSmallIcon(R.drawable.ic_stat_vleaf)
            .setColor(0xFF1B1B1B.toInt())
            .setContentTitle(book?.title ?: "朗读")
            .setContentText(if (showAuthor()) (book?.author ?: "") else "")
            .setContentIntent(open)
            .setOngoing(playing || overlayShown)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (bar) {
            b.addAction(action(modeIcon(), modeName(), A_MODE, 5))
                .addAction(action(R.drawable.ic_prev, "上一句", A_PREV, 1))
                .addAction(action(if (playing) R.drawable.ic_pause else R.drawable.ic_play, if (playing) "暂停" else "播放", A_TOGGLE, 2))
                .addAction(action(R.drawable.ic_next, "下一句", A_NEXT, 3))
                .addAction(action(if (fav) R.drawable.ic_heart_fill else R.drawable.ic_heart, if (fav) "已收藏" else "收藏", A_FAV, 4))
            albumArt()?.let { b.setLargeIcon(it) }
            val style = Notification.MediaStyle().setShowActionsInCompactView(1, 2, 3)
            session?.let { style.setMediaSession(it.sessionToken) }
            b.setStyle(style)
        }
        return b.build()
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
        if (plActive && plCurrentId() != b.id) plStop()
        if (playing) pause()
        val old = content
        if (old != null && old !== c) old.close()
        book = b
        content = c
        val s = if (ch == b.chapter && p == b.para) b.sent else 0
        loadChapter(ch.coerceIn(0, maxOf(0, c.count - 1)), p, s)
    }

    fun loadChapter(c: Int, p: Int, s: Int = 0) {
        if (sleepChapter >= 0 && c != sleepChapter && playing) {
            sleepChapter = -1
            handler.post {
                if (playing) pause()
                Toast.makeText(this, "定时关闭:本章已播完", Toast.LENGTH_LONG).show()
            }
        }
        loadChapterInner(c, p, s)
    }

    private fun loadChapterInner(c: Int, p: Int, s: Int) {
        val ct = content ?: return
        chapter = c
        paras = try {
            ct.paragraphs(c)
        } catch (e: Exception) {
            emptyList()
        }
        para = if (paras.isEmpty()) 0 else p.coerceIn(0, paras.size - 1)
        val n = if (paras.isEmpty()) 1 else Sent.ranges(paras[para]).size
        sent = s.coerceIn(0, maxOf(0, n - 1))
        applyLanguage()
        listener?.onChapter()
    }

    fun applyLanguage() {
        val t = tts ?: return
        if (!ttsReady) return
        val loc = Prefs.locale() ?: detect()
        val r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (pickVoice() == null) {
                Toast.makeText(this, "缺少「" + loc.displayName + "」系统语音包,可在「语音库」里下载离线音库", Toast.LENGTH_LONG).show()
            }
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

    private fun langKey(): String {
        val loc = Prefs.locale() ?: detect()
        return when (loc.language) {
            "zh" -> "zh"
            "ja" -> "ja"
            "en" -> "en"
            else -> ""
        }
    }

    private fun pickVoice(): VoiceModel? {
        val k = langKey()
        if (k.isEmpty()) return null
        val id = Prefs.voice(k)
        if (id.isEmpty()) return null
        val m = Voices.find(id) ?: return null
        return if (Voices.installed(this, m)) m else null
    }

    @Volatile
    private var generatingVoice: TtsVoice? = null

    private fun <T> genGuard(v: TtsVoice, f: () -> T): T {
        generatingVoice = v
        val mk = java.io.File(filesDir, "voice_loading.txt")
        try {
            mk.writeText(v.id)
        } catch (e: Throwable) {
        }
        try {
            return f()
        } finally {
            generatingVoice = null
            try {
                mk.delete()
            } catch (e: Throwable) {
            }
        }
    }

    private fun loadVoice(m: VoiceModel) {
        if (loadingVoice) return
        loadingVoice = true
        Toast.makeText(this, "正在加载离线音库「" + m.name + "」,首次可能需要几秒…", Toast.LENGTH_SHORT).show()
        Thread {
            var v: TtsVoice? = null
            var err = ""
            try {
                v = Voices.load(applicationContext, m)
            } catch (e: Throwable) {
                err = e.message ?: e.javaClass.simpleName
            }
            handler.post {
                loadingVoice = false
                if (instance == null) {
                    v?.release()
                } else if (v != null) {
                    gen++
                    val old = sherpa
                    sherpa = v
                    if (old != null) Thread {
                        var w = 0
                        while (generatingVoice === old && w < 150) {
                            try {
                                Thread.sleep(100)
                            } catch (e: Throwable) {
                            }
                            w++
                        }
                        old.release()
                    }.start()
                    play()
                } else {
                    Toast.makeText(this, "离线音库加载失败:$err,已改用系统语音", Toast.LENGTH_LONG).show()
                    val k = langKey()
                    if (k.isNotEmpty()) Prefs.setVoice(k, "")
                    play()
                }
            }
        }.start()
    }

    fun play() {
        if (content == null || loadingVoice) return
        val m = pickVoice()
        if (m != null) {
            if (sherpa?.id != m.id) {
                loadVoice(m)
                return
            }
            useSherpa = true
            engineName = (if (m.type == "online") "在线音库:" else "离线音库:") + m.name
            piperMode = Voices.isPiper(m)
            piperKind = if (m.type == "piperplus") 2 else if (m.id.startsWith("vits-piper-zh")) 1 else 0
            Sent.weakCut = piperKind != 1
            Sent.minLen = if (piperMode) 9 else 5
        } else {
            piperMode = false
            piperKind = 0
            Sent.weakCut = true
            Sent.minLen = 5
            if (!ttsReady) {
                pendingPlay = true
                return
            }
            useSherpa = false
            engineName = systemEngineName
        }
        playing = true
        if (playStart == 0L) playStart = SystemClock.elapsedRealtime()
        Store.touchDay()
        requestFocus()
        if (wake?.isHeld != true) wake?.acquire(6 * 3600 * 1000L)
        startSpeaking()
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
        tts?.stop()
        abandonFocus()
        if (wake?.isHeld == true) wake?.release()
        para = maxOf(0, paras.size - 1)
        sent = 0
        saveProgress()
        refreshUi()
        if (plActive) {
            handler.post { plNext(true) }
        } else {
            Toast.makeText(this, "已读完", Toast.LENGTH_SHORT).show()
        }
    }

    fun plCurrentId(): String? = if (plActive) plIds.getOrNull(plOrder[plPos]) else null

    private fun buildOrder(start: Int) {
        val idx = plIds.indices.toList()
        if (Prefs.plMode == 1) {
            plOrder = listOf(start) + idx.filter { it != start }.shuffled()
            plPos = 0
        } else {
            plOrder = idx
            plPos = start
        }
    }

    private fun plStop() {
        plIds = emptyList()
        plOrder = emptyList()
        plPos = -1
    }

    fun startPlaylist(ids: List<String>, start: Int) {
        if (ids.isEmpty()) return
        plIds = ids
        buildOrder(start.coerceIn(0, ids.size - 1))
        playPos(plPos)
    }

    fun setPlMode(m: Int) {
        Prefs.plMode = m
        if (plActive) buildOrder(plOrder[plPos])
    }

    private fun playableAt(i: Int): Boolean {
        val idx = plOrder.getOrNull(i) ?: return false
        val id = plIds.getOrNull(idx)
        val b = Store.books.firstOrNull { it.id == id }
        return b != null && b.type != "comic"
    }

    fun plNext(auto: Boolean = false) {
        if (!plActive) return
        if (auto && Prefs.plMode == 2) {
            playPos(plPos)
            return
        }
        var n = plPos + 1
        while (n < plOrder.size && !playableAt(n)) n++
        if (n < plOrder.size) {
            playPos(n)
        } else {
            Toast.makeText(this, if (auto) "书单播放完毕" else "已经是最后一本", Toast.LENGTH_SHORT).show()
            if (auto) plStop()
        }
    }

    fun plPrev() {
        if (!plActive) return
        var n = plPos - 1
        while (n >= 0 && !playableAt(n)) n--
        playPos(if (n >= 0) n else plPos)
    }

    fun queueNext(id: String): Boolean {
        if (!plActive) return false
        val n = plIds.size
        plIds = plIds + id
        val o = plOrder.toMutableList()
        o.add(plPos + 1, n)
        plOrder = o
        return true
    }

    private fun playPos(pos: Int) {
        val idx = plOrder.getOrNull(pos) ?: return
        val id = plIds.getOrNull(idx)
        val b = Store.books.firstOrNull { it.id == id }
        if (b == null || b.type == "comic") {
            if (pos + 1 < plOrder.size) playPos(pos + 1) else plStop()
            return
        }
        plPos = pos
        if (playing) pause()
        Thread {
            val c: BookContent? = try {
                if (b.type == "epub") EpubContent(Store.fileOf(b)) else TxtContent(Store.fileOf(b), b.title)
            } catch (e: Exception) {
                null
            }
            handler.post {
                if (instance == null) {
                    c?.close()
                } else if (c == null) {
                    Toast.makeText(this, "无法打开《" + b.title + "》,已跳过", Toast.LENGTH_SHORT).show()
                    if (pos + 1 < plOrder.size) playPos(pos + 1) else plStop()
                } else {
                    open(b, c, b.chapter, b.para)
                    if (chapter >= c.count - 1 && para >= paras.size - 1) loadChapter(0, 0, 0)
                    play()
                }
            }
        }.start()
    }

    fun toggleFavorite(): Boolean {
        val b = book ?: return false
        b.favorite = !b.favorite
        Store.save()
        return b.favorite
    }

    fun openReader() {
        val b = book
        val i = if (b != null) Intent(this, ReaderActivity::class.java).putExtra("id", b.id) else Intent(this, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    private fun settle(): Boolean {
        val c = content ?: return false
        var guard = 0
        while (true) {
            while (para < paras.size) {
                val s = paras[para]
                val rs = Sent.ranges(s)
                if (sent >= rs.size) {
                    para++
                    sent = 0
                    continue
                }
                if (Sent.speakable(Sent.text(s, rs[sent]))) return true
                sent++
            }
            if (chapter + 1 >= c.count || guard++ > 3000) return false
            loadChapter(chapter + 1, 0, 0)
        }
    }

    private fun startSpeaking() {
        if (!playing) return
        if (!settle()) {
            finishBook()
            return
        }
        if (useSherpa) startSherpa() else speakSystem()
    }

    private fun speakSystem() {
        val t = tts ?: return
        val p = paras[para]
        val text = Sent.text(p, Sent.ranges(p)[sent]).trim()
        val max = minOf(TextToSpeech.getMaxSpeechInputLength(), 3000)
        gen++
        val g = gen
        t.setSpeechRate(Prefs.rate)
        t.setPitch(Prefs.pitch)
        var i = 0
        var first = true
        while (i < text.length) {
            val end = minOf(text.length, i + max)
            t.speak(
                text.substring(i, end), if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                null, "$g:$para:$sent:0"
            )
            first = false
            i = end
        }
        val rsAll = Sent.ranges(p)
        val ms = PauseLess.systemPad(text, sent >= rsAll.size - 1, Prefs.rate)
        t.playSilentUtterance(maxOf(ms, 30L), if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, "$g:$para:$sent:1")
        listener?.onPosition()
        updateNotif()
        overlay?.refresh()
    }

    private fun done(id: String?) {
        if (!playing || useSherpa || id == null) return
        val parts = id.split(':')
        if (parts.size < 4 || parts[0].toIntOrNull() != gen) return
        if (parts[3] != "1") return
        val p = paras.getOrNull(para)
        if (p != null) {
            val rs = Sent.ranges(p)
            if (sent < rs.size) Store.stats.readChars += Sent.text(p, rs[sent]).count { !it.isWhitespace() }
        }
        sent++
        if (++counter % 10 == 0) saveProgress()
        startSpeaking()
    }

    private fun startSherpa() {
        val voice = sherpa ?: return
        val c = content ?: return
        gen++
        val g = gen
        val key = langKey()
        val sid = Prefs.sid(key)
        val speed = Prefs.rate
        val pm = piperMode
        val kind = piperKind
        val q = LinkedBlockingQueue<Item>(2)
        val ch0 = chapter
        val p0 = para
        val s0 = sent

        fun put(it: Item) {
            while (gen == g && !q.offer(it, 200, TimeUnit.MILLISECONDS)) {
            }
        }

        Thread {
            try {
                var fails = 0
                var curCh = ch0
                var ps = c.paragraphs(curCh)
                var p = p0
                var s = s0
                while (gen == g) {
                    if (p >= ps.size) {
                        if (curCh + 1 >= c.count) break
                        curCh++
                        ps = c.paragraphs(curCh)
                        p = 0
                        s = 0
                        continue
                    }
                    val txt = ps[p]
                    val rs = Sent.ranges(txt)
                    if (s >= rs.size) {
                        p++
                        s = 0
                        continue
                    }
                    val st = Sent.text(txt, rs[s]).trim()
                    if (Sent.speakable(st)) {
                        if (kind == 1 && !ZhGuard.ok(java.io.File(filesDir, "voices/" + voice.id), st)) {
                            s++
                            continue
                        }
                        val synth = when (kind) {
                            2 -> Sent.softEnd(st)
                            else -> st
                        }
                        val r = try {
                            genGuard(voice) { voice.generate(synth, sid, speed) }
                        } catch (e: Throwable) {
                            fails++
                            if (fails == 1) {
                                Voices.appCtx?.let { Voices.recordError(it, "朗读某一句失败(已跳过)", "句子:" + st + "\n" + Voices.describe(e)) }
                            }
                            if (fails >= 4) throw e
                            s++
                            continue
                        }
                        val sr = r.second
                        val audio = when (kind) {
                            1 -> PauseFix.insert(Voices.polish(r.first, sr, false, 0, 60, 0.004f), sr, st, speed)
                            2 -> Voices.stretchTail(Voices.polish(r.first, sr, true, 30, 120, 0.002f), sr, Voices.tailStretch())
                            else -> r.first
                        }
                        val lead = if (kind == 2) sr * 60 / 1000 else 0
                        val mul = if (pm) 1.5f else 1f
                        val endOfPara = s == rs.size - 1
                        val ms = (PauseLess.pad(st, endOfPara, speed) * mul).toInt()
                        val pad = (sr.toLong() * ms / 1000L).toInt().coerceAtLeast(0)
                        val audioF = PauseLess.shape(audio, sr, st, endOfPara, speed)
                        val pcm = FloatArray(lead + audioF.size + pad)
                        System.arraycopy(audioF, 0, pcm, lead, audioF.size)
                        put(Item(curCh, p, s, st.count { !it.isWhitespace() }, pcm, sr, false))
                    }
                    s++
                }
                put(Item(0, 0, 0, 0, null, 0, true))
            } catch (e: Throwable) {
                if (gen == g) {
                    handler.post {
                        if (gen == g) {
                            Voices.appCtx?.let { Voices.recordError(it, "离线朗读出错", Voices.describe(e)) }
                            Toast.makeText(this, "朗读出错,详情见 语音库 → 报错记录", Toast.LENGTH_LONG).show()
                            pause()
                        }
                    }
                }
            }
        }.start()

        Thread {
            var track: AudioTrack? = null
            var trackSr = 0
            try {
                while (gen == g) {
                    val it = q.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    if (it.end) {
                        handler.post { if (gen == g) finishBook() }
                        break
                    }
                    val pcm = it.pcm ?: continue
                    handler.post { if (gen == g) onSherpaPosition(it) }
                    if (track == null || trackSr != it.sr) {
                        track?.release()
                        val nt = Pcm.track(it.sr)
                        track = nt
                        trackSr = it.sr
                        nt.play()
                    }
                    val tk = track ?: continue
                    var off = 0
                    while (gen == g && off < pcm.size) {
                        val n = minOf(4096, pcm.size - off)
                        val w = tk.write(pcm, off, n, AudioTrack.WRITE_BLOCKING)
                        if (w <= 0) break
                        off += w
                    }
                    if (gen == g) {
                        handler.post { if (gen == g) Store.stats.readChars += it.len }
                    }
                }
            } catch (e: Throwable) {
                if (gen == g) {
                    Voices.appCtx?.let { Voices.recordError(it, "播放出错", Voices.describe(e)) }
                }
            } finally {
                try {
                    track?.pause()
                    track?.flush()
                    track?.release()
                } catch (e: Throwable) {
                }
            }
        }.start()
    }

    private fun onSherpaPosition(it: Item) {
        if (it.ch != chapter) loadChapter(it.ch, it.p, it.s) else {
            para = it.p
            sent = it.s
        }
        if (++counter % 10 == 0) saveProgress()
        listener?.onPosition()
        updateNotif()
        overlay?.refresh()
    }

    private fun afterMove() {
        if (playing) startSpeaking() else {
            listener?.onPosition()
            updateNotif()
            overlay?.refresh()
        }
    }

    fun seek(p: Int, s: Int = 0) {
        if (p in paras.indices) {
            para = p
            sent = s.coerceAtLeast(0)
            afterMove()
        }
    }

    private fun lastSent(p: Int): Int =
        if (p in paras.indices) Sent.ranges(paras[p]).size - 1 else 0

    fun stepSent(d: Int) {
        val c = content ?: return
        if (d > 0) {
            sent++
            val wasPlaying = playing
            if (!settle()) {
                para = maxOf(0, paras.size - 1)
                sent = maxOf(0, lastSent(para))
            }
            if (!wasPlaying) {
                listener?.onPosition()
                updateNotif()
                overlay?.refresh()
                return
            }
        } else {
            var guard = 0
            do {
                sent--
                if (sent < 0) {
                    para--
                    if (para < 0) {
                        if (chapter > 0) {
                            loadChapter(chapter - 1, Int.MAX_VALUE, 0)
                            para = maxOf(0, paras.size - 1)
                        } else {
                            para = 0
                        }
                    }
                    sent = maxOf(0, lastSent(para))
                    if (chapter == 0 && para == 0 && sent == 0) break
                }
                val ok = para in paras.indices && Sent.speakable(
                    Sent.text(paras[para], Sent.ranges(paras[para]).getOrElse(sent) { 0 until 0 })
                )
                if (ok) break
            } while (guard++ < 200)
        }
        afterMove()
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
        sent = 0
        afterMove()
    }

    var sleepChapter = -1
        private set
    var sleepEndAt = 0L
        private set
    var sleepMinutes = 0
        private set
    private var sleepRunnable: Runnable? = null

    fun cancelSleep() {
        sleepRunnable?.let { handler.removeCallbacks(it) }
        sleepRunnable = null
        sleepEndAt = 0L
        sleepMinutes = 0
        sleepChapter = -1
    }

    fun setSleepMinutes(min: Int) {
        cancelSleep()
        if (min <= 0) return
        sleepMinutes = min
        sleepEndAt = SystemClock.elapsedRealtime() + min * 60000L
        val r = Runnable {
            sleepEndAt = 0L
            sleepMinutes = 0
            sleepRunnable = null
            if (playing) pause()
            Toast.makeText(this, "定时关闭:已暂停朗读", Toast.LENGTH_LONG).show()
        }
        sleepRunnable = r
        handler.postDelayed(r, min * 60000L)
    }

    fun setSleepChapterEnd() {
        cancelSleep()
        sleepChapter = chapter
    }

    fun gotoChapter(i: Int) {
        sleepChapter = -1
        val c = content ?: return
        loadChapter(i.coerceIn(0, c.count - 1), 0)
        afterMove()
    }

    fun jump(ch: Int, p: Int) {
        sleepChapter = -1
        val c = content ?: return
        loadChapter(ch.coerceIn(0, c.count - 1), p)
        afterMove()
    }

    fun applyParams() {
        if (playing) startSpeaking()
    }

    fun voiceChanged() {
        if (playing) {
            pause()
            play()
        }
    }

    fun rememberPosition(p: Int) {
        if (!playing && p in paras.indices && p != para) {
            para = p
            sent = 0
            saveProgress()
        }
    }

    fun saveProgress() {
        val b = book ?: return
        b.chapter = chapter
        b.para = para
        b.sent = sent
        b.modified = System.currentTimeMillis()
        Store.save()
    }

    fun setOverlay(on: Boolean): Boolean {
        if (on) {
            if (!Settings.canDrawOverlays(this)) return false
            if (overlay == null) overlay = Overlay(this)
            overlay?.show()
            overlay?.refresh()
            updateNotif()
        } else {
            overlay?.hide()
            if (!playing && listener == null) stopAll() else updateNotif()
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
        try {
            screenRx?.let { unregisterReceiver(it) }
        } catch (e: Throwable) {
        }
        instance = null
        cancelSleep()
        flushListen()
        gen++
        saveProgress()
        overlay?.hide()
        tts?.stop()
        tts?.shutdown()
        content?.close()
        try {
            session?.release()
        } catch (e: Throwable) {
        }
        val v = sherpa
        sherpa = null
        if (v != null) Thread { v.release() }.start()
        if (wake?.isHeld == true) wake?.release()
        super.onDestroy()
    }
}
