package com.nena.readaloud

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** hoshidicts 原生接口(见 cpp/yomi_jni.cpp),字符串都按 UTF-8 字节传递 */
object YomiNative {
    init {
        System.loadLibrary("yomi_jni")
    }

    external fun importZip(zip: ByteArray, outDir: ByteArray, lowRam: Boolean): ByteArray
    external fun load(paths: Array<ByteArray>, types: IntArray): Boolean
    external fun lookup(text: ByteArray, maxResults: Int, scanLength: Int): ByteArray
    external fun styles(): ByteArray
    external fun media(dict: ByteArray, path: ByteArray): ByteArray?
}

const val YOMI_TERM = 1
const val YOMI_FREQ = 2
const val YOMI_PITCH = 4
const val YOMI_KANJI = 8

class YomiDict(val title: String, val dir: String, val types: Int, var on: Boolean) {
    fun typeName(): String {
        val l = ArrayList<String>()
        if (types and YOMI_TERM != 0) l.add("释义")
        if (types and YOMI_FREQ != 0) l.add("词频")
        if (types and YOMI_PITCH != 0) l.add("音调")
        if (types and YOMI_KANJI != 0) l.add("汉字")
        return l.joinToString("、")
    }
}

/** 正文里识别到的一个词:在段落中的起点和长度 */
class YomiWord(val start: Int, val len: Int)

