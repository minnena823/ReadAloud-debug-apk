package com.nena.readaloud

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File

class RawBook(val title: String, val author: String, val chapters: List<Pair<String, List<String>>>, val cover: ByteArray?)

object ImportConvert {
    private val NEW_EXT = setOf("mobi", "azw3", "azw", "prc", "pdf", "html", "htm", "xhtml", "md", "markdown")

    fun supported(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".epub") || n.endsWith(".txt") || NEW_EXT.any { n.endsWith(".$it") }
    }

    fun copyIn(ctx: Context, uri: Uri, folderId: String?): Book? {
        val name = Importer.displayName(ctx, uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext == "epub") {
            val tmp = File(ctx.cacheDir, "chk_" + System.currentTimeMillis() + ".epub")
            try {
                ctx.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                val paths = ComicImport.epubImages(tmp)
                if (paths != null) return ComicImport.importEpubAsComic(ctx, tmp, paths, name.substringBeforeLast('.'), folderId)
            } catch (e: Throwable) {
            } finally {
                tmp.delete()
            }
        }
        if (ext !in NEW_EXT) return Importer.copyIn(ctx, uri, folderId)
        val bytesFile = File(ctx.cacheDir, "conv_src_" + System.currentTimeMillis() + "." + ext)
        try {
            ctx.contentResolver.openInputStream(uri)?.use { i -> bytesFile.outputStream().use { o -> i.copyTo(o) } } ?: return null
            val base = name.substringBeforeLast('.')
            val raw = when (ext) {
                "mobi", "azw3", "azw", "prc" -> {
                    val bytes = bytesFile.readBytes()
                    val imgs = try {
                        MobiReader.images(bytes)
                    } catch (e: Throwable) {
                        emptyList()
                    }
                    val rb = try {
                        MobiReader.read(bytes, base)
                    } catch (e: Throwable) {
                        if (imgs.size >= 3) null else throw e
                    }
                    val chars = rb?.chapters?.sumOf { c -> c.second.sumOf { p -> p.length } } ?: 0
                    if (imgs.size >= 3 && chars < 3000) {
                        return ComicImport.importMobiAsComic(ctx, imgs, rb?.title ?: base, rb?.author ?: "", folderId)
                    }
                    rb!!
                }
                "pdf" -> try {
                    PdfReader.read(ctx, bytesFile, base)
                } catch (e: ScannedPdfException) {
                    return ComicImport.renderPdf(ctx, bytesFile, base, folderId)
                }
                "md", "markdown" -> readMd(bytesFile.readBytes(), base)
                else -> readHtml(bytesFile.readBytes(), base)
            }
            if (raw.chapters.isEmpty()) throw IllegalStateException("没有读出任何文字内容")
            val safe = base.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifEmpty { "book" }
            val out = File(ctx.cacheDir, "$safe.epub")
            out.writeBytes(Exporter.buildEpub(raw))
            return try {
                Importer.copyIn(ctx, Uri.fromFile(out), folderId)
            } finally {
                out.delete()
            }
        } finally {
            bytesFile.delete()
        }
    }

    private fun splitHtmlByHeadings(html: String, fallbackTitle: String): List<Pair<String, List<String>>> {
        val re = Regex("(?is)<h[1-3][^>]*>(.*?)</h[1-3]>")
        val ms = re.findAll(html).toList()
        val out = ArrayList<Pair<String, List<String>>>()
        if (ms.isEmpty()) {
            val ps = htmlToParagraphs(html)
            if (ps.isNotEmpty()) out.add(Pair(fallbackTitle, ps))
            return out
        }
        val first = html.substring(0, ms[0].range.first)
        val pre = htmlToParagraphs(first)
        if (pre.isNotEmpty()) out.add(Pair(fallbackTitle, pre))
        for ((i, m) in ms.withIndex()) {
            val end = if (i + 1 < ms.size) ms[i + 1].range.first else html.length
            val title = cleanText(m.groupValues[1]).ifEmpty { "第" + (i + 1) + "章" }
            val ps = htmlToParagraphs(html.substring(m.range.last + 1, end))
            if (ps.isNotEmpty()) out.add(Pair(title, ps))
        }
        return out
    }

    fun readHtml(bytes: ByteArray, base: String): RawBook {
        val html = TextDecode.decode(bytes)
        val t = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)?.let { cleanText(it) } ?: ""
        val title = t.ifEmpty { base }
        return RawBook(title, "", splitHtmlByHeadings(html, title), null)
    }

    private fun mdInline(s: String): String {
        var t = s
        t = t.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
        t = t.replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        t = t.replace(Regex("(\\*\\*|__)(.+?)\\1"), "$2")
        t = t.replace(Regex("(?<![*\\w])[*_]([^*_]+)[*_](?![*\\w])"), "$1")
        t = t.replace("`", "")
        t = t.replace(Regex("^\\s*>+\\s?"), "")
        t = t.replace(Regex("^\\s*([-*+]|\\d+\\.)\\s+"), "· ")
        return t.trim()
    }

    fun readMd(bytes: ByteArray, base: String): RawBook {
        val text = TextDecode.decode(bytes).replace("\r\n", "\n").replace('\r', '\n')
        val chapters = ArrayList<Pair<String, List<String>>>()
        var title = base
        var cur = ArrayList<String>()
        var curTitle = base
        var inCode = false
        var first = true
        fun flush() {
            if (cur.isNotEmpty()) chapters.add(Pair(curTitle, cur))
            cur = ArrayList()
        }
        for (line in text.split('\n')) {
            if (line.trim().startsWith("```")) {
                inCode = !inCode
                continue
            }
            val h = Regex("^(#{1,3})\\s+(.*)$").find(line.trim())
            if (h != null && !inCode) {
                val t = mdInline(h.groupValues[2]).ifEmpty { "第" + (chapters.size + 1) + "章" }
                if (first && h.groupValues[1] == "#") {
                    title = t
                    curTitle = t
                    first = false
                    continue
                }
                flush()
                curTitle = t
                first = false
                continue
            }
            val s = if (inCode) line.trim() else mdInline(line)
            if (s.isNotEmpty() && !s.matches(Regex("^[-*_]{3,}$"))) cur.add(s)
        }
        flush()
        return RawBook(title, "", chapters, null)
    }
}

