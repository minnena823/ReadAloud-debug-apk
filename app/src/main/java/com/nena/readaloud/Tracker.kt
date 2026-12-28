package com.nena.readaloud

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.util.Calendar

object Tracker {
    class Agg {
        var plays = 0
        var ms = 0L
    }

    class Year {
        var chars = 0L
        var listenMs = 0L
        var readMs = 0L
        val books = HashMap<String, Agg>()
        val lists = HashMap<String, Agg>()
    }

    val years = LinkedHashMap<String, Year>()
    var activePlaylist: String? = null
    var readerBook: String? = null
    private lateinit var file: File
    private val h = Handler(Looper.getMainLooper())
    private var started = false
    private var lastTick = 0L
    private var lastChars = -1L
    private var lastBook: String? = null
    private var lastList: String? = null
    private var lastActive = 0L
    private var dirty = false
    private var lastSave = 0L

    fun yearKey(): String = Calendar.getInstance().get(Calendar.YEAR).toString()

    fun year(k: String = yearKey()): Year = years.getOrPut(k) { Year() }

    fun start(ctx: Context) {
        if (started) return
        started = true
        file = File(ctx.filesDir, "tracker.json")
        load()
        h.postDelayed(object : Runnable {
            override fun run() {
                try {
                    tick()
                } catch (e: Exception) {
                }
                h.postDelayed(this, 2000)
            }
        }, 2000)
    }

    private fun session(id: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        val fresh = id != lastBook || now - lastActive > 600000
        lastBook = id
        lastActive = now
        return fresh
    }

    fun readStart(id: String) {
        readerBook = id
        if (session(id)) {
            year().books.getOrPut(id) { Agg() }.plays++
            dirty = true
        }
    }

    fun readStop() {
        readerBook = null
        save()
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastTick == 0L) 0L else minOf(now - lastTick, 5000L)
        lastTick = now
        val y = year()
        val s = SpeakService.instance
        val chars = Store.stats.readChars
        if (lastChars >= 0 && chars > lastChars) {
            y.chars += chars - lastChars
            dirty = true
        }
        lastChars = chars
        if (s != null && s.playing) {
            val b = s.book
            y.listenMs += dt
            if (b != null) {
                val a = y.books.getOrPut(b.id) { Agg() }
                a.ms += dt
                if (session(b.id)) a.plays++
                lastActive = now
            }
            val pid = if (s.plActive) activePlaylist else null
            if (pid != null) {
                val la = y.lists.getOrPut(pid) { Agg() }
                la.ms += dt
                if (pid != lastList) la.plays++
                lastList = pid
            } else {
                lastList = null
            }
            dirty = true
        } else {
            lastList = null
            val rb = readerBook
            if (rb != null) {
                y.readMs += dt
                y.books.getOrPut(rb) { Agg() }.ms += dt
                lastActive = now
                dirty = true
            }
        }
        if (dirty && now - lastSave > 20000) save()
    }

    fun save() {
        if (!dirty || !started) return
        dirty = false
        lastSave = SystemClock.elapsedRealtime()
        try {
            val o = JSONObject()
            for ((k, y) in years) {
                val j = JSONObject().put("chars", y.chars).put("listenMs", y.listenMs).put("readMs", y.readMs)
                val bj = JSONObject()
                for ((id, a) in y.books) bj.put(id, JSONObject().put("p", a.plays).put("m", a.ms))
                val lj = JSONObject()
                for ((id, a) in y.lists) lj.put(id, JSONObject().put("p", a.plays).put("m", a.ms))
                j.put("books", bj).put("lists", lj)
                o.put(k, j)
            }
            file.writeText(o.toString())
        } catch (e: Exception) {
        }
    }

    private fun load() {
        try {
            if (!file.exists()) return
            val o = JSONObject(file.readText())
            val ks = o.keys()
            while (ks.hasNext()) {
                val k = ks.next()
                val j = o.getJSONObject(k)
                val y = Year()
                y.chars = j.optLong("chars")
                y.listenMs = j.optLong("listenMs")
                y.readMs = j.optLong("readMs")
                fun fill(src: JSONObject?, dst: HashMap<String, Agg>) {
                    if (src == null) return
                    val it = src.keys()
                    while (it.hasNext()) {
                        val id = it.next()
                        val a = Agg()
                        a.plays = src.getJSONObject(id).optInt("p")
                        a.ms = src.getJSONObject(id).optLong("m")
                        dst[id] = a
                    }
                }
                fill(j.optJSONObject("books"), y.books)
                fill(j.optJSONObject("lists"), y.lists)
                years[k] = y
            }
        } catch (e: Exception) {
        }
    }

    // ---------- queries ----------
    fun merged(key: String): Year {
        if (key != "ALL") return years[key] ?: Year()
        val all = Year()
        for (y in years.values) {
            all.chars += y.chars
            all.listenMs += y.listenMs
            all.readMs += y.readMs
            for ((id, a) in y.books) {
                val t = all.books.getOrPut(id) { Agg() }
                t.plays += a.plays
                t.ms += a.ms
            }
            for ((id, a) in y.lists) {
                val t = all.lists.getOrPut(id) { Agg() }
                t.plays += a.plays
                t.ms += a.ms
            }
        }
        return all
    }

    fun yearKeys(): List<String> {
        val ks = HashSet(years.keys)
        ks.add(yearKey())
        return ks.sortedDescending()
    }
}
