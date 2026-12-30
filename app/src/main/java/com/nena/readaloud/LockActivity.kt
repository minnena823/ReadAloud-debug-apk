package com.nena.readaloud

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class LockActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var cover: ImageView
    private lateinit var title: TextView
    private lateinit var sub: TextView
    private lateinit var play: ImageView
    private lateinit var fav: ImageView
    private lateinit var mode: ImageView
    private lateinit var listRow: LinearLayout
    private lateinit var modeLabel: TextView
    private var shownBook: String? = null
    private var rx: BroadcastReceiver? = null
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
        v.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).also {
            it.leftMargin = dp(6)
            it.rightMargin = dp(6)
        }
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
        val trackH = dp(56)
        val knob = dp(48)
        val track = FrameLayout(this)
        track.background = GradientDrawable().also {
            it.setColor(0x24FFFFFF)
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
                    if (v.translationX > maxX * 0.8f) {
                        unlock()
                    }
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
        window.navigationBarColor = 0xFF0C0C0E.toInt()
        val root = FrameLayout(this)
        root.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF1B1D22.toInt(), 0xFF0C0C0E.toInt())
        )
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(28), dp(56), dp(28), dp(28))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        col.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        cover = ImageView(this)
        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        cover.clipToOutline = true
        cover.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                o.setRoundRect(0, 0, v.width, v.height, dp(18).toFloat())
            }
        }
        cover.elevation = dp(12).toFloat()
        col.addView(cover, LinearLayout.LayoutParams(dp(220), dp(220)).also { it.bottomMargin = dp(32) })

        title = TextView(this)
        title.setTextColor(Color.WHITE)
        title.textSize = 24f
        title.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        title.gravity = Gravity.CENTER
        title.maxLines = 3
        sub = TextView(this)
        sub.setTextColor(0x99FFFFFF.toInt())
        sub.textSize = 14f
        sub.gravity = Gravity.CENTER
        sub.setPadding(0, dp(8), 0, dp(36))
        col.addView(title, LinearLayout.LayoutParams(-1, -2))
        col.addView(sub, LinearLayout.LayoutParams(-1, -2))

        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER
        mode = ibtn(R.drawable.ic_toc, 44, 11, 0.8f) {
            Prefs.plMode = (Prefs.plMode + 1) % 3
            SpeakService.instance?.setPlMode(Prefs.plMode)
            refresh()
        }
        row.addView(mode)
        row.addView(ibtn(R.drawable.ic_prev, 52, 12, 1f) { SpeakService.instance?.stepSent(-1) })
        play = ibtn(R.drawable.ic_pause, 72, 18, 1f) { SpeakService.instance?.toggle() }
        play.setColorFilter(0xFF111111.toInt())
        play.background = GradientDrawable().also {
            it.shape = GradientDrawable.OVAL
            it.setColor(Color.WHITE)
        }
        row.addView(play)
        row.addView(ibtn(R.drawable.ic_next, 52, 12, 1f) { SpeakService.instance?.stepSent(1) })
        fav = ibtn(R.drawable.ic_heart, 44, 11, 0.8f) {
            SpeakService.instance?.toggleFavorite()
            refresh()
        }
        row.addView(fav)
        col.addView(row)

        listRow = LinearLayout(this)
        listRow.gravity = Gravity.CENTER
        listRow.setPadding(0, dp(14), 0, 0)
        listRow.addView(textBtn("上一本") { SpeakService.instance?.plPrev() })
        modeLabel = TextView(this)
        modeLabel.setTextColor(0x80FFFFFF.toInt())
        modeLabel.textSize = 12f
        listRow.addView(modeLabel)
        listRow.addView(textBtn("下一本") { SpeakService.instance?.plNext() })
        col.addView(listRow)

        col.addView(View(this), LinearLayout.LayoutParams(0, 0, 1.2f))
        col.addView(slider())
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
        modeLabel.text = modeNames[Prefs.plMode.coerceIn(0, 2)]
        listRow.visibility = if (s.plActive) View.VISIBLE else View.GONE
        val showCover = getSharedPreferences("settings_hub", MODE_PRIVATE).getBoolean("lock_cover", true)
        if (shownBook != bk?.id) {
            shownBook = bk?.id
            val bmp = try {
                if (showCover && bk != null) Covers.load(bk) else null
            } catch (e: Throwable) {
                null
            }
            if (bmp != null) {
                cover.setImageBitmap(bmp)
                cover.visibility = View.VISIBLE
            } else {
                cover.visibility = View.GONE
            }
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
        try {
            rx?.let { unregisterReceiver(it) }
        } catch (e: Throwable) {
        }
        super.onDestroy()
    }
}
