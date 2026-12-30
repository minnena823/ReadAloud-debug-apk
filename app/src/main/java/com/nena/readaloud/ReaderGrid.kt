package com.nena.readaloud

import android.content.Context
import android.util.TypedValue
import android.widget.TextView

object ReaderGrid {
    private var gridOn = true
    private var lastTxt: TextView? = null

    fun apply(txt: TextView, pr: List<String>) {
        val ctx = txt.context
        val sp = ctx.getSharedPreferences("settings_hub", Context.MODE_PRIVATE)
        if (!sp.getBoolean("typo_v3", false)) {
            sp.edit().putBoolean("typo_v3", true).apply()
            Prefs.font = 18
            Prefs.lineSp = 1.8f
            txt.setTextSize(TypedValue.COMPLEX_UNIT_SP, Prefs.font.toFloat())
            txt.setLineSpacing(0f, Prefs.lineSp)
        }
        var cjk = 0
        var all = 0
        for (p in pr) {
            for (c in p) {
                if (c.isWhitespace()) continue
                all++
                if (c in '\u3040'..'\u30FF' || c in '\u3400'..'\u9FFF') cjk++
            }
            if (all > 2000) break
        }
        gridOn = all > 0 && cjk * 2 > all
        if (lastTxt !== txt) {
            lastTxt = txt
            txt.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit(txt) }
        }
        fit(txt)
    }

    fun fit(txt: TextView) {
        val w = txt.width - txt.paddingLeft - txt.paddingRight
        if (w <= 0) {
            txt.post { if (txt.width > 0) fit(txt) }
            return
        }
        var ls = 0f
        if (gridOn) {
            val p = txt.paint
            val old = p.letterSpacing
            p.letterSpacing = 0f
            val adv = p.measureText("国")
            p.letterSpacing = old
            if (adv > 4f) {
                val usable = w - 2f
                val n = Math.floor((usable / adv).toDouble()).toInt().coerceAtLeast(1)
                ls = ((usable / n - adv) / txt.textSize).coerceIn(0f, 0.35f)
            }
        }
        if (Math.abs(txt.letterSpacing - ls) > 0.0005f) txt.letterSpacing = ls
    }
}
