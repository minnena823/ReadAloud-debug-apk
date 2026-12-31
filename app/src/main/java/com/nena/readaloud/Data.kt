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
    var sent: Int = 0,
    var cover: String = "",
    var lastRead: Long = 0,
    var folderAt: Long = 0
)

data class Bookmark(
    val id: String, val bookId: String, val chapter: Int, val para: Int,
    val note: String, val time: Long, var color: Int = 0, var memo: String = "",
    var start: Int = -1, var end: Int = -1
)

object BM {
    val colors = intArrayOf(
        0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(),
        0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt()
    )
    val names = arrayOf("● 红色", "● 橙色", "● 黄色", "● 绿色", "● 蓝色", "● 紫色")
}

fun Context.colorFilterRow(selected: Int, fg: Int, accent: Int, onPick: (Int) -> Unit): android.widget.LinearLayout {
    val row = android.widget.LinearLayout(this)
    row.orientation = android.widget.LinearLayout.HORIZONTAL
    row.gravity = android.view.Gravity.CENTER_VERTICAL
    fun chip(label: String, color: Int?, idx: Int) {
        val t = android.widget.TextView(this)
        t.text = label
        t.textSize = if (color != null) 18f else 13f
        t.gravity = android.view.Gravity.CENTER
        t.setTextColor(color ?: fg)
        t.setPadding(dp(12), dp(6), dp(12), dp(6))
        if (idx == selected) t.background = Pal.round((accent and 0x00FFFFFF) or 0x33000000, dp(14).toFloat())
        t.setOnClickListener { onPick(idx) }
        row.addView(t)
    }
    chip("全部", null, -1)
    for (i in BM.colors.indices) chip("●", BM.colors[i], i)
    return row
}

