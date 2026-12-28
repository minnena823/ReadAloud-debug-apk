package com.nena.readaloud

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

data class Folder(val id: String, var name: String)

data class Book(
    val id: String, var title: String, val file: String, val type: String,
    var folderId: String?, var favorite: Boolean, var chapter: Int, var para: Int, val added: Long,
    var author: String = "", var cp: String = "", var words: Long = -1, var chCount: Int = 0,
    var modified: Long = added, var tags: MutableList<String> = ArrayList(),
    var extra: LinkedHashMap<String, String> = LinkedHashMap(),
    var sent: Int = 0
)

data class Bookmark(
    val id: String, val bookId: String, val chapter: Int, val para: Int,
    val note: String, val time: Long, var color: Int = 0, var memo: String = ""
)

object BM {
    val colors = intArrayOf(
        0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(),
        0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt()
    )
    val names = arrayOf("● 红色", "● 橙色", "● 黄色", "● 绿色", "● 蓝色", "● 紫色")
}

class Playlist(val id: String, var name: String, val items: MutableList<String> = ArrayList())

class Stats {
    val dailyMs = LinkedHashMap<String, Long>()
    var readChars = 0L
    var listenMs = 0L
    val days = LinkedHashSet<String>()
}

object Store {
    lateinit var booksDir: File
    private lateinit var file: File
    val folders = ArrayList<Folder>()
    val books = ArrayList<Book>()
    val bookmarks = ArrayList<Bookmark>()
    val stats = Stats()
    val playlists = ArrayList<Playlist>()

    fun todayKey(): String = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())

    fun touchDay() {
        stats.days.add(java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date()))
    }

    @Synchronized
    fun init(ctx: Context) {
        booksDir = File(ctx.filesDir, "books")
        booksDir.mkdirs()
        file = File(ctx.filesDir, "library.json")
        folders.clear(); books.clear(); bookmarks.clear(); playlists.clear()
        if (!file.exists()) return
        try {
            val o = JSONObject(file.readText())
            val fa = o.optJSONArray("folders") ?: JSONArray()
            for (i in 0 until fa.length()) {
                val j = fa.getJSONObject(i)
                folders.add(Folder(j.getString("id"), j.getString("name")))
            }
            val ba = o.optJSONArray("books") ?: JSONArray()
            for (i in 0 until ba.length()) {
                val j = ba.getJSONObject(i)
                val tags = ArrayList<String>()
                j.optJSONArray("tags")?.let { ta -> for (k in 0 until ta.length()) tags.add(ta.getString(k)) }
                val extra = LinkedHashMap<String, String>()
                j.optJSONObject("extra")?.let { eo ->
                    val it2 = eo.keys()
                    while (it2.hasNext()) {
                        val k = it2.next()
                        extra[k] = eo.optString(k)
                    }
                }
                books.add(
                    Book(
                        j.getString("id"), j.getString("title"), j.getString("file"), j.getString("type"),
                        if (j.isNull("folderId")) null else j.getString("folderId"),
                        j.optBoolean("favorite"), j.optInt("chapter"), j.optInt("para"), j.optLong("added"),
                        author = j.optString("author"), cp = j.optString("cp"),
                        words = j.optLong("words", -1), chCount = j.optInt("chCount"),
                        modified = j.optLong("modified", j.optLong("added")), tags = tags, extra = extra,
                        sent = j.optInt("sent")
                    )
                )
            }
            val ma = o.optJSONArray("bookmarks") ?: JSONArray()
            for (i in 0 until ma.length()) {
                val j = ma.getJSONObject(i)
                bookmarks.add(
                    Bookmark(
                        j.getString("id"), j.getString("bookId"), j.optInt("chapter"), j.optInt("para"),
                        j.optString("note"), j.optLong("time"), j.optInt("color"), j.optString("memo")
                    )
                )
            }
            val pa = o.optJSONArray("playlists") ?: JSONArray()
            for (i in 0 until pa.length()) {
                val j = pa.getJSONObject(i)
                val items = ArrayList<String>()
                j.optJSONArray("items")?.let { ia -> for (k in 0 until ia.length()) items.add(ia.getString(k)) }
                playlists.add(Playlist(j.getString("id"), j.getString("name"), items))
            }
            val so = o.optJSONObject("stats")
            if (so != null) {
                stats.readChars = so.optLong("readChars")
                stats.listenMs = so.optLong("listenMs")
                so.optJSONObject("daily")?.let { dj ->
                    val ki = dj.keys()
                    while (ki.hasNext()) {
                        val k = ki.next()
                        stats.dailyMs[k] = dj.optLong(k)
                    }
                }
                val da = so.optJSONArray("days") ?: JSONArray()
                for (i in 0 until da.length()) stats.days.add(da.getString(i))
            }
        } catch (e: Exception) {
        }
    }

    @Synchronized
    fun save() {
        try {
            val o = JSONObject()
            val fa = JSONArray()
            for (f in folders) fa.put(JSONObject().put("id", f.id).put("name", f.name))
            val ba = JSONArray()
            for (b in books) {
                ba.put(
                    JSONObject().put("id", b.id).put("title", b.title).put("file", b.file).put("type", b.type)
                        .put("folderId", b.folderId ?: JSONObject.NULL).put("favorite", b.favorite)
                        .put("chapter", b.chapter).put("para", b.para).put("sent", b.sent).put("added", b.added)
                        .put("author", b.author).put("cp", b.cp).put("words", b.words).put("chCount", b.chCount)
                        .put("modified", b.modified).put("tags", JSONArray(b.tags))
                        .put("extra", JSONObject().also { eo -> for ((k, v) in b.extra) eo.put(k, v) })
                )
            }
            val ma = JSONArray()
            for (m in bookmarks) {
                ma.put(
                    JSONObject().put("id", m.id).put("bookId", m.bookId).put("chapter", m.chapter)
                        .put("para", m.para).put("note", m.note).put("time", m.time).put("color", m.color).put("memo", m.memo)
                )
            }
            o.put("folders", fa).put("books", ba).put("bookmarks", ma)
            o.put(
                "stats", JSONObject().put("readChars", stats.readChars).put("listenMs", stats.listenMs)
                    .put("days", JSONArray(stats.days.toList()))
                    .put("daily", JSONObject().also { dj -> for ((k, v) in stats.dailyMs) dj.put(k, v) })
            )
            val pa = JSONArray()
            for (p in playlists) {
                pa.put(JSONObject().put("id", p.id).put("name", p.name).put("items", JSONArray(p.items)))
            }
            o.put("playlists", pa)
            val tmp = File(file.parentFile, "library.json.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) file.writeText(o.toString())
        } catch (e: Exception) {
        }
    }

    fun fileOf(b: Book): File = File(booksDir, b.file)

    fun addBook(b: Book): Book {
        val len = fileOf(b).length()
        val dup = books.firstOrNull { it.title == b.title && fileOf(it).length() == len }
        if (dup != null) {
            fileOf(b).delete()
            return dup
        }
        books.add(0, b)
        save()
        return b
    }
}

