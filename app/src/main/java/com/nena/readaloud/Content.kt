package com.nena.readaloud

import android.net.Uri
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.Closeable
import java.io.File
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile

const val AUTO_CHUNK = 6000
const val MAX_CHAPTER = 30000

fun breakLong(lines: List<String>): List<String> {
    val out = ArrayList<String>()
    for (l in lines) {
        if (l.length <= 1500) {
            out.add(l)
            continue
        }
        val sb = StringBuilder()
        for (r in Sent.ranges(l)) {
            val piece = l.substring(r.first, r.last + 1)
            if (sb.isNotEmpty() && sb.length + piece.length > 900) {
                out.add(sb.toString().trim())
                sb.setLength(0)
            }
            sb.append(piece)
        }
        if (sb.isNotEmpty()) out.add(sb.toString().trim())
    }
    return out.filter { it.isNotEmpty() }
}

fun chunkLines(lines: List<String>, target: Int = AUTO_CHUNK): List<List<String>> {
    val out = ArrayList<List<String>>()
    var buf = ArrayList<String>()
    var size = 0
    for (l in lines) {
        buf.add(l)
        size += l.length
        if (size >= target) {
            out.add(buf)
            buf = ArrayList()
            size = 0
        }
    }
    if (buf.isNotEmpty()) {
        if (out.isNotEmpty() && size < target / 3) out[out.size - 1] = out[out.size - 1] + buf else out.add(buf)
    }
    return out
}

abstract class BookContent : Closeable {
    abstract val title: String
    abstract val titles: List<String>
    open val author: String get() = ""
    abstract fun paragraphs(i: Int): List<String>
    val count: Int get() = titles.size
}

object TextDecode {
    private const val COMMON =
        "的一是不了人我在有他这中大来上国个到说们为子和你地出道也时年得就那要下以生会自着去之过家学对可她里后小么心多天而能好都然没日于起还发成事只作当想看文无开手十用主行方又如前所本见经头面公同三已老从动两长知民样现分将外但身些与高意进把法此实回二理美点月明其种声全工话儿者向情部のにはをたがでてとしれさあいもすからなこそう"

    private fun strict(b: ByteArray, cs: Charset): String? = try {
        cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
    } catch (e: CharacterCodingException) {
        null
    }

    private fun score(s: String): Double {
        var na = 0
        var good = 0
        var bad = 0
        for (c in s) {
            if (c.code > 127 && !c.isWhitespace()) {
                na++
                if (COMMON.indexOf(c) >= 0) good++
                else if (c in '\uFF61'..'\uFF9F' || c in '\uE000'..'\uF8FF' || c == '\uFFFD') bad++
            }
        }
        return if (na == 0) 0.0 else (good - 3.0 * bad) / na
    }

    fun decode(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte())
            return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte())
            return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte())
            return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        val u = strict(b, Charsets.UTF_8)
        if (u != null) return u
        val sample = if (b.size > 200000) b.copyOf(200000) else b
        var best: Charset = Charset.forName("GB18030")
        var bs = -9.0
        for (n in listOf("windows-31j", "EUC-JP", "GB18030", "Big5")) {
            val cs = try {
                Charset.forName(n)
            } catch (e: Exception) {
                continue
            }
            val txt = String(sample, cs)
            val rep = txt.count { it == '\uFFFD' }
            if (rep > txt.length / 200) continue
            val sc = score(txt)
            if (sc > bs) {
                bs = sc
                best = cs
            }
        }
        return String(b, best)
    }
}

private val ENT = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
    "hellip" to "…", "mdash" to "—", "ndash" to "–", "ldquo" to "“", "rdquo" to "”",
    "lsquo" to "‘", "rsquo" to "’"
)