object MobiReader {
    private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
    private fun u32(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    private fun palmDecompress(d: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(d.size * 3)
        var buf = ByteArray(d.size * 4 + 64)
        var n = 0
        fun put(v: Int) {
            if (n >= buf.size) buf = buf.copyOf(buf.size * 2)
            buf[n++] = v.toByte()
        }
        var i = 0
        while (i < d.size) {
            val c = d[i++].toInt() and 0xFF
            when {
                c == 0 || c in 9..0x7F -> put(c)
                c in 1..8 -> {
                    var k = 0
                    while (k < c && i < d.size) {
                        put(d[i++].toInt() and 0xFF)
                        k++
                    }
                }
                c in 0x80..0xBF -> {
                    if (i >= d.size) break
                    val cc = (c shl 8) or (d[i++].toInt() and 0xFF)
                    val dist = (cc shr 3) and 0x7FF
                    val len = (cc and 7) + 3
                    if (dist == 0 || dist > n) continue
                    for (k in 0 until len) put(buf[n - dist].toInt() and 0xFF)
                }
                else -> {
                    put(' '.code)
                    put(c xor 0x80)
                }
            }
        }
        out.write(buf, 0, n)
        return out.toByteArray()
    }

    private fun trimTrailing(rec: ByteArray, flags: Int): ByteArray {
        var size = rec.size
        var num = 0
        var f = flags shr 1
        while (f != 0) {
            if (f and 1 != 0) {
                var bitpos = 0
                var result = 0
                var p = size - num
                while (true) {
                    if (p <= 0) break
                    val v = rec[p - 1].toInt() and 0xFF
                    result = result or ((v and 0x7F) shl bitpos)
                    bitpos += 7
                    p--
                    if (v and 0x80 != 0 || bitpos >= 28 || p == 0) break
                }
                num += result
            }
            f = f shr 1
        }
        if (flags and 1 != 0 && size - num - 1 >= 0) num += (rec[size - num - 1].toInt() and 3) + 1
        size -= num
        return if (size > 0) rec.copyOf(size) else ByteArray(0)
    }

    fun images(b: ByteArray): List<ByteArray> {
        if (b.size < 100) return emptyList()
        val n = u16(b, 76)
        val offs = IntArray(n) { u32(b, 78 + it * 8) }
        fun rec(i: Int): ByteArray {
            val s = offs[i]
            val e = if (i + 1 < n) offs[i + 1] else b.size
            return b.copyOfRange(s, e)
        }
        var start = 0
        for (i in 0 until n) {
            val s = offs[i]
            if (s + 8 <= b.size && String(b, s, 8, Charsets.ISO_8859_1) == "BOUNDARY" && i + 1 < n) start = i + 1
        }
        val r0 = rec(start)
        val first = if (r0.size > 112) u32(r0, 108) else -1
        val out = ArrayList<ByteArray>()
        if (first <= 0) return out
        for (i in (start + first) until n) {
            val r = rec(i)
            if (r.size < 3000) continue
            val jpg = r[0] == 0xFF.toByte() && r[1] == 0xD8.toByte()
            val png = r[0] == 0x89.toByte() && r[1] == 'P'.code.toByte()
            val gif = r[0] == 'G'.code.toByte() && r[1] == 'I'.code.toByte() && r[2] == 'F'.code.toByte()
            if (jpg || png || gif) out.add(r)
        }
        return out
    }

    fun read(b: ByteArray, base: String): RawBook {
        if (b.size < 100) throw IllegalStateException("文件太小,不是有效的 mobi/azw3")
        val n = u16(b, 76)
        val offs = IntArray(n) { u32(b, 78 + it * 8) }
        fun rec(i: Int): ByteArray {
            val s = offs[i]
            val e = if (i + 1 < n) offs[i + 1] else b.size
            return b.copyOfRange(s, e)
        }
        var start = 0
        for (i in 0 until n) {
            val s = offs[i]
            if (s + 8 <= b.size && String(b, s, 8, Charsets.ISO_8859_1) == "BOUNDARY" && i + 1 < n) start = i + 1
        }
        val r0 = rec(start)
        val comp = u16(r0, 0)
        val textRecords = u16(r0, 8)
        val enc = if (r0.size > 32) u32(r0, 28) else 65001
        val crypt = u16(r0, 12)
        if (crypt != 0) throw IllegalStateException("这本书有 DRM 加密,无法导入")
        if (comp == 17480) throw IllegalStateException("暂不支持 HUFF/CDIC 压缩的旧版 mobi,可先用 Calibre 转成 epub")
        val hdrLen = u32(r0, 20)
        val extra = if (hdrLen >= 228 && r0.size >= 244) u16(r0, 242) else 0
        val sb = ByteArrayOutputStream()
        for (i in 1..textRecords) {
            if (start + i >= n) break
            var r = rec(start + i)
            r = trimTrailing(r, extra)
            sb.write(if (comp == 2) palmDecompress(r) else r)
        }
        val raw = sb.toByteArray()
        var html = if (enc == 65001) String(raw, Charsets.UTF_8) else String(raw, charset("windows-1252"))
        if (html.length < 20) throw IllegalStateException("没有读出任何文字内容")

        var title = base
        var author = ""
        var cover: ByteArray? = null
        try {
            val fno = u32(r0, 84)
            val fnl = u32(r0, 88)
            if (fno > 0 && fnl > 0 && fno + fnl <= r0.size) title = String(r0, fno, fnl, Charsets.UTF_8).ifBlank { base }
            val exth = 16 + hdrLen
            if (r0.size > exth + 12 && String(r0, exth, 4, Charsets.ISO_8859_1) == "EXTH") {
                val cnt = u32(r0, exth + 8)
                var p = exth + 12
                var coverOff = -1
                for (k in 0 until cnt) {
                    if (p + 8 > r0.size) break
                    val t = u32(r0, p)
                    val l = u32(r0, p + 4)
                    if (l < 8 || p + l > r0.size) break
                    if (t == 100) author = String(r0, p + 8, l - 8, Charsets.UTF_8)
                    if (t == 503) title = String(r0, p + 8, l - 8, Charsets.UTF_8).ifBlank { title }
                    if (t == 201 && l >= 12) coverOff = u32(r0, p + 8)
                    p += l
                }
                val firstImg = u32(r0, 108)
                if (coverOff >= 0 && firstImg > 0 && start + firstImg + coverOff < n) cover = rec(start + firstImg + coverOff)
            }
        } catch (e: Throwable) {
        }
        html = html.replace(Regex("(?is)<head.*?</head>"), "")
        val parts = Regex("(?i)<mbp:pagebreak\\s*/?>|<html[ >]").split(html)
        val chapters = ArrayList<Pair<String, List<String>>>()
        val acc = StringBuilder()
        fun emit() {
            if (acc.isEmpty()) return
            for (c in splitSimple(acc.toString(), title)) chapters.add(c)
            acc.setLength(0)
        }
        for (p in parts) {
            acc.append(p).append("\n")
            if (acc.length > 4000) emit()
        }
        emit()
        val merged = ArrayList<Pair<String, List<String>>>()
        for (c in chapters) {
            val size = c.second.sumOf { it.length }
            if (merged.isNotEmpty() && size < 800 && c.first.startsWith("第") && false) continue
            merged.add(c)
        }
        return RawBook(title, author, merged, cover)
    }

    private var counter = 0

    private fun splitSimple(html: String, fallback: String): List<Pair<String, List<String>>> {
        val re = Regex("(?is)<h[1-3][^>]*>(.*?)</h[1-3]>")
        val ms = re.findAll(html).toList()
        val out = ArrayList<Pair<String, List<String>>>()
        if (ms.isEmpty()) {
            val ps = htmlToParagraphs(html)
            if (ps.isNotEmpty()) {
                counter++
                out.add(Pair(ps.first().take(24).let { if (ps.first().length <= 24) it else "第 $counter 节" }, ps))
            }
            return out
        }
        val pre = htmlToParagraphs(html.substring(0, ms[0].range.first))
        if (pre.isNotEmpty()) {
            counter++
            out.add(Pair("第 $counter 节", pre))
        }
        for ((i, m) in ms.withIndex()) {
            val end = if (i + 1 < ms.size) ms[i + 1].range.first else html.length
            val t = cleanText(m.groupValues[1]).ifEmpty { fallback }
            val ps = htmlToParagraphs(html.substring(m.range.last + 1, end))
            if (ps.isNotEmpty()) out.add(Pair(t, ps))
        }
        return out
    }
}

object PdfReader {
    private fun unwrap(e: Throwable): Throwable = if (e is java.lang.reflect.InvocationTargetException && e.cause != null) e.cause!! else e

