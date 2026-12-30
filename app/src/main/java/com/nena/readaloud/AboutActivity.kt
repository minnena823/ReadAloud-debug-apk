package com.nena.readaloud

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat

class AboutActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    private fun dp(x: Int): Int = (x * resources.displayMetrics.density + 0.5f).toInt()

    private fun darker(c: Int, f: Float): Int =
        Color.rgb((Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())

    private fun tv(t: String, size: Float, color: Int): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = Pal.round(Pal.card, dp(16).toFloat())
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(dp(16), dp(14), dp(16), 0)
        c.layoutParams = lp
        return c
    }

    private fun row(name: String, value: String, click: (() -> Unit)? = null): View {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(18), dp(15), dp(18), dp(15))
        r.addView(tv(name, 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        val v = tv(value, 14f, if (click != null) Pal.accent else Pal.sub)
        v.gravity = Gravity.END
        v.maxLines = 2
        r.addView(v, LinearLayout.LayoutParams(-2, -2))
        if (click != null) r.setOnClickListener { click() }
        return r
    }

    private fun divider(): View {
        val d = View(this)
        d.setBackgroundColor((Pal.sub and 0x00FFFFFF) or 0x22000000)
        val lp = LinearLayout.LayoutParams(-1, 1)
        lp.setMargins(dp(18), 0, dp(18), 0)
        d.layoutParams = lp
        return d
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val top = Pal.accent
        val bottom = darker(top, 0.72f)
        window.statusBarColor = top
        window.navigationBarColor = Pal.bg
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        var ver = "1.0"
        var code = ""
        try {
            val pi = packageManager.getPackageInfo(packageName, 0)
            ver = pi.versionName ?: ver
            code = if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toString() else @Suppress("DEPRECATION") pi.versionCode.toString()
        } catch (e: Throwable) {
        }

        val sv = ScrollView(this)
        sv.setBackgroundColor(Pal.bg)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL

        val heroBox = FrameLayout(this)
        val hero = LinearLayout(this)
        hero.orientation = LinearLayout.VERTICAL
        hero.gravity = Gravity.CENTER_HORIZONTAL
        hero.setPadding(dp(24), dp(56), dp(24), dp(40))
        val g = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom))
        val rr = dp(32).toFloat()
        g.cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, rr, rr, rr, rr)
        hero.background = g

        val logoWrap = FrameLayout(this)
        logoWrap.background = GradientDrawable().also {
            it.shape = GradientDrawable.OVAL
            it.setColor(Color.WHITE)
        }
        logoWrap.elevation = dp(8).toFloat()
        val logo = ImageView(this)
        logo.setImageResource(R.drawable.ic_ball)
        logo.scaleType = ImageView.ScaleType.CENTER_INSIDE
        logo.setPadding(dp(18), dp(18), dp(18), dp(18))
        logoWrap.addView(logo, FrameLayout.LayoutParams(-1, -1))
        hero.addView(logoWrap, LinearLayout.LayoutParams(dp(96), dp(96)))

        val name = tv("书叶集", 26f, Color.WHITE)
        name.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        hero.addView(name, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(18) })
        val en = tv("Vleaf", 13f, 0xCCFFFFFF.toInt())
        en.letterSpacing = 0.3f
        hero.addView(en, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(2) })
        val chip = tv("版本 " + ver + (if (code.isNotEmpty()) " (" + code + ")" else ""), 12f, Color.WHITE)
        chip.setPadding(dp(14), dp(5), dp(14), dp(5))
        chip.background = GradientDrawable().also {
            it.setColor(0x33FFFFFF)
            it.cornerRadius = dp(14).toFloat()
        }
        hero.addView(chip, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = dp(16) })
        heroBox.addView(hero, FrameLayout.LayoutParams(-1, -2))

        val back = ImageView(this)
        back.setImageResource(R.drawable.ic_back)
        back.setColorFilter(Color.WHITE)
        back.setPadding(dp(12), dp(12), dp(12), dp(12))
        back.setOnClickListener { finish() }
        heroBox.addView(back, FrameLayout.LayoutParams(dp(48), dp(48)).also { it.topMargin = dp(6); it.leftMargin = dp(6) })
        col.addView(heroBox, LinearLayout.LayoutParams(-1, -2))

        val c1 = card()
        c1.addView(row("应用名称", "书叶集 Vleaf"))
        c1.addView(divider())
        c1.addView(row("包名", packageName))
        c1.addView(divider())
        c1.addView(row("版本", ver))
        col.addView(c1)

        val c2 = card()
        c2.addView(row("报错记录", "查看  ›") {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra("page", "errors"))
        })
        col.addView(c2)

        val c3 = card()
        val t3 = tv("朗读引擎:系统语音、sherpa-onnx、piper-plus,以及 Edge TTS 等在线音库。", 13f, Pal.sub)
        t3.setLineSpacing(0f, 1.25f)
        t3.setPadding(dp(18), dp(15), dp(18), dp(15))
        c3.addView(t3)
        col.addView(c3)

        col.addView(View(this), LinearLayout.LayoutParams(-1, dp(32)))
        sv.addView(col)
        setContentView(sv)
    }
}
