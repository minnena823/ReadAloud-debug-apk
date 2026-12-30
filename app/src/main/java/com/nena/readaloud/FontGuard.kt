package com.nena.readaloud

import android.content.Context
import android.content.res.Configuration

object FontGuard {
    fun wrap(base: Context): Context {
        return try {
            val c = Configuration(base.resources.configuration)
            var changed = false
            if (c.fontScale > 1.1f) {
                c.fontScale = 1.1f
                changed = true
            }
            val dm = base.resources.displayMetrics
            val shortPx = minOf(dm.widthPixels, dm.heightPixels)
            val dpi = if (c.densityDpi > 0) c.densityDpi else dm.densityDpi
            if (shortPx > 0 && shortPx * 160f / dpi < 360f) {
                c.densityDpi = maxOf(120, (shortPx * 160f / 360f).toInt())
                changed = true
            }
            if (changed) base.createConfigurationContext(c) else base
        } catch (e: Throwable) {
            base
        }
    }
}