fun androidx.appcompat.app.AlertDialog.Builder.colorItems(onPick: (Int) -> Unit): androidx.appcompat.app.AlertDialog.Builder {
    val items = ArrayList<CharSequence>()
    for ((i, n) in BM.names.withIndex()) {
        val sp = android.text.SpannableString(n)
        sp.setSpan(
            android.text.style.ForegroundColorSpan(BM.colors[i]), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        sp.setSpan(android.text.style.RelativeSizeSpan(1.5f), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        items.add(sp)
    }
    val ad = android.widget.ArrayAdapter<CharSequence>(context, android.R.layout.simple_list_item_1, items)
    return setAdapter(ad) { _, w -> onPick(w) }
}

class Playlist(
    val id: String, var name: String, val items: MutableList<String> = ArrayList(),
    var showAuthor: Boolean = true, var showCp: Boolean = false, var grid: Boolean = false
)

class Stats {
    val dailyMs = LinkedHashMap<String, Long>()
    var readChars = 0L
    var listenMs = 0L
    val days = LinkedHashSet<String>()
}

object Store {
    lateinit var booksDir: File
    lateinit var coversDir: File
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
        coversDir = File(ctx.filesDir, "covers")
        coversDir.mkdirs()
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
                        sent = j.optInt("sent"), cover = j.optString("cover"), lastRead = j.optLong("lastRead"), folderAt = j.optLong("folderAt")
                    )
                )
            }
            val ma = o.optJSONArray("bookmarks") ?: JSONArray()
            for (i in 0 until ma.length()) {
                val j = ma.getJSONObject(i)
                bookmarks.add(
                    Bookmark(
                        j.getString("id"), j.getString("bookId"), j.optInt("chapter"), j.optInt("para"),
                        j.optString("note"), j.optLong("time"), j.optInt("color"), j.optString("memo"), j.optInt("start", -1), j.optInt("end", -1)
                    )
                )
            }
            val pa = o.optJSONArray("playlists") ?: JSONArray()
            for (i in 0 until pa.length()) {
                val j = pa.getJSONObject(i)
                val items = ArrayList<String>()
                j.optJSONArray("items")?.let { ia -> for (k in 0 until ia.length()) items.add(ia.getString(k)) }
                playlists.add(
                    Playlist(
                        j.getString("id"), j.getString("name"), items,
                        j.optBoolean("showAuthor", true), j.optBoolean("showCp", false), j.optBoolean("grid", false)
                    )
                )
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
                        .put("chapter", b.chapter).put("para", b.para).put("sent", b.sent).put("cover", b.cover).put("lastRead", b.lastRead).put("folderAt", b.folderAt).put("added", b.added)
                        .put("author", b.author).put("cp", b.cp).put("words", b.words).put("chCount", b.chCount)
                        .put("modified", b.modified).put("tags", JSONArray(b.tags))
                        .put("extra", JSONObject().also { eo -> for ((k, v) in b.extra) eo.put(k, v) })
                )
            }
            val ma = JSONArray()
            for (m in bookmarks) {
                ma.put(
                    JSONObject().put("id", m.id).put("bookId", m.bookId).put("chapter", m.chapter)
                        .put("para", m.para).put("note", m.note).put("time", m.time).put("color", m.color).put("memo", m.memo).put("start", m.start).put("end", m.end)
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
                pa.put(JSONObject().put("id", p.id).put("name", p.name).put("items", JSONArray(p.items))
                        .put("showAuthor", p.showAuthor).put("showCp", p.showCp).put("grid", p.grid))
            }
            o.put("playlists", pa)
            val tmp = File(file.parentFile, "library.json.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) file.writeText(o.toString())
        } catch (e: Exception) {
        }
    }

    fun fileOf(b: Book): File = File(booksDir, b.file)

    fun moveToFolder(b: Book, fid: String?) {
        b.folderId = fid
        b.folderAt = if (fid == null) 0L else System.currentTimeMillis()
    }

    fun folderBooks(fid: String): List<Book> = books.filter { it.folderId == fid }

    fun deleteBook(b: Book) {
        val s = SpeakService.instance
        if (s != null && s.book?.id == b.id) s.pause()
        fileOf(b).delete()
        if (b.cover.isNotEmpty()) File(coversDir, b.cover).delete()
        Covers.invalidate(b.id)
        books.remove(b)
        bookmarks.removeAll { it.bookId == b.id }
        for (p in playlists) p.items.removeAll { it == b.id }
    }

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
        if (!sp.getBoolean("def22", false)) {
            // 旧版曾自动写入「字号 18、行距 1.8」,不是用户自己选的,换成新的默认值
            val e = sp.edit().putBoolean("def22", true)
            if (sp.getInt("font", 0) == 18 && Math.abs(sp.getFloat("lineSp", 0f) - 1.8f) < 0.01f) e.remove("lineSp")
            e.apply()
        }
    }

    var font: Int
        get() = sp.getInt("font", 18)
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

    var plMode: Int
        get() = sp.getInt("plMode", 0)
        set(v) { sp.edit().putInt("plMode", v).apply() }
    var coverScanned: Boolean
        get() = sp.getBoolean("coverScan2", false)
        set(v) { sp.edit().putBoolean("coverScan2", v).apply() }
    var fontIdx: Int
        get() = sp.getInt("fontIdx", 0)
        set(v) { sp.edit().putInt("fontIdx", v).apply() }
    var fontFile: String
        get() = sp.getString("fontFile", "") ?: ""
        set(v) { sp.edit().putString("fontFile", v).apply() }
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
        get() = sp.getFloat("lineSp", 1.7f)
        set(v) { sp.edit().putFloat("lineSp", v).apply() }
    var paraGap: Float
        get() = sp.getFloat("paraGap", DEF_PARA_GAP)
        set(v) { sp.edit().putFloat("paraGap", v).apply() }
    var padTop: Int
        get() = sp.getInt("padTop", DEF_PAD_TOP)
        set(v) { sp.edit().putInt("padTop", v).apply() }
    var padBottom: Int
        get() = sp.getInt("padBottom", DEF_PAD_BOTTOM)
        set(v) { sp.edit().putInt("padBottom", v).apply() }
    var padSide: Int
        get() = sp.getInt("padSide", DEF_PAD_SIDE)
        set(v) { sp.edit().putInt("padSide", v).apply() }
    var autoSpeed: Int
        get() = sp.getInt("autoSpeed", 25)
        set(v) { sp.edit().putInt("autoSpeed", v).apply() }

    const val DEF_LINE = 1.7f
    const val DEF_PARA_GAP = 0.8f
    const val DEF_PAD_TOP = 12
    const val DEF_PAD_BOTTOM = 12
    const val DEF_PAD_SIDE = 22

    fun resetSpacing() {
        lineSp = DEF_LINE
        paraGap = DEF_PARA_GAP
        padTop = DEF_PAD_TOP
        padBottom = DEF_PAD_BOTTOM
        padSide = DEF_PAD_SIDE
    }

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

    val LANGS = listOf("自动识别", "简体中文", "繁体中文", "日语", "英语", "韩语")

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

