package com.nena.readaloud

import android.content.Intent
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog

object SettingsUi {
    fun show(act: AppCompatActivity, onChange: () -> Unit, pickFont: (() -> Unit)?) {
        val svc = SpeakService.instance
        val dlg = BottomSheetDialog(act)
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        val night = Prefs.night
        box.setBackgroundColor(if (night) 0xFF1E1E1E.toInt() else 0xFFFFFFFF.toInt())
        box.setPadding(act.dp(20), act.dp(14), act.dp(20), act.dp(24))
        val fg = if (night) 0xFFDDDDDD.toInt() else 0xFF222222.toInt()

        fun lab(t: String): TextView {
            val v = TextView(act)
            v.text = t
            v.setTextColor(fg)
            v.setPadding(0, act.dp(14), 0, act.dp(2))
            box.addView(v)
            return v
        }

        fun bar(max: Int, prog: Int, change: (Int) -> Unit, done: () -> Unit) {
            val sb = SeekBar(act)
            sb.max = max
            sb.progress = prog
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(x: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) change(p)
                }

                override fun onStartTrackingTouch(x: SeekBar?) {}
                override fun onStopTrackingTouch(x: SeekBar?) {
                    done()
                }
            })
            box.addView(sb)
        }

        val t0 = TextView(act)
        t0.text = "阅读设置"
        t0.textSize = 18f
        t0.setTextColor(fg)
        box.addView(t0)

        val fl = lab("字体大小:${Prefs.font}sp")
        bar(36, Prefs.font - 12, { p ->
            Prefs.font = p + 12
            fl.text = "字体大小:${p + 12}sp"
            onChange()
        }, {})

        val ll = lab("行距:" + String.format("%.1f", Prefs.lineSp))
        bar(15, Math.round((Prefs.lineSp - 1.0f) / 0.1f), { p ->
            Prefs.lineSp = 1.0f + p * 0.1f
            ll.text = "行距:" + String.format("%.1f", Prefs.lineSp)
            onChange()
        }, {})

        val cb = CheckBox(act)
        cb.text = "段首缩进两格"
        cb.setTextColor(fg)
        cb.isChecked = Prefs.indent
        cb.setOnCheckedChangeListener { _, on ->
            Prefs.indent = on
            onChange()
        }
        box.addView(cb)

        lab("字体")
        val fontNames = ArrayList(Fonts.names)
        if (Prefs.fontFile.isNotEmpty()) fontNames.add("自定义:" + Prefs.fontFile)
        val sp = Spinner(act)
        sp.adapter = ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, fontNames)
        sp.setSelection(Prefs.fontIdx.coerceIn(0, fontNames.size - 1))
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos != Prefs.fontIdx) {
                    Prefs.fontIdx = pos
                    onChange()
                }
            }

            override fun onNothingSelected(a: AdapterView<*>?) {}
        }
        box.addView(sp)
        if (pickFont != null) {
            val fb = Button(act)
            fb.text = "导入字体文件(.ttf / .otf)…"
            fb.setOnClickListener {
                dlg.dismiss()
                pickFont()
            }
            box.addView(fb)
        }

        lab("页面背景")
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        val cur = if (Prefs.night) 5 else Prefs.theme.coerceIn(0, 4)
        for ((i, th) in Themes.list.withIndex()) {
            val v = TextView(act)
            v.text = if (i == 5) "☾" else ""
            v.gravity = android.view.Gravity.CENTER
            v.setTextColor(0xFFCCCCCC.toInt())
            val g = android.graphics.drawable.GradientDrawable()
            g.shape = android.graphics.drawable.GradientDrawable.OVAL
            g.setColor(th.bg)
            g.setStroke(act.dp(if (i == cur) 3 else 1), if (i == cur) 0xFF1E88E5.toInt() else 0xFFBBBBBB.toInt())
            v.background = g
            val lp = LinearLayout.LayoutParams(act.dp(40), act.dp(40))
            lp.rightMargin = act.dp(12)
            lp.topMargin = act.dp(6)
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
            row.addView(v)
        }
        box.addView(row)

        val t1 = lab("朗读设置")
        t1.textSize = 18f
        val rl = lab("语速:" + String.format("%.1f", Prefs.rate) + "x")
        bar(25, Math.round((Prefs.rate - 0.5f) * 10), { p ->
            Prefs.rate = 0.5f + p / 10f
            rl.text = "语速:" + String.format("%.1f", Prefs.rate) + "x"
        }, { svc?.applyParams() })
        val pl = lab("语调(仅系统语音):" + String.format("%.2f", Prefs.pitch))
        bar(30, Math.round((Prefs.pitch - 0.5f) / 0.05f), { p ->
            Prefs.pitch = 0.5f + p * 0.05f
            pl.text = "语调(仅系统语音):" + String.format("%.2f", Prefs.pitch)
        }, { svc?.applyParams() })

        lab("朗读语言")
        val sp2 = Spinner(act)
        sp2.adapter = ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, Prefs.LANGS)
        sp2.setSelection(Prefs.lang)
        sp2.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos != Prefs.lang) {
                    Prefs.lang = pos
                    svc?.applyLanguage()
                    svc?.applyParams()
                }
            }

            override fun onNothingSelected(a: AdapterView<*>?) {}
        }
        box.addView(sp2)

        val vb = Button(act)
        vb.text = "语音库(离线音源下载与选择)"
        vb.setOnClickListener { act.startActivity(Intent(act, VoiceActivity::class.java)) }
        box.addView(vb)
        val btn = Button(act)
        btn.text = "系统「文字转语音」设置"
        btn.setOnClickListener {
            try {
                act.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (e: Exception) {
                act.startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
        box.addView(btn)

        val sv = ScrollView(act)
        sv.addView(box)
        dlg.setContentView(sv)
        dlg.show()
        dlg.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
    }
}
