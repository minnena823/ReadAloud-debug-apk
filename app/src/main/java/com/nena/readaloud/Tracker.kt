package com.nena.readaloud

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
        /** 漫画单独记,不进阅读时长 */
        val comics = HashMap<String, Agg>()
        val lists = HashMap<String, Agg>()
    }

    class Day {
        var chars = 0L
        var ms = 0L
        val books = HashMap<String, Long>()
        val comics = HashMap<String, Long>()
        val lists = HashMap<String, Long>()
    }

    val years = LinkedHashMap<String, Year>()
    val daily = HashMap<String, Day>()
    var activePlaylist: String? = null
    var readerBook: String? = null
    private var comicBook: String? = null
    private var lastComic: String? = null
    private var lastComicActive = 0L

    @set:JvmName("setEnabledFlag")
    var enabled = true
    private lateinit var file: File
    private lateinit var appCtx: Context
    private val h = Handler(Looper.getMainLooper())
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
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
    fun dayKey(t: Long = System.currentTimeMillis()): String = dayFmt.format(Date(t))

    fun setEnabled(on: Boolean) {
        enabled = on
        appCtx.getSharedPreferences("vleaf", Context.MODE_PRIVATE).edit().putBoolean("stats_on", on).apply()
        lastTick = 0L
    }

    fun start(ctx: Context) {
        if (started) return
        started = true
        appCtx = ctx.applicationContext
        enabled = appCtx.getSharedPreferences("vleaf", Context.MODE_PRIVATE).getBoolean("stats_on", true)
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
        if (enabled && session(id)) {
            year().books.getOrPut(id) { Agg() }.plays++
            dirty = true
        }
    }

    fun readStop() {
        readerBook = null
        save()
    }

    fun comicStart(id: String) {
        comicBook = id
        if (!enabled || !started) return
        val now = SystemClock.elapsedRealtime()
        if (id != lastComic || now - lastComicActive > 600000) {
            year().comics.getOrPut(id) { Agg() }.plays++
            dirty = true
        }
        lastComic = id
        lastComicActive = now
    }

    fun comicStop() {
        comicBook = null
        lastComicActive = SystemClock.elapsedRealtime()
        save()
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastTick == 0L) 0L else minOf(now - lastTick, 5000L)
        lastTick = now
        val chars = Store.stats.readChars
        val delta = if (lastChars >= 0 && chars > lastChars) chars - lastChars else 0L
        lastChars = chars
        if (!enabled) return
        val y = year()
        val d = daily.getOrPut(dayKey()) { Day() }
        if (delta > 0) {
            y.chars += delta
            d.chars += delta
            dirty = true
        }
        val cb = comicBook
        if (cb != null) {
            y.comics.getOrPut(cb) { Agg() }.ms += dt
            d.comics[cb] = (d.comics[cb] ?: 0L) + dt
            lastComicActive = now
            dirty = true
        }
        val s = SpeakService.instance
        if (s != null && s.playing) {
            val b = s.book
            y.listenMs += dt
            d.ms += dt
            if (b != null) {
                val a = y.books.getOrPut(b.id) { Agg() }
                a.ms += dt
                d.books[b.id] = (d.books[b.id] ?: 0L) + dt
                if (session(b.id)) a.plays++
                lastActive = now
            }
            val pid = if (s.plActive) activePlaylist else null
            if (pid != null) {
                val la = y.lists.getOrPut(pid) { Agg() }
                la.ms += dt
                d.lists[pid] = (d.lists[pid] ?: 0L) + dt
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
                d.ms += dt
                y.books.getOrPut(rb) { Agg() }.ms += dt
                d.books[rb] = (d.books[rb] ?: 0L) + dt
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
            val yj = JSONObject()
            for ((k, y) in years) {
                val j = JSONObject().put("chars", y.chars).put("listenMs", y.listenMs).put("readMs", y.readMs)
                val bj = JSONObject()
                for ((id, a) in y.books) bj.put(id, JSONObject().put("p", a.plays).put("m", a.ms))
                val lj = JSONObject()
                for ((id, a) in y.lists) lj.put(id, JSONObject().put("p", a.plays).put("m", a.ms))
                val cj = JSONObject()
                for ((id, a) in y.comics) cj.put(id, JSONObject().put("p", a.plays).put("m", a.ms))
                j.put("books", bj).put("lists", lj).put("comics", cj)
                yj.put(k, j)
            }
            o.put("years", yj)
            val dj = JSONObject()
            val keep = daily.keys.sortedDescending().take(400).toSet()
            for ((k, d) in daily) {
                if (k !in keep) continue
                val j = JSONObject().put("chars", d.chars).put("ms", d.ms)
                val bj = JSONObject()
                for ((id, v) in d.books) bj.put(id, v)
                val lj = JSONObject()
                for ((id, v) in d.lists) lj.put(id, v)
                val cj = JSONObject()
                for ((id, v) in d.comics) cj.put(id, v)
                j.put("books", bj).put("lists", lj).put("comics", cj)
                dj.put(k, j)
            }
            o.put("daily", dj)
            file.writeText(o.toString())
        } catch (e: Exception) {
        }
    }

    private fun load() {
        try {
            if (!file.exists()) return
            val root = JSONObject(file.readText())
            val o = root.optJSONObject("years") ?: root
            val ks = o.keys()
            while (ks.hasNext()) {
                val k = ks.next()
                if (k == "daily" || k == "years") continue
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
                fill(j.optJSONObject("comics"), y.comics)
                years[k] = y
            }
            val dj = root.optJSONObject("daily")
            if (dj != null) {
                val dk = dj.keys()
                while (dk.hasNext()) {
                    val k = dk.next()
                    val j = dj.getJSONObject(k)
                    val d = Day()
                    d.chars = j.optLong("chars")
                    d.ms = j.optLong("ms")
                    fun fillL(src: JSONObject?, dst: HashMap<String, Long>) {
                        if (src == null) return
                        val it = src.keys()
                        while (it.hasNext()) {
                            val id = it.next()
                            dst[id] = src.optLong(id)
                        }
                    }
                    fillL(j.optJSONObject("books"), d.books)
                    fillL(j.optJSONObject("lists"), d.lists)
                    fillL(j.optJSONObject("comics"), d.comics)
                    daily[k] = d
                }
            }
        } catch (e: Exception) {
        }
    }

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
            for ((id, a) in y.comics) {
                val t = all.comics.getOrPut(id) { Agg() }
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

    fun range(week: Boolean): Day {
        val out = Day()
        val cal = Calendar.getInstance()
        val n = if (week) 7 else cal.get(Calendar.DAY_OF_MONTH)
        for (i in 0 until n) {
            val d = daily[dayFmt.format(cal.time)]
            if (d != null) {
                out.chars += d.chars
                out.ms += d.ms
                for ((k, v) in d.books) out.books[k] = (out.books[k] ?: 0L) + v
                for ((k, v) in d.lists) out.lists[k] = (out.lists[k] ?: 0L) + v
                for ((k, v) in d.comics) out.comics[k] = (out.comics[k] ?: 0L) + v
            }
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return out
    }
}
