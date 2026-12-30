package com.nena.readaloud

import android.content.Context
import android.content.Intent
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
        col.gravity = Gravity.CENTER
        col.setPadding(dp(24), 0, dp(24), dp(40))

        val logo = ImageView(this)
        logo.setImageResource(R.drawable.ic_ball)
        logo.scaleType = ImageView.ScaleType.CENTER_INSIDE
        logo.setPadding(dp(16), dp(16), dp(16), dp(16))
        logo.background = GradientDrawable().also {
            it.setColor(Color.WHITE)
            it.cornerRadius = dp(28).toFloat()
        }
        logo.elevation = dp(6).toFloat()
        col.addView(logo, LinearLayout.LayoutParams(dp(96), dp(96)))

        val name = TextView(this)
        name.text = "书叶集"
        name.textSize = 24f
        name.gravity = Gravity.CENTER
        name.setTextColor(Pal.text)
        name.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        col.addView(name, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(20) })

        val en = TextView(this)
        en.text = "Vleaf"
        en.textSize = 13f
        en.gravity = Gravity.CENTER
        en.letterSpacing = 0.25f
        en.setTextColor(Pal.sub)
        col.addView(en, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(4) })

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
        v.textSize = 13f
        v.gravity = Gravity.CENTER
        v.setTextColor(Pal.sub)
        v.setPadding(dp(14), dp(5), dp(14), dp(5))
        v.background = GradientDrawable().also {
            it.setColor(Pal.card)
            it.cornerRadius = dp(16).toFloat()
        }
        col.addView(v, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(14) })

        val err = TextView(this)
        err.text = "报错记录  ›"
        err.textSize = 14f
        err.gravity = Gravity.CENTER
        err.setTextColor(Pal.accent)
        err.setPadding(dp(18), dp(10), dp(18), dp(10))
        err.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra("page", "errors"))
        }
        col.addView(err, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(36) })

        root.addView(col, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }
}