object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        sp = c.applicationContext.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    }

    var font: Int
        get() = sp.getInt("font", 20)
        set(v) { sp.edit().putInt("font", v).apply() }
    var rate: Float
        get() = sp.getFloat("rate", 1.0f)
        set(v) { sp.edit().putFloat("rate", v).apply() }
    var pitch: Float
        get() = sp.getFloat("pitch", 1.0f)
        set(v) { sp.edit().putFloat("pitch", v).apply() }
    var lang: Int
        get() = sp.getInt("lang", 0)
        set(v) { sp.edit().putInt("lang", v).apply() }
    var mirror: String
        get() = sp.getString("mirror", Voices.DEFAULT_MIRROR) ?: Voices.DEFAULT_MIRROR
        set(v) { sp.edit().putString("mirror", v).apply() }

    var hfBase: String
        get() = sp.getString("hfBase", "https://huggingface.co/") ?: "https://huggingface.co/"
        set(v) { sp.edit().putString("hfBase", v).apply() }

    fun voice(k: String): String = sp.getString("voice_$k", "") ?: ""
    fun setVoice(k: String, id: String) { sp.edit().putString("voice_$k", id).apply() }
    fun sid(k: String): Int = sp.getInt("sid_$k", 0)
    fun setSid(k: String, v: Int) { sp.edit().putInt("sid_$k", v).apply() }

    var overlay: Boolean
        get() = sp.getBoolean("overlay", false)
        set(v) { sp.edit().putBoolean("overlay", v).apply() }
    var night: Boolean
        get() = sp.getBoolean("night", false)
        set(v) { sp.edit().putBoolean("night", v).apply() }
    var bright: Float
        get() = sp.getFloat("bright", -1f)
        set(v) { sp.edit().putFloat("bright", v).apply() }
    var lineSp: Float
        get() = sp.getFloat("lineSp", 1.5f)
        set(v) { sp.edit().putFloat("lineSp", v).apply() }
    var indent: Boolean
        get() = sp.getBoolean("indent", true)
        set(v) { sp.edit().putBoolean("indent", v).apply() }
    var view: Int
        get() = sp.getInt("view", 0)
        set(v) { sp.edit().putInt("view", v).apply() }
    var sort: Int
        get() = sp.getInt("sort", 0)
        set(v) { sp.edit().putInt("sort", v).apply() }
    var sortDesc: Boolean
        get() = sp.getBoolean("sortDesc", false)
        set(v) { sp.edit().putBoolean("sortDesc", v).apply() }
    var theme: Int
        get() = sp.getInt("theme", 0)
        set(v) { sp.edit().putInt("theme", v).apply() }

    val LANGS = listOf("自动识别", "中文(简体)", "中文(繁体)", "日本語", "English", "한국어")

    fun locale(): Locale? = when (lang) {
        1 -> Locale.SIMPLIFIED_CHINESE
        2 -> Locale.TRADITIONAL_CHINESE
        3 -> Locale.JAPAN
        4 -> Locale.US
        5 -> Locale.KOREA
        else -> null
    }
}

