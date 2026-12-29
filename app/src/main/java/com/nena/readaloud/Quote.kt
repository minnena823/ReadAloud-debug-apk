package com.nena.readaloud

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan

object Quote {
    private class Bar(val color: Int, val stripe: Int, val gap: Int) : LeadingMarginSpan {
        override fun getLeadingMargin(first: Boolean): Int = stripe + gap

        override fun drawLeadingMargin(
            c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
            text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout
        ) {
            val st = p.style
            val col = p.color
            p.style = Paint.Style.FILL
            p.color = color
            c.drawRect(x.toFloat(), top.toFloat(), (x + dir * stripe).toFloat(), bottom.toFloat(), p)
            p.style = st
            p.color = col
        }
    }

    fun thought(ctx: Context, memo: String, note: String): CharSequence {
        val text = memo + "\n\n" + note
        val sp = SpannableString(text)
        val at = memo.length + 2
        if (note.isNotEmpty()) {
            sp.setSpan(Bar(0xFFB39DDB.toInt(), ctx.dp(3), ctx.dp(10)), at, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(ForegroundColorSpan(0xFF888888.toInt()), at, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(RelativeSizeSpan(0.92f), at, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sp
    }
}
