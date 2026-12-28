package com.nena.readaloud

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

object SettingsUi {
    private fun label(act: AppCompatActivity, t: String, size: Float = 13f, color: Int = Pal.sub): TextView {
        val v = TextView(act)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun pill(act: AppCompatActivity, t: String, on: Boolean, click: () -> Unit): TextView {
        val v = label(act, t, 13f, if (on) 0xFFFFFFFF.toInt() else Pal.text)
        v.gravity = Gravity.CENTER
        v.setPadding(act.dp(14), act.dp(7), act.dp(14), act.dp(7))
        v.background = Pal.round(if (on) Pal.accent else Pal.card, act.dp(16).toFloat())
        v.setOnClickListener { click() }
        return v
    }

    private fun container(act: AppCompatActivity): Pair<BottomSheetDialog, LinearLayout> {
        val dlg = BottomSheetDialog(act)
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        val g = GradientDrawable()
        g.setColor(Pal.bg)
        val r = act.dp(18).toFloat()
        g.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        box.background = g
        box.setPadding(act.dp(20), act.dp(16), act.dp(20), act.dp(18))
        return Pair(dlg, box)
    }

    private fun present(dlg: BottomSheetDialog, box: View, dim: Boolean) {
        dlg.setContentView(box)
        dlg.show()
        dlg.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
        if (!dim) dlg.window?.setDimAmount(0f)
        dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dlg.behavior.skipCollapsed = true
    }

    private fun stepper(act: AppCompatActivity, name: String, value: () -> String, minus: () -> Unit, plus: () -> Unit): LinearLayout {
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val n = label(act, name)
        row.addView(n)
        val val_ = label(act, value(), 14f, Pal.text)
        val_.gravity = Gravity.CENTER
        fun btn(t: String, f: () -> Unit): TextView {
            val b = label(act, t, 16f, Pal.text)
            b.gravity = Gravity.CENTER
            b.background = Pal.round(Pal.card, act.dp(16).toFloat())
            b.setOnClickListener {
                f()
                val_.text = value()
            }
            return b
        }
        val lp = LinearLayout.LayoutParams(act.dp(34), act.dp(32))
        lp.leftMargin = act.dp(10)
        row.addView(btn("−", minus), lp)
        row.addView(val_, LinearLayout.LayoutParams(act.dp(44), -2))
        row.addView(btn("+", plus), LinearLayout.LayoutParams(act.dp(34), act.dp(32)))
        return row
    }

    fun show(act: AppCompatActivity, onChange: () -> Unit, pickFont: (() -> Unit)?) {
        val (dlg, box) = container(act)

        val r1 = LinearLayout(act)
        r1.orientation = LinearLayout.HORIZONTAL
        r1.addView(stepper(act, "字号", { Prefs.font.toString() }, {
            Prefs.font = (Prefs.font - 1).coerceAtLeast(12)
            onChange()
        }, {
            Prefs.font = (Prefs.font + 1).coerceAtMost(48)
            onChange()
        }), LinearLayout.LayoutParams(0, -2, 1f))
        r1.addView(stepper(act, "行距", { String.format("%.1f", Prefs.lineSp) }, {
            Prefs.lineSp = (Prefs.lineSp - 0.1f).coerceAtLeast(1.0f)
            onChange()
        }, {
            Prefs.lineSp = (Prefs.lineSp + 0.1f).coerceAtMost(2.6f)
            onChange()
        }), LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(r1)

        val r2 = LinearLayout(act)
        r2.orientation = LinearLayout.HORIZONTAL
        r2.gravity = Gravity.CENTER_VERTICAL
        r2.setPadding(0, act.dp(16), 0, 0)
        r2.addView(label(act, "背景"))
        val cur = if (Prefs.night) 5 else Prefs.theme.coerceIn(0, 4)
        val circles = ArrayList<View>()
        for ((i, th) in Themes.list.withIndex()) {
            val v = View(act)
            val g = GradientDrawable()
            g.shape = GradientDrawable.OVAL
            g.setColor(th.bg)
            g.setStroke(act.dp(if (i == cur) 2 else 1), if (i == cur) Pal.accent else 0xFFBDBDBD.toInt())
            v.background = g
            val lp = LinearLayout.LayoutParams(act.dp(30), act.dp(30))
            lp.leftMargin = act.dp(12)
            v.layoutParams = lp
            v.setOnClickListener {
                if (i == 5) {
                    Prefs.night = true
                } else {
                    Prefs.night = false
                    Prefs.theme = i
                }
                onChange()
                dlg.dismiss()
            }
            r2.addView(v)
            circles.add(v)
        }
        box.addView(r2)

        val r3 = LinearLayout(act)
        r3.orientation = LinearLayout.HORIZONTAL
        r3.gravity = Gravity.CENTER_VERTICAL
        r3.setPadding(0, act.dp(16), 0, 0)
        r3.addView(label(act, "字体"))
        val hs = HorizontalScrollView(act)
        hs.isHorizontalScrollBarEnabled = false
        val chips = LinearLayout(act)
        chips.orientation = LinearLayout.HORIZONTAL
        hs.addView(chips)
        r3.addView(hs, LinearLayout.LayoutParams(0, -2, 1f).also { it.leftMargin = act.dp(12) })
        fun renderFonts() {
            chips.removeAllViews()
            val names = ArrayList(Fonts.names)
            if (Prefs.fontFile.isNotEmpty()) names.add("自定义")
            for ((i, n) in names.withIndex()) {
                val c = pill(act, n.substringBefore("(") , Prefs.fontIdx == i) {
                    Prefs.fontIdx = i
                    onChange()
                    renderFonts()
                }
                val lp = LinearLayout.LayoutParams(-2, -2)
                lp.rightMargin = act.dp(8)
                chips.addView(c, lp)
            }
            if (pickFont != null) {
                val c = pill(act, "导入字体+", false) {
                    dlg.dismiss()
                    pickFont()
                }
                chips.addView(c)
            }
        }
        renderFonts()
        box.addView(r3)

        val r4 = LinearLayout(act)
        r4.orientation = LinearLayout.HORIZONTAL
        r4.gravity = Gravity.CENTER_VERTICAL
        r4.setPadding(0, act.dp(16), 0, 0)
        r4.addView(label(act, "段首缩进"))
        val sw = SwitchCompat(act)
        sw.isChecked = Prefs.indent
        sw.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sw.setOnCheckedChangeListener { _, on ->
            Prefs.indent = on
            onChange()
        }
        r4.addView(sw, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = act.dp(10) })
        r4.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
        val b1 = label(act, "朗读设置", 14f, Pal.accent)
        b1.setPadding(act.dp(10), act.dp(6), act.dp(10), act.dp(6))
        b1.setOnClickListener {
            dlg.dismiss()
            listen(act)
        }
        val b2 = label(act, "语音库", 14f, Pal.accent)
        b2.setPadding(act.dp(10), act.dp(6), 0, act.dp(6))
        b2.setOnClickListener {
            dlg.dismiss()
            act.startActivity(Intent(act, VoiceActivity::class.java))
        }
        r4.addView(b1)
        r4.addView(b2)
        box.addView(r4)

        present(dlg, box, false)
    }

    fun listen(act: AppCompatActivity) {
        val svc = SpeakService.instance
        val (dlg, box) = container(act)
        box.addView(label(act, "朗读设置", 16f, Pal.text))

        fun bar(max: Int, prog: Int, change: (Int) -> Unit, done: () -> Unit): SeekBar {
            val sb = SeekBar(act)
            sb.max = max
            sb.progress = prog
            sb.progressTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
            sb.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(x: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) change(p)
                }

                override fun onStartTrackingTouch(x: SeekBar?) {}
                override fun onStopTrackingTouch(x: SeekBar?) {
                    done()
                }
            })
            return sb
        }

        val rl = label(act, "语速 " + String.format("%.1f", Prefs.rate) + "x", 13f, Pal.sub)
        rl.setPadding(0, act.dp(14), 0, 0)
        box.addView(rl)
        box.addView(bar(25, Math.round((Prefs.rate - 0.5f) * 10), { p ->
            Prefs.rate = 0.5f + p / 10f
            rl.text = "语速 " + String.format("%.1f", Prefs.rate) + "x"
        }, { svc?.applyParams() }))
        val pl = label(act, "语调(仅系统语音) " + String.format("%.2f", Prefs.pitch), 13f, Pal.sub)
        pl.setPadding(0, act.dp(10), 0, 0)
        box.addView(pl)
        box.addView(bar(30, Math.round((Prefs.pitch - 0.5f) / 0.05f), { p ->
            Prefs.pitch = 0.5f + p * 0.05f
            pl.text = "语调(仅系统语音) " + String.format("%.2f", Prefs.pitch)
        }, { svc?.applyParams() }))

        val lg = label(act, "朗读语言", 13f, Pal.sub)
        lg.setPadding(0, act.dp(14), 0, act.dp(6))
        box.addView(lg)
        val chips = LinearLayout(act)
        chips.orientation = LinearLayout.VERTICAL
        fun renderLang() {
            chips.removeAllViews()
            for (start in Prefs.LANGS.indices step 3) {
                val line = LinearLayout(act)
                line.orientation = LinearLayout.HORIZONTAL
                for (i in start until minOf(start + 3, Prefs.LANGS.size)) {
                    val c = pill(act, Prefs.LANGS[i], Prefs.lang == i) {
                        if (Prefs.lang != i) {
                            Prefs.lang = i
                            svc?.applyLanguage()
                            svc?.applyParams()
                            renderLang()
                        }
                    }
                    c.maxLines = 1
                    c.ellipsize = null
                    val lp = LinearLayout.LayoutParams(0, -2, 1f)
                    lp.rightMargin = act.dp(8)
                    lp.bottomMargin = act.dp(8)
                    line.addView(c, lp)
                }
                chips.addView(line, LinearLayout.LayoutParams(-1, -2))
            }
        }
        renderLang()
        box.addView(chips)

        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, act.dp(16), 0, 0)
        val v1 = label(act, "语音库(离线音源)", 14f, Pal.accent)
        v1.setOnClickListener {
            dlg.dismiss()
            act.startActivity(Intent(act, VoiceActivity::class.java))
        }
        val v2 = label(act, "系统语音设置", 14f, Pal.accent)
        v2.setPadding(act.dp(20), 0, 0, 0)
        v2.setOnClickListener {
            try {
                act.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (e: Exception) {
                act.startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
        row.addView(v1)
        row.addView(v2)
        box.addView(row)
        present(dlg, box, true)
    }
}
