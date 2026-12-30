package com.nena.readaloud

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Exporter {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun buildEpub(b: RawBook): ByteArray {
        val bo = ByteArrayOutputStream()
        val z = ZipOutputStream(bo)
        val mime = "application/epub+zip".toByteArray()
        val e0 = ZipEntry("mimetype")
        e0.method = ZipEntry.STORED
        e0.size = mime.size.toLong()
        e0.compressedSize = mime.size.toLong()
        val crc = CRC32()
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
        add(
            "META-INF/container.xml",
            ("<?xml version=\"1.0\"?><container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">" +
                "<rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>").toByteArray()
        )
        val hasCover = b.cover != null && b.cover.isNotEmpty()
        val manifest = StringBuilder()
        val spine = StringBuilder()
        val ncx = StringBuilder()
        val nav = StringBuilder()
        for ((i, c) in b.chapters.withIndex()) {
            val id = "ch$i"
            manifest.append("<item id=\"$id\" href=\"$id.xhtml\" media-type=\"application/xhtml+xml\"/>")
            spine.append("<itemref idref=\"$id\"/>")
            ncx.append("<navPoint id=\"n$i\" playOrder=\"${i + 1}\"><navLabel><text>${esc(c.first)}</text></navLabel><content src=\"$id.xhtml\"/></navPoint>")
            nav.append("<li><a href=\"$id.xhtml\">${esc(c.first)}</a></li>")
            val body = StringBuilder()
            body.append("<h1>").append(esc(c.first)).append("</h1>")
            for (p in c.second) body.append("<p>").append(esc(p)).append("</p>")
            add(
                "OEBPS/$id.xhtml",
                ("<?xml version=\"1.0\" encoding=\"utf-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><meta charset=\"utf-8\"/><title>" +
                    esc(c.first) + "</title></head><body>" + body + "</body></html>").toByteArray()
            )
        }
        if (hasCover) add("OEBPS/cover.jpg", b.cover!!)
        add(
            "OEBPS/toc.ncx",
            ("<?xml version=\"1.0\" encoding=\"utf-8\"?><ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\" version=\"2005-1\"><head/><docTitle><text>" +
                esc(b.title) + "</text></docTitle><navMap>" + ncx + "</navMap></ncx>").toByteArray()
        )
        add(
            "OEBPS/nav.xhtml",
            ("<?xml version=\"1.0\" encoding=\"utf-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><head><title>目录</title></head><body><nav epub:type=\"toc\"><ol>" +
                nav + "</ol></nav></body></html>").toByteArray()
        )
        add(
            "OEBPS/content.opf",
            ("<?xml version=\"1.0\" encoding=\"utf-8\"?><package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"bid\">" +
                "<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"bid\">vleaf-" + System.currentTimeMillis() + "</dc:identifier>" +
                "<dc:title>" + esc(b.title) + "</dc:title><dc:creator>" + esc(b.author) + "</dc:creator><dc:language>zh</dc:language>" +
                (if (hasCover) "<meta name=\"cover\" content=\"cover-img\"/>" else "") + "</metadata><manifest>" +
                "<item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>" +
                "<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>" +
                (if (hasCover) "<item id=\"cover-img\" href=\"cover.jpg\" media-type=\"image/jpeg\" properties=\"cover-image\"/>" else "") +
                manifest + "</manifest><spine toc=\"ncx\">" + spine + "</spine></package>").toByteArray()
        )
        z.close()
        return bo.toByteArray()
    }

    fun loadRaw(b: Book): RawBook {
        val f = Store.fileOf(b)
        val c: BookContent = if (b.type == "epub") EpubContent(f) else TxtContent(f, b.title)
        try {
            val ch = ArrayList<Pair<String, List<String>>>()
            for (i in 0 until c.count) ch.add(Pair(c.titles.getOrElse(i) { "第" + (i + 1) + "章" }, c.paragraphs(i)))
            var cover: ByteArray? = null
            if (b.cover.isNotEmpty()) {
                val cf = File(Store.coversDir, b.cover)
                if (cf.exists()) cover = cf.readBytes()
            }
            return RawBook(b.title, b.author, ch, cover)
        } finally {
            c.close()
        }
    }

    fun saveFile(ctx: Context, name: String, mime: String, bytes: ByteArray): String? {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name)
                cv.put(MediaStore.Downloads.MIME_TYPE, mime)
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/书叶集")
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return null
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                "下载/书叶集/$name"
            } else {
                val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "书叶集")
                dir.mkdirs()
                File(dir, name).writeBytes(bytes)
                dir.absolutePath + "/" + name
            }
        } catch (e: Throwable) {
            null
        }
    }

    fun toTxt(r: RawBook): String {
        val sb = StringBuilder()
        sb.append(r.title).append("\n")
        if (r.author.isNotEmpty()) sb.append(r.author).append("\n")
        for (c in r.chapters) {
            sb.append("\n").append(c.first).append("\n\n")
            for (p in c.second) sb.append(p).append("\n\n")
        }
        return sb.toString()
    }

    fun toMd(r: RawBook): String {
        val sb = StringBuilder()
        sb.append("# ").append(r.title).append("\n\n")
        if (r.author.isNotEmpty()) sb.append("> ").append(r.author).append("\n\n")
        for (c in r.chapters) {
            sb.append("## ").append(c.first).append("\n\n")
            for (p in c.second) sb.append(p).append("\n\n")
        }
        return sb.toString()
    }

    fun toPdf(r: RawBook, fontPt: Float, pageW: Int, pageH: Int): ByteArray {
        val doc = PdfDocument()
        val margin = 48
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.BLACK
        paint.textSize = fontPt
        var pageNo = 1
        val textW = pageW - margin * 2
        val usableH = pageH - margin * 2
        fun drawBlock(layout: StaticLayout) {
            var line = 0
            while (line < layout.lineCount) {
                val top = layout.getLineTop(line)
                var end = line
                while (end < layout.lineCount && layout.getLineBottom(end) - top <= usableH) end++
                if (end == line) end = line + 1
                val bottom = layout.getLineBottom(end - 1)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo++).create())
                val cv = page.canvas
                cv.save()
                cv.clipRect(margin.toFloat(), margin.toFloat(), (margin + textW).toFloat(), (margin + usableH).toFloat())
                cv.translate(margin.toFloat(), (margin - top).toFloat())
                layout.draw(cv)
                cv.restore()
                doc.finishPage(page)
                line = end
                if (bottom <= top) break
            }
        }
        for (c in r.chapters) {
            val bodyTxt = StringBuilder()
            for (p in c.second) bodyTxt.append("　　").append(p).append("\n")
            val combined = StringBuilder()
            combined.append(c.first).append("\n\n").append(bodyTxt)
            val ss = android.text.SpannableStringBuilder(combined)
            ss.setSpan(android.text.style.AbsoluteSizeSpan((fontPt * 1.5f).toInt(), false), 0, c.first.length, 0)
            ss.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, c.first.length, 0)
            val lay = StaticLayout.Builder.obtain(ss, 0, ss.length, paint, textW).setLineSpacing(fontPt * 0.35f, 1.0f).build()
            drawBlock(lay)
        }
        if (pageNo == 1) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
            doc.finishPage(page)
        }
        val bo = ByteArrayOutputStream()
        doc.writeTo(bo)
        doc.close()
        return bo.toByteArray()
    }

    fun chapterImages(r: RawBook, idx: Int): List<Bitmap> {
        val c = r.chapters[idx]
        val w = 1080
        val pad = 80
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF222222.toInt()
        paint.textSize = 42f
        val sb = StringBuilder()
        sb.append(c.first).append("\n\n")
        for (p in c.second) sb.append("　　").append(p).append("\n")
        val ss = android.text.SpannableStringBuilder(sb)
        ss.setSpan(android.text.style.AbsoluteSizeSpan(56, false), 0, c.first.length, 0)
        ss.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, c.first.length, 0)
        val lay = StaticLayout.Builder.obtain(ss, 0, ss.length, paint, w - pad * 2)
            .setLineSpacing(18f, 1.0f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        val out = ArrayList<Bitmap>()
        val maxH = 9000
        var line = 0
        while (line < lay.lineCount) {
            val top = lay.getLineTop(line)
            var end = line
            while (end < lay.lineCount && lay.getLineBottom(end) - top <= maxH) end++
            if (end == line) end = line + 1
            val h = lay.getLineBottom(end - 1) - top
            val bmp = Bitmap.createBitmap(w, h + pad * 2, Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp)
            cv.drawColor(0xFFF6F1E7.toInt())
            cv.save()
            cv.translate(pad.toFloat(), (pad - top).toFloat())
            cv.clipRect(0f, top.toFloat(), (w - pad * 2).toFloat(), (top + h).toFloat())
            lay.draw(cv)
            cv.restore()
            out.add(bmp)
            line = end
        }
        return out
    }
}

