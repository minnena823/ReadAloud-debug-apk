package com.nena.readaloud

import android.content.Context

object PauseLess {
    fun on(): Boolean {
        val c = Voices.appCtx ?: return false
        return c.getSharedPreferences("voices", Context.MODE_PRIVATE).getBoolean("pause_less", false)
    }

    fun set(ctx: Context, v: Boolean) {
        ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).edit().putBoolean("pause_less", v).apply()
    }

    fun trim(x: FloatArray, sr: Int): FloatArray {
        var b = x.size
        while (b > 0 && Math.abs(x[b - 1]) < 0.004f) b--
        val end = minOf(x.size, b + sr * 140 / 1000)
        return if (end >= x.size) x else x.copyOfRange(0, end)
    }
}
