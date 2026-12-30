package com.nena.readaloud

import android.content.Context
import org.json.JSONObject

object SpeakCfg {
    @Volatile
    var bookId: String? = null
    private val ks = listOf("zh", "ja", "en")

    private fun sp(c: Context) = c.getSharedPreferences("speak_cfg", Context.MODE_PRIVATE)

    private fun snap(): JSONObject {
        val o = JSONObject()
        o.put("rate", Prefs.rate.toDouble())
        o.put("pitch", Prefs.pitch.toDouble())
        o.put("lang", Prefs.lang)
        for (k in ks) {
            o.put("v_$k", Prefs.voice(k))
            o.put("s_$k", Prefs.sid(k))
        }
        o.put("pause", Voices.pauseScale().toDouble())
        o.put("less", PauseLess.on())
        o.put("tail", Voices.tailStretch().toDouble())
        o.put("plus", Voices.plusScale().toDouble())
        return o
    }

    private fun put(ctx: Context, o: JSONObject) {
        Prefs.rate = o.optDouble("rate", Prefs.rate.toDouble()).toFloat()
        Prefs.pitch = o.optDouble("pitch", Prefs.pitch.toDouble()).toFloat()
        Prefs.lang = o.optInt("lang", Prefs.lang)
        for (k in ks) {
            Prefs.setVoice(k, o.optString("v_$k", ""))
            Prefs.setSid(k, o.optInt("s_$k", 0))
        }
        Voices.setPauseScale(ctx, o.optDouble("pause", 0.0).toFloat())
        PauseLess.set(ctx, o.optBoolean("less", false))
        Voices.setTailStretch(ctx, o.optDouble("tail", Voices.tailStretch().toDouble()).toFloat())
        Voices.setPlusScale(ctx, o.optDouble("plus", Voices.plusScale().toDouble()).toFloat())
    }

    private fun load(ctx: Context, key: String): JSONObject? = try {
        sp(ctx).getString(key, null)?.let { JSONObject(it) }
    } catch (e: Exception) {
        null
    }

    private fun save(ctx: Context, key: String, o: JSONObject) {
        sp(ctx).edit().putString(key, o.toString()).apply()
    }

    fun enter(ctx: Context, id: String) {
        val app = ctx.applicationContext
        Voices.appCtx = app
        val cur = bookId
        if (cur == null) save(app, "defaults", snap()) else if (cur != id) save(app, "book_$cur", snap())
        bookId = id
        val o = load(app, "book_$id") ?: load(app, "defaults")
        if (o != null) put(app, o)
    }

    fun commit(ctx: Context) {
        val id = bookId ?: return
        save(ctx.applicationContext, "book_$id", snap())
    }

    fun leave(ctx: Context, id: String) {
        if (bookId != id) return
        val app = ctx.applicationContext
        commit(app)
        bookId = null
        load(app, "defaults")?.let { put(app, it) }
    }
}