object ExportUi {
    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifEmpty { "book" }

    fun show(act: AppCompatActivity, b: Book) {
        val items = arrayOf("导出 TXT", "导出 Markdown", "导出长图(选一章)", "导出 EPUB", "导出 PDF")
        AlertDialog.Builder(act).setTitle("导出《" + b.title + "》").setItems(items) { _, w ->
            when (w) {
                0 -> run(act, "正在导出 TXT…") { r -> msg(Exporter.saveFile(act, safe(b.title) + ".txt", "text/plain", Exporter.toTxt(r).toByteArray())) }.invoke(b)
                1 -> run(act, "正在导出 Markdown…") { r -> msg(Exporter.saveFile(act, safe(b.title) + ".md", "text/markdown", Exporter.toMd(r).toByteArray())) }.invoke(b)
                2 -> pickChapter(act, b)
                3 -> run(act, "正在导出 EPUB…") { r -> msg(Exporter.saveFile(act, safe(b.title) + ".epub", "application/epub+zip", Exporter.buildEpub(r))) }.invoke(b)
                else -> pdfDialog(act, b)
            }
        }.setNegativeButton("取消", null).show()
    }

    private fun msg(path: String?): String = if (path == null) "导出失败" else "已导出到 $path"

    private fun run(act: AppCompatActivity, start: String, job: (RawBook) -> String): (Book) -> Unit = { b ->
        Toast.makeText(act, start, Toast.LENGTH_SHORT).show()
        Thread {
            val res = try {
                job(Exporter.loadRaw(b))
            } catch (e: Throwable) {
                "导出失败:" + (e.message ?: e.javaClass.simpleName)
            }
            act.runOnUiThread { Toast.makeText(act, res, Toast.LENGTH_LONG).show() }
        }.start()
    }