fun decodeEntities(s: String): String {
    if (!s.contains('&')) return s
    val sb = StringBuilder()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '&') {
            val j = s.indexOf(';', i)
            if (j > i + 1 && j <= i + 10) {
                val ent = s.substring(i + 1, j)
                val rep: String? = when {
                    ent.startsWith("#x") || ent.startsWith("#X") ->
                        ent.substring(2).toIntOrNull(16)?.let { runCatching { String(Character.toChars(it)) }.getOrNull() }
                    ent.startsWith("#") ->
                        ent.substring(1).toIntOrNull()?.let { runCatching { String(Character.toChars(it)) }.getOrNull() }
                    else -> ENT[ent]
                }
                if (rep != null) {
                    sb.append(rep)
                    i = j + 1
                    continue
                }
            }
        }
        sb.append(c)
        i++
    }
    return sb.toString()
}

fun cleanText(s: String): String =
    decodeEntities(s.replace(Regex("<[^>]*>"), "")).replace(Regex("\\s+"), " ").trim()

fun htmlToParagraphs(html: String): List<String> {
    var s = html.replace(Regex("[\\r\\n\\t]+"), " ")
    s = Regex("(?is)<head\\b.*?</head>").replace(s, "")
    s = Regex("(?is)<(script|style)\\b.*?</\\1>").replace(s, "")
    s = Regex("(?is)<rt\\b[^>]*>.*?</rt>").replace(s, "")
    s = Regex("(?is)<rp\\b[^>]*>.*?</rp>").replace(s, "")
    s = Regex("(?i)</(p|div|h[1-6]|li|tr|blockquote|section|article|dd|dt|figcaption)\\s*>|<br\\s*/?>").replace(s, "\n")
    s = Regex("(?s)<[^>]*>").replace(s, "")
    s = decodeEntities(s)
    return s.split('\n')
        .map { it.trim { c -> c.isWhitespace() || c == '\u3000' || c == '\u00A0' } }
        .filter { it.isNotEmpty() }
}

class TxtContent(file: File, fallback: String) : BookContent() {
    override val title: String = fallback
    override val titles = ArrayList<String>()
    private val chapters = ArrayList<List<String>>()

    init {
        val text = TextDecode.decode(file.readBytes())
        val lines = breakLong(
            text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
                .map { it.trim { c -> c.isWhitespace() || c == '\u3000' || c == '\uFEFF' } }
                .filter { it.isNotEmpty() }
        )
        val head = Regex(
            "^(第[零〇一二三四五六七八九十百千万0-9０-９]+[章节節回卷部篇集話话幕巻].{0,30}" +
                "|(序章|终章|終章|楔子|尾声|尾聲|番外|后记|後記|前言|あとがき|プロローグ|エピローグ).{0,20}" +
                "|(?i:chapter|prologue|epilogue)\\b.{0,30})$"
        )
        var curTitle = ""
        var cur = ArrayList<String>()
        var found = 0
        val t = ArrayList<String>()
        val p = ArrayList<List<String>>()
        for (l in lines) {
            if (l.length <= 40 && head.matches(l)) {
                if (cur.isNotEmpty()) {
                    t.add(if (curTitle.isEmpty()) "开头" else curTitle)
                    p.add(cur)
                }
                curTitle = l
                cur = ArrayList()
                found++
            }
            cur.add(l)
        }
        if (cur.isNotEmpty()) {
            t.add(if (curTitle.isEmpty()) "开头" else curTitle)
            p.add(cur)
        }
        if (found >= 2) {
            for ((k, ch) in p.withIndex()) {
                val len = ch.sumOf { it.length }
                if (len > MAX_CHAPTER) {
                    val parts = chunkLines(ch)
                    for ((j, part) in parts.withIndex()) {
                        titles.add(t[k] + " · " + (j + 1))
                        chapters.add(part)
                    }
                } else {
                    titles.add(t[k])
                    chapters.add(ch)
                }
            }
        } else {
            val parts = chunkLines(lines)
            for ((j, part) in parts.withIndex()) {
                titles.add(if (parts.size == 1) fallback else "第${j + 1}部分")
                chapters.add(part)
            }
        }
        if (chapters.isEmpty()) {
            titles.add(fallback)
            chapters.add(listOf("这个文件是空的"))
        }
    }

