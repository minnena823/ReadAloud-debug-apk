package com.nena.readaloud

import android.animation.ObjectAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class LockCoverView(ctx: Context) : View(ctx) {
    var bmp: Bitmap? = null
        set(v) {
            field = v
            invalidate()
        }
    var shape = 0
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun shader(b: Bitmap, d: Float, cx: Float, cy: Float): BitmapShader {
        val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val sc = maxOf(d / b.width, d / b.height)
        val m = Matrix()
        m.setScale(sc, sc)
        m.postTranslate(cx - b.width * sc / 2f, cy - b.height * sc / 2f)
        sh.setLocalMatrix(m)
        return sh
    }

    override fun onDraw(c: Canvas) {
        val b = bmp ?: return
        val s = minOf(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        when (shape) {
            0 -> {
                p.shader = null
                p.style = Paint.Style.FILL
                p.color = 0x40000000
                c.drawCircle(cx, cy, s / 2f, p)
                p.color = 0xFF0B0B0B.toInt()
                c.drawCircle(cx, cy, s * 0.44f, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1f
                p.color = 0x14FFFFFF
                var r = s * 0.31f
                while (r < s * 0.43f) {
                    c.drawCircle(cx, cy, r, p)
                    r += s * 0.02f
                }
                p.style = Paint.Style.FILL
                p.shader = shader(b, s * 0.56f, cx, cy)
                c.drawCircle(cx, cy, s * 0.28f, p)
                p.shader = null
                p.color = 0xFF0B0B0B.toInt()
                c.drawCircle(cx, cy, s * 0.025f, p)
            }
            1 -> {
                p.shader = shader(b, s * 0.9f, cx, cy)
                c.drawCircle(cx, cy, s * 0.45f, p)
            }
            2 -> {
                val d = s * 0.9f
                p.shader = shader(b, d, cx, cy)
                c.drawRoundRect(RectF(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2), s * 0.07f, s * 0.07f, p)
            }
            else -> {
                val d = s * 0.9f
                p.shader = shader(b, d, cx, cy)
                c.drawRect(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2, p)
            }
        }
    }
}

class LockActivity : Activity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var cover: LockCoverView
    private lateinit var title: TextView
    private lateinit var sub: TextView
    private lateinit var play: ImageView
    private lateinit var fav: ImageView
    private lateinit var mode: ImageView
    private lateinit var listRow: LinearLayout
    private lateinit var modeLabel: TextView
    private lateinit var bookPrev: ImageView
    private lateinit var bookNext: ImageView
    private lateinit var fill: View
    private lateinit var rest: View
    private lateinit var progLabel: TextView
    private var shownKey: String? = null
    private var rx: BroadcastReceiver? = null
    private var spin: ObjectAnimator? = null
    private val modeNames = arrayOf("顺序播放", "乱序播放", "单本循环")
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 600)
        }
    }

    private fun dp(x: Int): Int = (x * resources.displayMetrics.density + 0.5f).toInt()

    private fun ibtn(res: Int, sizeDp: Int, padDp: Int, alpha: Float, click: () -> Unit): ImageView {
        val v = ImageView(this)
        v.setImageResource(res)
        v.setColorFilter(Color.WHITE)
        v.alpha = alpha
        v.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp))
        v.setOnClickListener { click() }
        v.layoutParams = LinearLayout.LayoutParams(0, dp(sizeDp), 1f)
        return v
    }

    private fun textBtn(t: String, click: () -> Unit): TextView {
        val v = TextView(this)
        v.text = t
        v.setTextColor(0xCCFFFFFF.toInt())
        v.textSize = 13f
        v.gravity = Gravity.CENTER
        v.setPadding(dp(14), dp(8), dp(14), dp(8))
        v.setOnClickListener { click() }
        return v
    }

    private fun unlock() {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (Build.VERSION.SDK_INT >= 26) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    finish()
                }

                override fun onDismissCancelled() {}
                override fun onDismissError() {
                    finish()
                }
            })
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
            finish()
        }
    }

    private fun slider(): FrameLayout {
        val trackH = dp(54)
        val knob = dp(46)
        val track = FrameLayout(this)
        track.background = GradientDrawable().also {
            it.setColor(0x22FFFFFF)
            it.cornerRadius = trackH / 2f
        }
        val hint = TextView(this)
        hint.text = "滑动解锁"
        hint.setTextColor(0x99FFFFFF.toInt())
        hint.textSize = 14f
        hint.gravity = Gravity.CENTER
        track.addView(hint, FrameLayout.LayoutParams(-1, -1))
        val k = ImageView(this)
        k.setImageResource(R.drawable.ic_next)
        k.setColorFilter(0xFF111111.toInt())
        k.setPadding(dp(12), dp(12), dp(12), dp(12))
        k.background = GradientDrawable().also {
            it.shape = GradientDrawable.OVAL
            it.setColor(Color.WHITE)
        }
        val lp = FrameLayout.LayoutParams(knob, knob)
        lp.leftMargin = dp(4)
        lp.gravity = Gravity.CENTER_VERTICAL
        track.addView(k, lp)
        var downX = 0f
        k.setOnTouchListener { v, e ->
            val maxX = (track.width - knob - dp(8)).toFloat()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX - v.translationX
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val x = (e.rawX - downX).coerceIn(0f, maxX)
                    v.translationX = x
                    hint.alpha = 1f - x / maxX
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (v.translationX > maxX * 0.8f) unlock()
                    v.animate().translationX(0f).setDuration(180).start()
                    hint.animate().alpha(1f).setDuration(180).start()
                    true
                }
                else -> false
            }
        }
        track.layoutParams = LinearLayout.LayoutParams(-1, trackH)
        return track
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.BLACK
        root = FrameLayout(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(24), dp(48), dp(24), dp(24))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        cover = LockCoverView(this)
        val side = resources.displayMetrics.widthPixels - dp(24)
        col.addView(cover, LinearLayout.LayoutParams(side, side).also {
            it.gravity = Gravity.CENTER_HORIZONTAL
            it.bottomMargin = dp(8)
        })
        col.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))

        title = TextView(this)
        title.setTextColor(Color.WHITE)
        title.textSize = 22f
        title.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        title.maxLines = 2
        title.setPadding(0, dp(8), 0, 0)
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        sub = TextView(this)
        sub.setTextColor(0x99FFFFFF.toInt())
        sub.textSize = 14f
        sub.maxLines = 1
        sub.setPadding(0, dp(6), 0, dp(34))
        col.addView(title, LinearLayout.LayoutParams(-1, -2))
        col.addView(sub, LinearLayout.LayoutParams(-1, -2))

        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        fill = View(this)
        fill.setBackgroundColor(Color.WHITE)
        rest = View(this)
        rest.setBackgroundColor(0x40FFFFFF)
        bar.addView(fill, LinearLayout.LayoutParams(0, dp(2), 0f))
        bar.addView(rest, LinearLayout.LayoutParams(0, dp(2), 1f))
        col.addView(bar, LinearLayout.LayoutParams(-1, dp(12)).also { it.topMargin = dp(10) })
        progLabel = TextView(this)
        listRow = LinearLayout(this)
        modeLabel = TextView(this)

        val sub2 = LinearLayout(this)
        sub2.gravity = Gravity.CENTER_VERTICAL
        sub2.setPadding(0, dp(6), 0, dp(14))
        mode = ibtn(R.drawable.ic_toc, 36, 8, 0.75f) {
            Prefs.plMode = (Prefs.plMode + 1) % 3
            SpeakService.instance?.setPlMode(Prefs.plMode)
            refresh()
        }
        sub2.addView(mode, LinearLayout.LayoutParams(dp(40), dp(36)))
        sub2.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        fav = ibtn(R.drawable.ic_heart, 36, 8, 0.75f) {
            SpeakService.instance?.toggleFavorite()
            refresh()
        }
        sub2.addView(fav, LinearLayout.LayoutParams(dp(40), dp(36)))
        col.addView(sub2, LinearLayout.LayoutParams(-1, -2))

        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        bookPrev = ibtn(R.drawable.ic_prev, 52, 13, 1f) {
            val s = SpeakService.instance
            if (s != null && s.plActive) s.plPrev() else android.widget.Toast.makeText(this, "当前不是书单播放", android.widget.Toast.LENGTH_SHORT).show()
        }
        row.addView(bookPrev)
        row.addView(ibtn(R.drawable.ic_ch_prev, 52, 13, 1f) { SpeakService.instance?.let { it.gotoChapter(it.chapter - 1) } })
        play = ibtn(R.drawable.ic_pause, 72, 12, 1f) { SpeakService.instance?.toggle() }
        row.addView(play)
        row.addView(ibtn(R.drawable.ic_ch_next, 52, 13, 1f) { SpeakService.instance?.let { it.gotoChapter(it.chapter + 1) } })
        bookNext = ibtn(R.drawable.ic_next, 52, 13, 1f) {
            val s = SpeakService.instance
            if (s != null && s.plActive) s.plNext() else android.widget.Toast.makeText(this, "当前不是书单播放", android.widget.Toast.LENGTH_SHORT).show()
        }
        row.addView(bookNext)
        col.addView(row, LinearLayout.LayoutParams(-1, dp(76)))

        col.addView(View(this), LinearLayout.LayoutParams(0, dp(14)))
        col.addView(slider())
        setBg(null)
        setContentView(root)
        rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                finish()
            }
        }
        try {
            registerReceiver(rx, IntentFilter(Intent.ACTION_USER_PRESENT))
        } catch (e: Throwable) {
        }
    }

    private fun setBg(bmp: Bitmap?) {
        var top = 0xFF22242A.toInt()
        if (bmp != null) {
            try {
                val px = Bitmap.createScaledBitmap(bmp, 1, 1, true).getPixel(0, 0)
                val hsv = FloatArray(3)
                Color.colorToHSV(px, hsv)
                hsv[1] = (hsv[1] * 0.8f).coerceAtMost(0.7f)
                hsv[2] = 0.28f
                top = Color.HSVToColor(hsv)
            } catch (e: Throwable) {
            }
        }
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, 0xFF0A0A0B.toInt()))
    }

    private fun refresh() {
        val s = SpeakService.instance
        if (s == null) {
            finish()
            return
        }
        val bk = s.book
        title.text = bk?.title ?: "朗读"
        sub.text = if (getSharedPreferences("settings_hub", MODE_PRIVATE).getBoolean("notif_author", true)) (bk?.author ?: "") else ""
        sub.visibility = if (sub.text.isEmpty()) View.GONE else View.VISIBLE
        play.setImageResource(if (s.playing) R.drawable.ic_pause else R.drawable.ic_play)
        fav.setImageResource(if (bk?.favorite == true) R.drawable.ic_heart_fill else R.drawable.ic_heart)
        mode.setImageResource(
            when (Prefs.plMode) {
                1 -> R.drawable.ic_shuffle
                2 -> R.drawable.ic_repeat
                else -> R.drawable.ic_toc
            }
        )
        bookPrev.alpha = if (s.plActive) 1f else 0.3f
        bookNext.alpha = if (s.plActive) 1f else 0.3f
        val total = maxOf(1, s.paras.size)
        val frac = (s.para.toFloat() / total).coerceIn(0f, 1f)
        (fill.layoutParams as LinearLayout.LayoutParams).weight = frac
        (rest.layoutParams as LinearLayout.LayoutParams).weight = 1f - frac
        fill.requestLayout()
        val sp = getSharedPreferences("settings_hub", MODE_PRIVATE)
        val showCover = sp.getBoolean("lock_cover", true)
        val shape = sp.getInt("lock_shape", 0)
        val key = (bk?.id ?: "") + showCover + shape
        if (shownKey != key) {
            shownKey = key
            val bmp = try {
                if (showCover && bk != null) Covers.load(bk) else null
            } catch (e: Throwable) {
                null
            }
            cover.shape = shape
            cover.bmp = bmp
            cover.visibility = if (bmp != null) View.VISIBLE else View.GONE
            setBg(bmp)
        }
        val rotating = cover.visibility == View.VISIBLE && shape <= 1 && sp.getBoolean("lock_spin", true)
        if (rotating) {
            if (spin == null) {
                spin = ObjectAnimator.ofFloat(cover, View.ROTATION, 0f, 360f).also {
                    it.duration = 24000
                    it.interpolator = LinearInterpolator()
                    it.repeatCount = ObjectAnimator.INFINITE
                    it.start()
                }
            }
            if (s.playing) spin?.let { if (it.isPaused) it.resume() } else spin?.let { if (it.isRunning && !it.isPaused) it.pause() }
        } else {
            spin?.cancel()
            spin = null
            cover.rotation = 0f
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() {
        spin?.cancel()
        try {
            rx?.let { unregisterReceiver(it) }
        } catch (e: Throwable) {
        }
        super.onDestroy()
    }
}