    private fun pickChapter(act: AppCompatActivity, b: Book) {
        val titles = ArrayList<String>()
        val raw = try {
            Exporter.loadRaw(b)
        } catch (e: Throwable) {
            Toast.makeText(act, "读取失败:" + (e.message ?: ""), Toast.LENGTH_LONG).show()
            return
        }
        for ((i, c) in raw.chapters.withIndex()) titles.add((i + 1).toString() + ". " + c.first)
        val cur = b.chapter.coerceIn(0, maxOf(0, titles.size - 1))
        AlertDialog.Builder(act).setTitle("选择要导出长图的章节")
            .setSingleChoiceItems(titles.toTypedArray(), cur) { d, w ->
                d.dismiss()
                Toast.makeText(act, "正在生成长图…", Toast.LENGTH_SHORT).show()
                Thread {
                    val res = try {
                        val imgs = Exporter.chapterImages(raw, w)
                        var ok = 0
                        for ((k, bmp) in imgs.withIndex()) {
                            if (ShareCard.saveToGallery(act, bmp, "书叶集-" + safe(b.title) + "-第" + (w + 1) + "章-" + (k + 1), false)) ok++
                            bmp.recycle()
                        }
                        if (ok > 0) "已保存 $ok 张长图到相册(Pictures/书叶集)" else "保存失败"
                    } catch (e: Throwable) {
                        "生成失败:" + (e.message ?: e.javaClass.simpleName)
                    }
                    act.runOnUiThread { Toast.makeText(act, res, Toast.LENGTH_LONG).show() }
                }.start()
            }.setNegativeButton("取消", null).show()
    }

    private fun pdfDialog(act: AppCompatActivity, b: Book) {
        val fonts = arrayOf("小(11pt)", "中(14pt)", "大(18pt)")
        val fv = floatArrayOf(11f, 14f, 18f)
        AlertDialog.Builder(act).setTitle("PDF 设置(1/2) 字号")
            .setSingleChoiceItems(fonts, 1) { d, wf ->
                d.dismiss()
                val sizes = arrayOf("A4", "A5", "手机比例")
                val dims = arrayOf(intArrayOf(595, 842), intArrayOf(420, 595), intArrayOf(360, 640))
                AlertDialog.Builder(act).setTitle("PDF 设置(2/2) 页面大小")
                    .setSingleChoiceItems(sizes, 1) { d2, ws ->
                        d2.dismiss()
                        run(act, "正在生成 PDF,书较长时需要一会儿…") { r ->
                            msg(Exporter.saveFile(act, safe(b.title) + ".pdf", "application/pdf", Exporter.toPdf(r, fv[wf], dims[ws][0], dims[ws][1])))
                        }.invoke(b)
                    }.setNegativeButton("取消", null).show()
            }.setNegativeButton("取消", null).show()
    }
}