    override fun paragraphs(i: Int): List<String> = chapters[i]
    override fun close() {}
}

class EpubContent(file: File) : BookContent() {
    private val zip = ZipFile(file)
    override var title: String = file.nameWithoutExtension
    override var author: String = ""
    private var coverPath: String? = null
    override val titles = ArrayList<String>()
    private val paths = ArrayList<String>()
    private val cache = HashMap<Int, List<String>>()
    private val entryPath = ArrayList<Int>()
    private val entryPart = ArrayList<Int>()
    private val splits = HashMap<Int, List<List<String>>>()

    @Synchronized
    private fun readText(path: String): String? {
        val e = zip.getEntry(path) ?: zip.getEntry(Uri.decode(path)) ?: return null
        return zip.getInputStream(e).use { TextDecode.decode(it.readBytes()) }
    }

    private fun norm(p: String): String {
        val out = ArrayList<String>()
        for (s in p.split('/')) {
            when (s) {
                "", "." -> {}
                ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
                else -> out.add(s)
            }
        }
        return out.joinToString("/")
    }

    init {
        val container = readText("META-INF/container.xml") ?: throw IllegalStateException("无效的 EPUB")
        val opfPath = Regex("full-path\\s*=\\s*[\"']([^\"']+)[\"']").find(container)?.groupValues?.get(1)
            ?: throw IllegalStateException("EPUB 缺少 OPF")
        val opf = readText(opfPath) ?: throw IllegalStateException("EPUB 缺少 OPF")
        val base = opfPath.substringBeforeLast('/', "")

        fun resolve(href: String, from: String = base): String =
            norm((if (from.isEmpty()) "" else "$from/") + Uri.decode(href.substringBefore('#')))

        val ids = ArrayList<String>()
        val hrefs = HashMap<String, String>()
        val types = HashMap<String, String>()
        val props = HashMap<String, String>()
        val spine = ArrayList<String>()
        val xp = Xml.newPullParser()
        xp.setInput(StringReader(opf))
        var ev = xp.eventType
        var inTitle = false
        var gotTitle = false
        var inCreator = false
        var coverMetaId: String? = null
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                val n = xp.name.substringAfter(':').lowercase()
                if (n == "item") {
                    val id = xp.getAttributeValue(null, "id") ?: ""
                    ids.add(id)
                    hrefs[id] = xp.getAttributeValue(null, "href") ?: ""
                    types[id] = xp.getAttributeValue(null, "media-type") ?: ""
                    props[id] = xp.getAttributeValue(null, "properties") ?: ""
                } else if (n == "itemref") {
                    val r = xp.getAttributeValue(null, "idref")
                    if (r != null) spine.add(r)
                } else if (n == "meta") {
                    if (xp.getAttributeValue(null, "name") == "cover") coverMetaId = xp.getAttributeValue(null, "content")
                } else if (n == "title" && !gotTitle) {
                    inTitle = true
                } else if (n == "creator" && author.isEmpty()) {
                    inCreator = true
                }
            } else if (ev == XmlPullParser.TEXT) {
                if (inCreator) {
                    val t = xp.text.trim()
                    if (t.isNotEmpty()) author = t
                }
                if (inTitle) {
                    val t = xp.text.trim()
                    if (t.isNotEmpty()) {
                        title = t
                        gotTitle = true
                    }
                }
            } else if (ev == XmlPullParser.END_TAG) {
                inTitle = false
                inCreator = false
            }
            ev = xp.next()
        }

        val cid = coverMetaId?.takeIf { hrefs.containsKey(it) }
            ?: ids.firstOrNull { (props[it] ?: "").split(' ').contains("cover-image") }
            ?: ids.firstOrNull {
                (types[it] ?: "").startsWith("image/") && (it.contains("cover", true) || (hrefs[it] ?: "").contains("cover", true))
            }
        if (cid != null && !(hrefs[cid] ?: "").isEmpty()) coverPath = resolve(hrefs[cid] ?: "")

        val toc = HashMap<String, String>()
        for (id in ids) {
            val href = hrefs[id] ?: continue
            if (href.isEmpty()) continue
            val path = resolve(href)
            val dir = path.substringBeforeLast('/', "")
            if (types[id] == "application/x-dtbncx+xml") {
                val x = readText(path) ?: continue
                val re = Regex("(?is)<navPoint\\b.*?<text[^>]*>(.*?)</text>.*?<content[^>]*src\\s*=\\s*[\"']([^\"']+)[\"']")
                for (m in re.findAll(x)) {
                    val key = resolve(m.groupValues[2], dir)
                    val t = cleanText(m.groupValues[1])
                    if (t.isNotEmpty() && !toc.containsKey(key)) toc[key] = t
                }
            } else if ((props[id] ?: "").split(' ').contains("nav")) {
                val x = readText(path) ?: continue
                val re = Regex("(?is)<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>")
                for (m in re.findAll(x)) {
                    val key = resolve(m.groupValues[1], dir)
                    val t = cleanText(m.groupValues[2])
                    if (t.isNotEmpty() && !toc.containsKey(key)) toc[key] = t
                }
            }
        }

        for (id in spine) {
            val href = hrefs[id] ?: continue
            val type = types[id] ?: ""
            if (!type.contains("html")) continue
            if ((props[id] ?: "").split(' ').contains("nav")) continue
            val path = resolve(href)
            if (zip.getEntry(path) == null && zip.getEntry(Uri.decode(path)) == null) continue
            paths.add(path)
        }
        for ((i, p) in paths.withIndex()) {
            var t = toc[p] ?: ""
            if (t.isEmpty()) {
                val h = readText(p)
                if (h != null) {
                    val m = Regex("(?is)<h[1-3][^>]*>(.*?)</h[1-3]>").find(h)
                    if (m != null) t = cleanText(m.groupValues[1])
                }
            }
            val sz = (zip.getEntry(p) ?: zip.getEntry(Uri.decode(p)))?.size ?: 0L
            var parts: List<List<String>>? = null
            if (sz > 100000L) {
                val all = breakLong(htmlToParagraphs(readText(p) ?: ""))
                if (all.sumOf { it.length } > MAX_CHAPTER) parts = chunkLines(all)
            }
            if (parts != null && parts.size > 1) {
                splits[i] = parts
                for (k in parts.indices) {
                    entryPath.add(i)
                    entryPart.add(k)
                    titles.add(if (t.isEmpty()) "第${k + 1}部分" else t + " · " + (k + 1))
                }
            } else {
                entryPath.add(i)
                entryPart.add(-1)
                titles.add(if (t.isEmpty()) "第${i + 1}节" else t)
            }
        }
        if (paths.isEmpty()) throw IllegalStateException("EPUB 没有可读章节")
    }

    @Synchronized
    fun coverBytes(): ByteArray? {
        val p = coverPath ?: return null
        val e = zip.getEntry(p) ?: zip.getEntry(Uri.decode(p)) ?: return null
        return try {
            zip.getInputStream(e).use { it.readBytes() }
        } catch (x: Exception) {
            null
        }
    }

    @Synchronized
    override fun paragraphs(i: Int): List<String> {
        val c = cache[i]
        if (c != null) return c
        val part = entryPart[i]
        if (part >= 0) return splits[entryPath[i]]?.getOrNull(part) ?: emptyList()
        val h = readText(paths[entryPath[i]]) ?: ""
        val r = breakLong(htmlToParagraphs(h))
        if (cache.size > 4) cache.clear()
        cache[i] = r
        return r
    }

    override fun close() {
        try {
            zip.close()
        } catch (e: Exception) {
        }
    }
}
