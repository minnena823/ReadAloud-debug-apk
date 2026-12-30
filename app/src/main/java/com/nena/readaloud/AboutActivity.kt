package com.nena.readaloud

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class AboutActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    private fun dp(x: Int): Int = (x * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Pal.bg
        window.navigationBarColor = Pal.bg
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)
        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(8), dp(28), dp(8), dp(6))
        val back = ImageView(this)
        back.setImageResource(R.drawable.ic_back)
        back.setColorFilter(Pal.text)
        back.setPadding(dp(10), dp(10), dp(10), dp(10))
        back.setOnClickListener { finish() }
        bar.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val t = TextView(this)
        t.text = "关于"
        t.textSize = 18f
        t.setTextColor(Pal.text)
        t.setPadding(dp(8), 0, 0, 0)
        bar.addView(t)
        root.addView(bar)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(24), dp(56), dp(24), dp(24))
        val logo = ImageView(this)
        logo.setImageResource(R.drawable.ic_ball)
        logo.scaleType = ImageView.ScaleType.CENTER_INSIDE
        logo.setPadding(dp(14), dp(14), dp(14), dp(14))
        logo.background = GradientDrawable().also {
            it.setColor(Color.WHITE)
            it.cornerRadius = dp(26).toFloat()
            it.setStroke(dp(1), Pal.line)
        }
        col.addView(logo, LinearLayout.LayoutParams(dp(96), dp(96)))
        val name = TextView(this)
        name.text = "书叶集"
        name.textSize = 24f
        name.setTextColor(Pal.text)
        name.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        name.setPadding(0, dp(18), 0, 0)
        col.addView(name)
        val en = TextView(this)
        en.text = "Vleaf"
        en.textSize = 15f
        en.letterSpacing = 0.12f
        en.setTextColor(Pal.sub)
        en.setPadding(0, dp(4), 0, 0)
        col.addView(en)
        var ver = "1.0"
        var code = ""
        try {
            val pi = packageManager.getPackageInfo(packageName, 0)
            ver = pi.versionName ?: ver
            code = if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toString() else @Suppress("DEPRECATION") pi.versionCode.toString()
        } catch (e: Throwable) {
        }
        val v = TextView(this)
        v.text = "版本 " + ver + (if (code.isNotEmpty()) " (" + code + ")" else "")
        v.textSize = 14f
        v.setTextColor(Pal.sub)
        v.setPadding(0, dp(18), 0, 0)
        col.addView(v)
        val d = TextView(this)
        d.text = "听书与阅读,在一起"
        d.textSize = 13f
        d.setTextColor(Pal.sub)
        d.setPadding(0, dp(6), 0, 0)
        col.addView(d)
        root.addView(col, LinearLayout.LayoutParams(-1, 0, 1f))
        val foot = TextView(this)
        foot.text = "Vleaf · 书叶集"
        foot.textSize = 12f
        foot.gravity = Gravity.CENTER
        foot.setTextColor(Pal.sub)
        foot.setPadding(0, dp(8), 0, dp(28))
        root.addView(foot, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
    }
}
