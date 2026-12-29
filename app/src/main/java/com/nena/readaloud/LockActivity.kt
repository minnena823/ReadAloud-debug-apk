package com.nena.readaloud

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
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

    private fun btn(res: Int, size: Int, click: () -> Unit): ImageView {
        val v = ImageView(this)
        v.setImageResource(res)
        v.setColorFilter(Color.WHITE)
        v.setPadding(dp(12), dp(12), dp(12), dp(12))
        v.setOnClickListener { click() }
        v.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).also {
            it.leftMargin = dp(4)
            it.rightMargin = dp(4)
        }
        return v
    }

    private fun textBtn(t: String, click: () -> Unit): TextView {
        val v = TextView(this)
        v.text = t
        v.setTextColor(Color.WHITE)
        v.textSize = 14f
        v.gravity = Gravity.CENTER
        v.setPadding(dp(18), dp(10), dp(18), dp(10))
        v.setOnClickListener { click() }
        return v
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.setBackgroundColor(0xFF111111.toInt())
        col.setPadding(dp(24), dp(24), dp(24), dp(24))
        cover = ImageView(this)
        cover.scaleType = ImageView.ScaleType.CENTER_CROP
        col.addView(cover, LinearLayout.LayoutParams(dp(200), dp(280)).also { it.bottomMargin = dp(24) })
        title = TextView(this)
        title.setTextColor(Color.WHITE)
        title.textSize = 20f
        title.gravity = Gravity.CENTER
        title.maxLines = 2
        sub = TextView(this)
        sub.setTextColor(0xFFAAAAAA.toInt())
        sub.textSize = 14f
        sub.gravity = Gravity.CENTER
        sub.setPadding(0, dp(6), 0, dp(28))
        col.addView(title)
        col.addView(sub)
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER
        mode = btn(R.drawable.ic_toc, 48) {
            Prefs.plMode = (Prefs.plMode + 1) % 3
            SpeakService.instance?.setPlMode(Prefs.plMode)
            refresh()
        }
        row.addView(mode)
        row.addView(btn(android.R.drawable.ic_media_previous, 56) { SpeakService.instance?.stepSent(-1) })
        play = btn(android.R.drawable.ic_media_pause, 72) { SpeakService.instance?.toggle() }
        row.addView(play)
        row.addView(btn(android.R.drawable.ic_media_next, 56) { SpeakService.instance?.stepSent(1) })
        fav = btn(R.drawable.ic_heart, 48) {
            SpeakService.instance?.toggleFavorite()
            refresh()
        }
        row.addView(fav)
        col.addView(row)
        listRow = LinearLayout(this)
        listRow.gravity = Gravity.CENTER
        listRow.setPadding(0, dp(16), 0, 0)
        listRow.addView(textBtn("上一本") { SpeakService.instance?.plPrev() })
        modeLabel = TextView(this)
        modeLabel.setTextColor(0xFF888888.toInt())
        modeLabel.textSize = 13f
        listRow.addView(modeLabel)
        listRow.addView(textBtn("下一本") { SpeakService.instance?.plNext() })
        col.addView(listRow)
        val hint = TextView(this)
        hint.text = "解锁手机后自动关闭"
        hint.setTextColor(0xFF666666.toInt())
        hint.textSize = 12f
        hint.gravity = Gravity.CENTER
        hint.setPadding(0, dp(36), 0, 0)
        col.addView(hint)
        setContentView(col)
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
        play.setImageResource(if (s.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        fav.setImageResource(if (bk?.favorite == true) R.drawable.ic_heart_fill else R.drawable.ic_heart)
        mode.setImageResource(
            when (Prefs.plMode) {
                1 -> R.drawable.ic_shuffle
                2 -> R.drawable.ic_repeat
                else -> R.drawable.ic_toc
            }
        )
        modeLabel.text = modeNames[Prefs.plMode.coerceIn(0, 2)]
        listRow.visibility = if (s.plActive) android.view.View.VISIBLE else android.view.View.GONE
        val showCover = getSharedPreferences("settings_hub", MODE_PRIVATE).getBoolean("lock_cover", true)
        if (!showCover) {
            cover.visibility = android.view.View.GONE
        } else if (shownBook != bk?.id) {
            shownBook = bk?.id
            cover.visibility = android.view.View.VISIBLE
            val bmp = try {
                (if (bk != null) Covers.load(bk) else null) ?: ShareCard.logo(this, 256)
            } catch (e: Throwable) {
                null
            }
            if (bmp != null) {
                cover.setImageBitmap(bmp)
                cover.scaleType = ImageView.ScaleType.CENTER_CROP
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