object Yomi {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("yomi", Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = sp(ctx).getBoolean("enabled", false)
    fun setEnabled(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("enabled", on).apply()
    fun heightPct(ctx: Context): Int = sp(ctx).getInt("height", 46)
    fun setHeightPct(ctx: Context, v: Int) = sp(ctx).edit().putInt("height", v.coerceIn(30, 75)).apply()
    fun fontPct(ctx: Context): Int = sp(ctx).getInt("font", 100)
    fun setFontPct(ctx: Context, v: Int) = sp(ctx).edit().putInt("font", v.coerceIn(70, 170)).apply()
    fun maxResults(ctx: Context): Int = sp(ctx).getInt("results", 8)
    fun setMaxResults(ctx: Context, v: Int) = sp(ctx).edit().putInt("results", v.coerceIn(1, 32)).apply()
    fun scanLength(ctx: Context): Int = sp(ctx).getInt("scan", 16)
    fun setScanLength(ctx: Context, v: Int) = sp(ctx).edit().putInt("scan", v.coerceIn(8, 32)).apply()

    /** 词典放在不参与系统云备份的目录,否则体积太大会让整个应用备份失败 */
    private fun root(ctx: Context) = File(ctx.noBackupFilesDir, "yomi")

    fun dicts(ctx: Context): MutableList<YomiDict> {
        val out = ArrayList<YomiDict>()
        val a = try {
            JSONArray(sp(ctx).getString("dicts", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val d = YomiDict(o.getString("title"), o.getString("dir"), o.getInt("types"), o.optBoolean("on", true))
            if (File(root(ctx), d.dir).isDirectory) out.add(d)
        }
        return out
    }

    fun saveDicts(ctx: Context, list: List<YomiDict>) {
        val a = JSONArray()
        for (d in list) a.put(JSONObject().put("title", d.title).put("dir", d.dir).put("types", d.types).put("on", d.on))
        sp(ctx).edit().putString("dicts", a.toString()).apply()
    }

    fun delete(ctx: Context, d: YomiDict) {
        saveDicts(ctx, dicts(ctx).filter { it.dir != d.dir })
        File(root(ctx), d.dir).deleteRecursively()
    }

    private fun detectTypes(zip: File): Int {
        var t = 0
        ZipFile(zip).use { z ->
            val it = z.entries()
            while (it.hasMoreElements()) {
                val e = it.nextElement()
                val n = e.name
                if (n.startsWith("term_bank_")) t = t or YOMI_TERM
                if (n.startsWith("kanji_bank_")) t = t or YOMI_KANJI
                if (n.startsWith("term_meta_bank_") && t and (YOMI_FREQ or YOMI_PITCH) != (YOMI_FREQ or YOMI_PITCH)) {
                    val text = z.getInputStream(e).bufferedReader().readText()
                    if (Regex("\"\\s*,\\s*\"freq\"\\s*,").containsMatchIn(text)) t = t or YOMI_FREQ
                    if (Regex("\"\\s*,\\s*\"pitch\"\\s*,").containsMatchIn(text)) t = t or YOMI_PITCH
                }
            }
        }
        return t
    }

    /** 导入一个 Yomitan 词典 zip,返回给用户看的结果。耗时,须在后台线程调用 */
    @Synchronized
    fun importZip(ctx: Context, uri: Uri): String {
        val zip = File(ctx.cacheDir, "yomi_import.zip")
        val tmp = File(root(ctx), "importing")
        try {
            ctx.contentResolver.openInputStream(uri).use { input ->
                if (input == null) return "打不开这个文件"
                zip.outputStream().use { input.copyTo(it) }
            }
            val types = detectTypes(zip)
            if (types == 0) return "这不是可用的 Yomitan 词典(没有找到词条、词频或音调数据)"
            tmp.deleteRecursively()
            tmp.mkdirs()
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val low = am.isLowRamDevice || mi.availMem < 2_000_000_000L
            val r = JSONObject(String(YomiNative.importZip(zip.absolutePath.toByteArray(), tmp.absolutePath.toByteArray(), low), Charsets.UTF_8))
            if (!r.optBoolean("ok")) return "导入失败:" + r.optString("error")
            val title = r.getString("title")
            val made = tmp.listFiles()?.firstOrNull { it.isDirectory } ?: return "导入失败:没有生成词典文件"
            val list = dicts(ctx)
            val old = list.indexOfFirst { it.title == title }
            val dir = if (old >= 0) list[old].dir else "d" + System.currentTimeMillis()
            val dest = File(root(ctx), dir)
            dest.deleteRecursively()
            if (!made.renameTo(dest)) return "导入失败:无法保存词典"
            val d = YomiDict(title, dir, types, true)
            if (old >= 0) list[old] = d else list.add(d)
            saveDicts(ctx, list)
            loadedKey = ""
            return "已导入:" + title + "(" + d.typeName() + ")"
        } catch (e: Throwable) {
            return "导入失败:" + (e.message ?: e.javaClass.simpleName)
        } finally {
            zip.delete()
            tmp.deleteRecursively()
        }
    }

    private var loadedKey = ""

    /** 按当前启用的词典和顺序装载;没有变化时直接返回 */
    @Synchronized
    fun ensureLoaded(ctx: Context): Boolean {
        val list = dicts(ctx).filter { it.on }
        val key = list.joinToString("|") { it.dir + ":" + it.types + ":" + File(root(ctx), it.dir).lastModified() }
        if (list.isEmpty()) return false
        if (key == loadedKey) return true
        val ok = YomiNative.load(
            list.map { File(root(ctx), it.dir).absolutePath.toByteArray() }.toTypedArray(),
            list.map { it.types }.toIntArray()
        )
        loadedKey = if (ok) key else ""
        return ok
    }

    fun styles(): JSONObject = try {
        JSONObject(String(YomiNative.styles(), Charsets.UTF_8))
    } catch (e: Exception) {
        JSONObject()
    }

    fun media(dict: String, path: String): ByteArray? = YomiNative.media(dict.toByteArray(), path.toByteArray())

    private fun raw(text: String, max: Int, scan: Int): List<JSONObject> {
        val a = JSONArray(String(YomiNative.lookup(text.toByteArray(Charsets.UTF_8), max, scan), Charsets.UTF_8))
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    private fun priority(e: JSONObject): Int {
        val g = e.getJSONArray("glossaries")
        var best = 2
        var rare = false
        for (i in 0 until g.length()) {
            val t = g.getJSONObject(i).optString("dtags") + " " + g.getJSONObject(i).optString("ttags")
            if (t.contains("priority")) best = 0 else if (t.contains("★")) best = minOf(best, 1)
            if (t.contains("obsolete") || t.contains("rare") || t.contains("old ") || t.contains("search")) rare = true
        }
        return if (best == 2 && rare) 3 else best
    }

    /** 今日(きょう)、昨日(きのう) 这类特殊读法通常才是日常读法;查词库不保留词典分数,靠这个标记区分 */
    private fun special(e: JSONObject): Int {
        val g = e.getJSONArray("glossaries")
        for (i in 0 until g.length()) {
            val t = g.getJSONObject(i).optString("dtags") + " " + g.getJSONObject(i).optString("ttags")
            if (t.contains("priority") && t.contains("special")) return 0
        }
        return 1
    }

    private fun rank(e: JSONObject): Int {
        val f = e.getJSONArray("freqs")
        if (f.length() == 0) return Int.MAX_VALUE
        val v = f.getJSONObject(0).getJSONArray("values")
        return if (v.length() == 0) Int.MAX_VALUE else v.getJSONObject(0).getInt("v")
    }

    /** 从 text 开头查词:最长匹配优先,其次常用标记和词频 */
    fun entries(ctx: Context, text: String): JSONArray {
        val list = raw(text, 40, scanLength(ctx))
        val sorted = list.sortedWith(
            compareByDescending<JSONObject> { it.getString("matched").length }
                .thenBy { it.getInt("pp") }
                .thenBy { priority(it) }
                .thenBy { rank(it) }
                .thenBy { special(it) }
        ).take(maxResults(ctx))
        val out = JSONArray()
        sorted.forEach { out.put(it) }
        return out
    }

    private fun matchLen(ctx: Context, text: String): Int =
        raw(text, 1, scanLength(ctx)).firstOrNull()?.getString("matched")?.length ?: 0

    private fun wordChar(c: Char) = Character.isLetterOrDigit(c) || c == '々' || c == 'ー' || c == '〆'
    private fun stop(c: Char) = "。！？!?\n\r「」『』（）()【】".indexOf(c) >= 0

    /**
     * 划线只用来定位:从划线处稍往前开始找,匹配可以延伸到划线之后(到句末为止),
     * 返回所有和划线区域有重叠的词,按在句中的顺序排列。
     */
    fun scan(ctx: Context, text: String, a: Int, b: Int): List<YomiWord> {
        if (a < 0 || a >= text.length) return emptyList()
        var from = a
        while (from > 0 && a - from < 8 && !stop(text[from - 1])) from--
        val to = minOf(b, a + 40, text.length)
        var end = to
        while (end < text.length && end < to + scanLength(ctx) && !stop(text[end])) end++
        val cand = ArrayList<YomiWord>()
        for (i in from until maxOf(to, a + 1)) {
            if (i >= text.length || !wordChar(text[i])) continue
            if (i > 0 && Character.isLowSurrogate(text[i])) continue
            val n = matchLen(ctx, text.substring(i, minOf(end.coerceAtLeast(i + 1), i + scanLength(ctx), text.length)))
            if (n > 0 && i + n > a) cand.add(YomiWord(i, n))
        }
        return pick(text, cand, a)
    }

    /** 去掉被别的词整个包住的片段和多余的单个假名,再挑出互不重叠的词 */
    fun pick(text: String, cand: List<YomiWord>, a: Int): List<YomiWord> {
        var list = cand.filter { c ->
            cand.none { d -> d !== c && d.start <= c.start && d.start + d.len >= c.start + c.len && d.len > c.len }
        }
        val solid = list.filter { !(it.len == 1 && text[it.start] in 'ぁ'..'ゖ') }
        if (solid.isNotEmpty()) list = solid
        val main = list.filter { it.start <= a && a < it.start + it.len }.maxByOrNull { it.len }
            ?: list.minByOrNull { it.start } ?: return emptyList()
        val out = arrayListOf(main)
        var edge = main.start + main.len
        for (w in list.sortedBy { it.start }) {
            if (w.start >= edge) {
                out.add(w)
                edge = w.start + w.len
            }
        }
        var left = main.start
        for (w in list.sortedByDescending { it.start + it.len }) {
            if (w.start + w.len <= left) {
                out.add(w)
                left = w.start
            }
        }
        return out.sortedBy { it.start }.take(8)
    }

    /** 划线所在的句子,用于制卡的 {sentence} */
    fun sentence(text: String, at: Int): String {
        if (text.isEmpty()) return ""
        val p = at.coerceIn(0, text.length - 1)
        var s = p
        while (s > 0 && "。！？!?\n".indexOf(text[s - 1]) < 0) s--
        var e = p
        while (e < text.length && "。！？!?\n".indexOf(text[e]) < 0) e++
        while (e < text.length && "。！？!?」』）".indexOf(text[e]) >= 0) e++
        return text.substring(s, e).trim()
    }
}
