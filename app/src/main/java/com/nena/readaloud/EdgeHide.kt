package com.nena.readaloud

import android.content.Context

object EdgeHide {
    private fun sp(c: Context) = c.getSharedPreferences("voices", Context.MODE_PRIVATE)

    fun hidden(v: String): Boolean {
        val c = Voices.appCtx ?: return false
        return sp(c).getStringSet("hidden_edge", emptySet())?.contains(v) == true
    }

    fun hide(ctx: Context, v: String) {
        val s = HashSet<String>(sp(ctx).getStringSet("hidden_edge", emptySet()) ?: emptySet())
        s.add(v)
        sp(ctx).edit().putStringSet("hidden_edge", s).apply()
    }
}