class Theme(val bg: Int, val fg: Int, val hl: Int)

object Pal {
    val bg: Int get() = if (Prefs.night) 0xFF121212.toInt() else 0xFFFFFFFF.toInt()
    val text: Int get() = if (Prefs.night) 0xFFDDDDDD.toInt() else 0xFF222222.toInt()
    val sub: Int get() = if (Prefs.night) 0xFF8A8A8A.toInt() else 0xFF888888.toInt()
    val card: Int get() = if (Prefs.night) 0xFF2A2A2A.toInt() else 0xFFF2F2F2.toInt()
    val tile: Int get() = if (Prefs.night) 0xFF3A3A3A.toInt() else 0xFFE4E4E4.toInt()
    val hl: Int get() = if (Prefs.night) 0xFF4A3A1A.toInt() else 0xFFFFE0B2.toInt()

    fun round(color: Int, r: Float): android.graphics.drawable.GradientDrawable {
        val g = android.graphics.drawable.GradientDrawable()
        g.setColor(color)
        g.cornerRadius = r
        return g
    }
}

object Themes {
    val names = listOf("白天", "护眼", "夜间")
    private val list = listOf(
        Theme(0xFFFFFFFF.toInt(), 0xFF222222.toInt(), 0xFFFFF3B0.toInt()),
        Theme(0xFFF4ECD8.toInt(), 0xFF3B3224.toInt(), 0xFFE8D49A.toInt()),
        Theme(0xFF121212.toInt(), 0xFFCCCCCC.toInt(), 0xFF3A3A1E.toInt())
    )

    fun cur(): Theme = list[if (Prefs.night) 2 else Prefs.theme.coerceIn(0, 1)]
}

object Importer {
    fun displayName(ctx: Context, uri: Uri): String {
        var name: String? = null
        if (uri.scheme == "content") {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0)
            }
        }
        return name ?: (uri.lastPathSegment ?: "book").substringAfterLast('/')
    }

    fun fill(b: Book, c: BookContent) {
        var w = 0L
        for (i in 0 until c.count) for (p in c.paragraphs(i)) for (ch in p) if (!ch.isWhitespace()) w++
        b.chCount = c.count
        b.words = w
        if (b.author.isBlank()) b.author = c.author
    }

    fun measure(b: Book) {
        val f = Store.fileOf(b)
        val c: BookContent = if (b.type == "epub") EpubContent(f) else TxtContent(f, b.title)
        try {
            fill(b, c)
        } finally {
            c.close()
        }
    }

    fun copyIn(ctx: Context, uri: Uri, folderId: String?): Book? {
        val name = displayName(ctx, uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext != "epub" && ext != "txt") return null
        val id = UUID.randomUUID().toString()
        val fname = "$id.$ext"
        val dest = File(Store.booksDir, fname)
        val input = ctx.contentResolver.openInputStream(uri) ?: return null
        input.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
        val title = name.substringBeforeLast('.')
        val book = Book(id, title, fname, ext, folderId, false, 0, 0, System.currentTimeMillis())
        try {
            val c: BookContent = if (ext == "epub") EpubContent(dest) else TxtContent(dest, title)
            if (ext == "epub" && c.title.isNotBlank()) book.title = c.title
            try {
                fill(book, c)
            } finally {
                c.close()
            }
        } catch (e: Exception) {
            if (ext == "epub") {
                dest.delete()
                return null
            }
            book.words = 0
        }
        return book
    }
}
