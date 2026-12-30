package com.nena.readaloud

import android.content.Context
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.QuoteSpan

object QuoteUtil {
    private const val GRAY = 0xFF8E8E93.toInt()

    private fun span(ctx: Context): QuoteSpan =
        if (Build.VERSION.SDK_INT >= 28) QuoteSpan(GRAY, ctx.dp(2), ctx.dp(8)) else QuoteSpan(GRAY)

    fun quoteOnly(ctx: Context, quote: String): CharSequence {
        val sb = SpannableStringBuilder(quote)
        sb.setSpan(span(ctx), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(ForegroundColorSpan(GRAY), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    fun withQuote(ctx: Context, main: String, quote: String): CharSequence {
        val sb = SpannableStringBuilder(main)
        sb.append("\n")
        val g = sb.length
        sb.append("\u200B\n")
        sb.setSpan(android.text.style.RelativeSizeSpan(0.55f), g, g + 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val s = sb.length
        sb.append(quote)
        sb.setSpan(span(ctx), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(ForegroundColorSpan(GRAY), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    fun quoteThen(ctx: Context, quote: String, after: String): CharSequence {
        val sb = SpannableStringBuilder(quote)
        sb.setSpan(span(ctx), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(ForegroundColorSpan(GRAY), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append("\n")
        sb.append(after)
        return sb
    }
}
