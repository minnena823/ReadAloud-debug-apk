package com.nena.readaloud

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ScannedPdfException : Exception("scanned pdf")

object ComicImport {
    private val IMG_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    fun isImageName(n: String): Boolean = n.substringAfterLast('.', "").lowercase() in IMG_EXT

    fun natural(a: String, b: String): Int {
        val re = Regex("\\d+|\\D+")
        val x = re.findAll(a.lowercase()).map { it.value }.toList()
        val y = re.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]
            val q = y[i]
            val c = if (p[0].isDigit() && q[0].isDigit()) {
                val m = p.trimStart('0').padStart(1, '0')
                val n = q.trimStart('0').padStart(1, '0')
                if (m.length != n.length) m.length - n.length else m.compareTo(n)
            } else p.compareTo(q)
            if (c != 0) return c
        }
        return x.size - y.size
    }

    private fun sniffExt(b: ByteArray): String = when {
        b.size > 4 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "png"
        b.size > 3 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() -> "gif"
        b.size > 12 && b[0] == 'R'.code.toByte() && b[8] == 'W'.code.toByte() -> "webp"
        else -> "jpg"
    }

    fun writeCbz(out: File, count: Int, label: (Int) -> String = { "" }, open: (Int) -> ByteArray?): Int {
        var n = 0
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            z.setLevel(0)
            for (i in 0 until count) {
                val data = open(i) ?: continue
                val lb = label(i).substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|_]"), " ").trim()
                z.putNextEntry(ZipEntry(String.format("%05d", n) + (if (lb.isNotEmpty()) "_$lb" else "") + "." + sniffExt(data)))
                z.write(data)
                z.closeEntry()
                n++
            }
        }
        return n
    }

    fun makeBook(ctx: Context, cbz: File, title: String, folderId: String?, author: String = ""): Book? {
        var pages = 0
        var first: ByteArray? = null
        try {
            ZipFile(cbz).use { z ->
                val es = z.entries().toList().filter { isImageName(it.name) }.sortedBy { it.name }
                pages = es.size
                if (es.isNotEmpty()) first = z.getInputStream(es[0]).use { it.readBytes() }
            }
        } catch (e: Throwable) {
            return null
        }
        if (pages == 0) return null
        val id = UUID.randomUUID().toString()
        val fname = "$id.cbz"
        val dest = File(Store.booksDir, fname)
        if (!cbz.renameTo(dest)) {
            cbz.inputStream().use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
            cbz.delete()
        }
        val b = Book(id, title, fname, "comic", folderId, false, 0, 0, System.currentTimeMillis())
        b.author = author
        b.words = 0
        b.chCount = pages
        first?.let { Importer.saveCover(b, it) }
        return b
    }

    fun fromEpubFile(ctx: Context, f: File): Boolean {
        return epubImages(f) != null
    }

    private fun resolve(base: String, href: String): String {
        val h = href.substringBefore('#').substringBefore('?')
        val parts = ArrayList<String>()
        val full = if (h.startsWith("/")) h.trimStart('/') else base.substringBeforeLast('/', "") + "/" + h
        for (p in full.split('/')) {
            if (p == "" || p == ".") continue
            if (p == "..") {
                if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
            } else parts.add(java.net.URLDecoder.decode(p, "UTF-8"))
        }
        return parts.joinToString("/")
    }

    fun epubImages(f: File): List<String>? {
        try {
            ZipFile(f).use { z ->
                val container = z.getEntry("META-INF/container.xml") ?: return null
                val ct = z.getInputStream(container).use { String(it.readBytes(), Charsets.UTF_8) }
                val opfPath = Regex("full-path=\"([^\"]+)\"").find(ct)?.groupValues?.get(1) ?: return null
                val opfE = z.getEntry(opfPath) ?: return null
                val opf = z.getInputStream(opfE).use { String(it.readBytes(), Charsets.UTF_8) }
                val manifest = HashMap<String, String>()
                for (m in Regex("<item\\b[^>]*>").findAll(opf)) {
                    val t = m.value
                    val id = Regex("\\bid=\"([^\"]+)\"").find(t)?.groupValues?.get(1) ?: continue
                    val href = Regex("\\bhref=\"([^\"]+)\"").find(t)?.groupValues?.get(1) ?: continue
                    manifest[id] = href
                }
                val imgs = ArrayList<String>()
                val seen = HashSet<String>()
                var textLen = 0
                var docs = 0
                for (m in Regex("<itemref\\b[^>]*idref=\"([^\"]+)\"").findAll(opf)) {
                    val href = manifest[m.groupValues[1]] ?: continue
                    val path = resolve(opfPath, href)
                    val e = z.getEntry(path) ?: continue
                    docs++
                    val html = z.getInputStream(e).use { String(it.readBytes(), Charsets.UTF_8) }
                    textLen += html.replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), "").replace(Regex("<[^>]+>"), "").trim().length
                    for (im in Regex("(?i)(?:\\bsrc|xlink:href|\\bhref)=\"([^\"]+\\.(?:jpe?g|png|webp|gif|bmp))\"").findAll(html)) {
                        val p = resolve(path, im.groupValues[1])
                        if (z.getEntry(p) != null && seen.add(p)) imgs.add(p)
                    }
                }
                if (imgs.size >= 3 && textLen < 1500 + docs * 20) return imgs
            }
        } catch (e: Throwable) {
        }
        return null
    }

    fun importEpubAsComic(ctx: Context, f: File, paths: List<String>, title: String, folderId: String?): Book? {
        val out = File(ctx.cacheDir, "cbz_" + System.currentTimeMillis() + ".cbz")
        ZipFile(f).use { z ->
            writeCbz(out, paths.size, { i -> paths[i].substringAfterLast('/') }) { i -> z.getEntry(paths[i])?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
        }
        return makeBook(ctx, out, title, folderId)
    }

    fun importMobiAsComic(ctx: Context, images: List<ByteArray>, title: String, author: String, folderId: String?): Book? {
        val out = File(ctx.cacheDir, "cbz_" + System.currentTimeMillis() + ".cbz")
        writeCbz(out, images.size) { images[it] }
        return makeBook(ctx, out, title, folderId, author)
    }

    fun renderPdf(ctx: Context, f: File, title: String, folderId: String?): Book? {
        val out = File(ctx.cacheDir, "cbz_" + System.currentTimeMillis() + ".cbz")
        val pfd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        val r = android.graphics.pdf.PdfRenderer(pfd)
        try {
            writeCbz(out, r.pageCount) { i ->
                val pg = r.openPage(i)
                try {
                    val w = minOf(1500, maxOf(pg.width * 2, 900))
                    val h = (w.toFloat() * pg.height / pg.width).toInt()
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    pg.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val bo = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, bo)
                    bmp.recycle()
                    bo.toByteArray()
                } finally {
                    pg.close()
                }
            }
        } finally {
            r.close()
        }
        return makeBook(ctx, out, title, folderId)
    }

    // ---------- 图片 -> 漫画 / PDF / EPUB ----------
    class Img(val name: String, val open: () -> InputStream?)

    fun collectUris(ctx: Context, uris: List<Uri>): List<Img> =
        uris.map { u -> Img(Importer.displayName(ctx, u)) { ctx.contentResolver.openInputStream(u) } }
            .filter { isImageName(it.name) }.sortedWith { a, b -> natural(a.name, b.name) }

    fun collectTree(ctx: Context, tree: Uri): List<Img> {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return emptyList()
        val out = ArrayList<DocumentFile>()
        fun walk(d: DocumentFile, depth: Int) {
            if (depth > 3) return
            for (f in d.listFiles()) if (f.isDirectory) walk(f, depth + 1) else if (isImageName(f.name ?: "")) out.add(f)
        }
        walk(root, 0)
        return out.map { f -> Img(f.name ?: "") { ctx.contentResolver.openInputStream(f.uri) } }
            .sortedWith { a, b -> natural(a.name, b.name) }
    }

    private fun decode(i: Img, maxW: Int): Bitmap? {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        i.open()?.use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0) return null
        var s = 1
        while (o.outWidth / (s * 2) >= maxW) s *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = s
        return i.open()?.use { BitmapFactory.decodeStream(it, null, o2) }
    }

    fun buildPdf(imgs: List<Img>): ByteArray {
        val doc = android.graphics.pdf.PdfDocument()
        var n = 1
        for (im in imgs) {
            val bmp = decode(im, 1200) ?: continue
            val w = 595
            val h = (w.toFloat() * bmp.height / bmp.width).toInt().coerceAtLeast(1)
            val page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(w, h, n++).create())
            page.canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), null)
            doc.finishPage(page)
            bmp.recycle()
        }
        val bo = ByteArrayOutputStream()
        doc.writeTo(bo)
        doc.close()
        return bo.toByteArray()
    }

    fun buildImageEpub(title: String, imgs: List<Img>): ByteArray {
        val bo = ByteArrayOutputStream()
        val z = ZipOutputStream(bo)
        val mime = "application/epub+zip".toByteArray()
        val e0 = ZipEntry("mimetype")
        e0.method = ZipEntry.STORED
        e0.size = mime.size.toLong()
        e0.compressedSize = mime.size.toLong()
        val crc = java.util.zip.CRC32()
        crc.update(mime)
        e0.crc = crc.value
        z.putNextEntry(e0)
        z.write(mime)
        z.closeEntry()
        fun add(name: String, data: ByteArray) {
            z.putNextEntry(ZipEntry(name))
            z.write(data)
            z.closeEntry()
        }
        add("META-INF/container.xml", ("<?xml version=\"1.0\"?><container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>").toByteArray())
        val man = StringBuilder()
        val spine = StringBuilder()
        var n = 0
        for (im in imgs) {
            val data = im.open()?.use { it.readBytes() } ?: continue
            val ext = sniffExt(data)
            val mt = if (ext == "png") "image/png" else if (ext == "gif") "image/gif" else if (ext == "webp") "image/webp" else "image/jpeg"
            val iname = String.format("img%05d.%s", n, ext)
            add("OEBPS/$iname", data)
            add("OEBPS/p$n.xhtml", ("<?xml version=\"1.0\" encoding=\"utf-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>" + (n + 1) + "</title><meta name=\"viewport\" content=\"width=device-width\"/></head><body style=\"margin:0\"><img src=\"$iname\" style=\"width:100%\"/></body></html>").toByteArray())
            man.append("<item id=\"i$n\" href=\"$iname\" media-type=\"$mt\"/><item id=\"p$n\" href=\"p$n.xhtml\" media-type=\"application/xhtml+xml\"/>")
            spine.append("<itemref idref=\"p$n\"/>")
            n++
        }
        add("OEBPS/content.opf", ("<?xml version=\"1.0\" encoding=\"utf-8\"?><package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"bid\"><metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"bid\">vleaf-img-" + System.currentTimeMillis() + "</dc:identifier><dc:title>" + title.replace("&", "&amp;").replace("<", "&lt;") + "</dc:title><dc:language>zh</dc:language></metadata><manifest>" + man + "</manifest><spine>" + spine + "</spine></package>").toByteArray())
        z.close()
        return bo.toByteArray()
    }

    // fmt: 0 漫画包 1 PDF 2 EPUB(都会作为漫画导入 app,PDF/EPUB 另存一份到下载/书叶集)
    fun fromImages(ctx: Context, imgs: List<Img>, title: String, fmt: Int, folderId: String?): Pair<Book?, String> {
        if (imgs.isEmpty()) return Pair(null, "没有找到图片")
        var saved = ""
        if (fmt == 1) {
            val p = Exporter.saveFile(ctx, title.replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".pdf", "application/pdf", buildPdf(imgs))
            saved = if (p != null) "PDF 已保存到 $p。" else "PDF 保存失败。"
        } else if (fmt == 2) {
            val p = Exporter.saveFile(ctx, title.replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".epub", "application/epub+zip", buildImageEpub(title, imgs))
            saved = if (p != null) "EPUB 已保存到 $p。" else "EPUB 保存失败。"
        }
        val out = File(ctx.cacheDir, "cbz_" + System.currentTimeMillis() + ".cbz")
        writeCbz(out, imgs.size, { i -> imgs[i].name }) { i -> imgs[i].open()?.use { it.readBytes() } }
        return Pair(makeBook(ctx, out, title, folderId), saved)
    }
}