    fun read(ctx: Context, f: File, base: String): RawBook {
        val docCls: Class<*>
        val stripCls: Class<*>
        try {
            Class.forName("com.tom_roush.pdfbox.android.PDFBoxResourceLoader")
                .getMethod("init", Context::class.java).invoke(null, ctx.applicationContext)
            docCls = Class.forName("com.tom_roush.pdfbox.pdmodel.PDDocument")
            stripCls = Class.forName("com.tom_roush.pdfbox.text.PDFTextStripper")
        } catch (e: ClassNotFoundException) {
            throw IllegalStateException("导入 PDF 需要先在 app/build.gradle.kts 里加入 pdfbox-android 依赖")
        }
        val musCls = Class.forName("com.tom_roush.pdfbox.io.MemoryUsageSetting")
        val doc: Any
        try {
            val mus = musCls.getMethod("setupTempFileOnly").invoke(null)
            doc = docCls.getMethod("load", File::class.java, musCls).invoke(null, f, mus)!!
        } catch (e: Throwable) {
            throw IllegalStateException("无法打开这个 PDF:" + (unwrap(e).message ?: ""))
        }
        try {
            if (docCls.getMethod("isEncrypted").invoke(doc) as Boolean) throw IllegalStateException("这个 PDF 有密码保护,无法导入")
            val pages = docCls.getMethod("getNumberOfPages").invoke(doc) as Int
            val stripper = stripCls.getDeclaredConstructor().newInstance()
            val setStart = stripCls.getMethod("setStartPage", Int::class.javaPrimitiveType)
            val setEnd = stripCls.getMethod("setEndPage", Int::class.javaPrimitiveType)
            val getText = stripCls.getMethod("getText", docCls)
            val pageText = ArrayList<String>()
            for (i in 1..pages) {
                setStart.invoke(stripper, i)
                setEnd.invoke(stripper, i)
                pageText.add(getText.invoke(stripper, doc) as String)
            }
            if (pageText.all { it.isBlank() }) throw ScannedPdfException()
            var title = base
            var author = ""
            try {
                val info = docCls.getMethod("getDocumentInformation").invoke(doc)
                if (info != null) {
                    (info.javaClass.getMethod("getTitle").invoke(info) as? String)?.let { if (it.isNotBlank()) title = it }
                    (info.javaClass.getMethod("getAuthor").invoke(info) as? String)?.let { author = it }
                }
            } catch (e: Throwable) {
            }
            val chapters = ArrayList<Pair<String, List<String>>>()
            val step = 10
            var s = 0
            while (s < pages) {
                val e = minOf(pages, s + step)
                val sb = StringBuilder()
                for (p in s until e) sb.append(pageText[p]).append("\n")
                val ps = paragraphs(sb.toString())
                if (ps.isNotEmpty()) chapters.add(Pair("第 " + (s + 1) + "-" + e + " 页", ps))
                s = e
            }
            var cover: ByteArray? = null
            try {
                val pfd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                val r = android.graphics.pdf.PdfRenderer(pfd)
                val pg = r.openPage(0)
                val w = 480
                val h = (480f * pg.height / pg.width).toInt()
                val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                pg.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                pg.close()
                r.close()
                val bo = ByteArrayOutputStream()
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, bo)
                cover = bo.toByteArray()
            } catch (e: Throwable) {
            }
            return RawBook(title, author, chapters, cover)
        } finally {
            try {
                docCls.getMethod("close").invoke(doc)
            } catch (e: Throwable) {
            }
        }
    }

    private fun paragraphs(text: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        fun flush() {
            val s = cur.toString().trim()
            if (s.isNotEmpty()) out.add(s)
            cur.setLength(0)
        }
        for (raw in text.replace("\r", "").split('\n')) {
            val line = raw.trim()
            if (line.isEmpty()) {
                flush()
                continue
            }
            if (cur.isNotEmpty()) {
                val last = cur.last()
                val cjk = last.code > 0x2E80
                if (!cjk) cur.append(' ')
            }
            cur.append(line)
            val l = line.last()
            if ("。！？.!?”」』".indexOf(l) >= 0 && line.length < 60) flush()
        }
        flush()
        return out
    }
}
