package com.nena.readaloud

import android.content.Context
import android.os.Build
import android.text.Layout
import android.text.Spannable
import android.text.TextPaint
import android.text.style.AlignmentSpan
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.widget.TextView

object ReaderGrid {
    private class JSpan(val ls: Float) : MetricAffectingSpan() {
        override fun updateMeasureState(p: TextPaint) {
            p.letterSpacing = ls
        }

        override fun updateDrawState(p: TextPaint) {
            p.letterSpacing = ls
        }
    }

    private var gridOn = true
    private var lastTxt: TextView? = null
    private var appliedKey = ""
    private var verified = true
    private var expected = IntArray(0)
    private val mine = ArrayList<Any>()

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
        if (txt.letterSpacing != 0f) txt.letterSpacing = 0f
        if (gridOn && Build.VERSION.SDK_INT >= 26) txt.justificationMode = Layout.JUSTIFICATION_MODE_NONE
        if (lastTxt !== txt) {
            lastTxt = txt
            txt.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> step(txt) }
        }
    }

    fun justify(txt: TextView) {
        mine.clear()
        appliedKey = ""
        verified = true
        expected = IntArray(0)
        txt.requestLayout()
    }

    private fun clearAll(sp: Spannable) {
        for (o in mine) sp.removeSpan(o)
        mine.clear()
    }

    private fun step(txt: TextView) {
        val sp = txt.text as? Spannable ?: return
        if (!gridOn) {
            if (mine.isNotEmpty()) clearAll(sp)
            return
        }
        val l = txt.layout ?: return
        val w = txt.width - txt.totalPaddingLeft - txt.totalPaddingRight
        if (w <= 0) return
        val key = System.identityHashCode(sp).toString() + "|" + w + "|" + txt.textSize + "|" + System.identityHashCode(txt.typeface)
        if (key != appliedKey) {
            if (mine.isNotEmpty()) {
                clearAll(sp)
                return
            }
            appliedKey = key
            try {
                applyFrom(sp, l, w.toFloat(), txt.textSize)
                verified = false
            } catch (e: Throwable) {
                clearAll(sp)
                verified = true
            }
            return
        }
        if (!verified) {
            verified = true
            val l2 = txt.layout ?: return
            var bad = l2.lineCount != expected.size
            if (!bad) {
                for (i in expected.indices) {
                    if (l2.getLineStart(i) != expected[i]) {
                        bad = true
                        break
                    }
                }
            }
            if (bad) clearAll(sp)
        }
    }

    private fun applyFrom(sp: Spannable, l: Layout, w: Float, size: Float) {
        val full = sp.toString()
        val n = l.lineCount
        expected = IntArray(n) { l.getLineStart(it) }
        val skip = ArrayList<IntArray>()
        for (o in sp.getSpans(0, full.length, RelativeSizeSpan::class.java)) skip.add(intArrayOf(sp.getSpanStart(o), sp.getSpanEnd(o)))
        for (o in sp.getSpans(0, full.length, AlignmentSpan::class.java)) skip.add(intArrayOf(sp.getSpanStart(o), sp.getSpanEnd(o)))
        val target = w - 1.5f
        for (i in 0 until n) {
            val s = l.getLineStart(i)
            val e = l.getLineEnd(i)
            if (e <= s || e >= full.length) continue
            if (full[e - 1] == '\n') continue
            var special = false
            for (r in skip) {
                if (r[0] < e && r[1] > s) {
                    special = true
                    break
                }
            }
            if (special) continue
            val cp = Character.codePointCount(full, s, e)
            if (cp < 3) continue
            val lastStart = e - Character.charCount(Character.codePointBefore(full, e))
            val slack = target - l.getLineWidth(i)
            if (slack <= 0.5f) continue
            val ls = slack / (cp - 1) / size
            if (ls > 0.35f) continue
            val js = JSpan(ls)
            sp.setSpan(js, s, lastStart, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            mine.add(js)
        }
    }
}