object Themes {
    val names = listOf("纸白", "米黄", "护眼绿", "淡蓝", "浅灰", "夜间")
    val list = listOf(
        Theme(0xFFFFFFFF.toInt(), 0xFF222222.toInt(), 0xFFFFF3B0.toInt()),
        Theme(0xFFF4ECD8.toInt(), 0xFF3B3224.toInt(), 0xFFE8D49A.toInt()),
        Theme(0xFFCCE8CF.toInt(), 0xFF24382A.toInt(), 0xFFA8D5AE.toInt()),
        Theme(0xFFDCE6F1.toInt(), 0xFF26333F.toInt(), 0xFFB9CCE0.toInt()),
        Theme(0xFFE9E9E9.toInt(), 0xFF2A2A2A.toInt(), 0xFFCFCFCF.toInt()),
        Theme(0xFF121212.toInt(), 0xFFCCCCCC.toInt(), 0xFF3A3A1E.toInt())
    )

    fun cur(): Theme = list[if (Prefs.night) 5 else Prefs.theme.coerceIn(0, 4)]
}

object Pal {
    private val night: Boolean get() = Prefs.night
    val bg: Int get() = if (night) 0xFF121212.toInt() else 0xFFFFFFFF.toInt()
    val card: Int get() = if (night) 0xFF1E1E1E.toInt() else 0xFFF3F4F6.toInt()
    val text: Int get() = if (night) 0xFFE6E6E6.toInt() else 0xFF1B1B1B.toInt()
    val sub: Int get() = if (night) 0xFF9A9A9A.toInt() else 0xFF8A8A8A.toInt()
    val tile: Int get() = if (night) 0xFF2A2A2A.toInt() else 0xFFE4E7EC.toInt()
    val accent: Int get() = if (night) 0xFF5FB8A8.toInt() else 0xFF1F7A6D.toInt()
    val line: Int get() = if (night) 0xFF2A2A2A.toInt() else 0xFFEDEDED.toInt()
    val hl: Int get() = if (night) 0xFF2A3A55.toInt() else 0xFFDCEBFF.toInt()

    fun round(color: Int, r: Float): android.graphics.drawable.GradientDrawable {
        val g = android.graphics.drawable.GradientDrawable()
        g.setColor(color)
        g.cornerRadius = r
        return g
    }
}

fun Context.icon(res: Int, color: Int, sizeDp: Int = 24): android.widget.ImageView {
    val v = android.widget.ImageView(this)
    v.setImageResource(res)
    v.setColorFilter(color)
    v.scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
    val s = (sizeDp * resources.displayMetrics.density + 0.5f).toInt()
    v.layoutParams = android.view.ViewGroup.LayoutParams(s, s)
    return v
}

fun Context.setBars(color: Int, lightIcons: Boolean) {
    val a = this as? android.app.Activity ?: return
    a.window.statusBarColor = color
    a.window.navigationBarColor = color
    androidx.core.view.WindowCompat.getInsetsController(a.window, a.window.decorView).apply {
        isAppearanceLightStatusBars = lightIcons
        isAppearanceLightNavigationBars = lightIcons
    }
}

object Fonts {
    val names = listOf("默认", "宋体", "黑体", "手写", "等宽")

    fun typeface(ctx: Context): android.graphics.Typeface {
        val i = Prefs.fontIdx
        if (i >= names.size && Prefs.fontFile.isNotEmpty()) {
            try {
                return android.graphics.Typeface.createFromFile(File(File(ctx.filesDir, "fonts"), Prefs.fontFile))
            } catch (e: Exception) {
            }
        }
        return when (i) {
            1 -> android.graphics.Typeface.SERIF
            2 -> android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
            3 -> android.graphics.Typeface.create("cursive", android.graphics.Typeface.NORMAL)
            4 -> android.graphics.Typeface.MONOSPACE
            else -> android.graphics.Typeface.DEFAULT
        }
    }
}

object Covers {
    private val cache = android.util.LruCache<String, android.graphics.Bitmap>(24)

    fun load(b: Book): android.graphics.Bitmap? {
        if (b.cover.isEmpty()) return null
        cache.get(b.id)?.let { return it }
        val f = File(Store.coversDir, b.cover)
        if (!f.exists()) return null
        val bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath) ?: return null
        cache.put(b.id, bmp)
        return bmp
    }

    fun invalidate(id: String) {
        cache.remove(id)
    }
}

object Importer {
    fun saveCover(b: Book, bytes: ByteArray): Boolean {
        return try {
            val o = android.graphics.BitmapFactory.Options()
            o.inJustDecodeBounds = true
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var sample = 1
            while (o.outWidth / sample > 900) sample *= 2
            val o2 = android.graphics.BitmapFactory.Options()
            o2.inSampleSize = sample
            val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2) ?: return false
            val name = b.id + ".jpg"
            File(Store.coversDir, name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
            Covers.invalidate(b.id)
            b.cover = name
            true
        } catch (e: Throwable) {
            false
        }
    }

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
        if (b.cover.isEmpty() && c is EpubContent) c.coverBytes()?.let { saveCover(b, it) }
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
