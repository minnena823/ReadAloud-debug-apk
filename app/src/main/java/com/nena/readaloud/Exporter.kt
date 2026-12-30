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

    class EpubOpts(
        val cover: Boolean = true, val chapterTitle: Boolean = true, val indent: Boolean = true,
        val lineHeight: Float = 1.6f, val serif: Boolean = false, val author: Boolean = true
    )

    fun buildEpub(b: RawBook, o: EpubOpts = EpubOpts()): ByteArray {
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
        val hasCover = o.cover && b.cover != null && b.cover.isNotEmpty()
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
            if (o.chapterTitle) body.append("<h1>").append(esc(c.first)).append("</h1>")
            for (p in c.second) body.append(if (RichText.centered(p)) "<p style=\"text-align:center;text-indent:0\">" else "<p>").append(RichText.toHtml(p)).append("</p>")
            add(
                "OEBPS/$id.xhtml",
                ("<?xml version=\"1.0\" encoding=\"utf-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><meta charset=\"utf-8\"/><link rel=\"stylesheet\" type=\"text/css\" href=\"style.css\"/><title>" +
                    esc(c.first) + "</title></head><body>" + body + "</body></html>").toByteArray()
            )
        }
        add(
            "OEBPS/style.css",
            ("body{line-height:" + o.lineHeight + ";font-family:" + (if (o.serif) "serif" else "sans-serif") + ";}p{margin:0 0 0.6em 0;text-indent:" +
                (if (o.indent) "2em" else "0") + ";}h1{text-align:center;font-size:1.4em;margin:1em 0;}code{font-family:monospace;}").toByteArray()
        )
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
                "<dc:title>" + esc(b.title) + "</dc:title><dc:creator>" + esc(if (o.author) b.author else "") + "</dc:creator><dc:language>zh</dc:language>" +
                (if (hasCover) "<meta name=\"cover\" content=\"cover-img\"/>" else "") + "</metadata><manifest>" +
                "<item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>" +
                "<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/><item id=\"css\" href=\"style.css\" media-type=\"text/css\"/>" +
                (if (hasCover) "<item id=\"cover-img\" href=\"cover.jpg\" media-type=\"image/jpeg\" properties=\"cover-image\"/>" else "") +
                manifest + "</manifest><spine toc=\"ncx\">" + spine + "</spine></package>").toByteArray()
        )
        z.close()
        return bo.toByteArray()
    }

    fun loadRaw(b: Book, rich: Boolean = false): RawBook {
        val f = Store.fileOf(b)
        val c: BookContent = if (b.type == "epub") EpubContent(f) else TxtContent(f, b.title)
        try {
            val ch = ArrayList<Pair<String, List<String>>>()
            for (i in 0 until c.count) {
                var ps = c.paragraphs(i)
                if (rich) {
                    val st = EpubStyles.get(b, i, ps)
                    if (st != null) ps = ps.mapIndexed { k, p -> st.getOrNull(k)?.let { RichText.inject(p, it) } ?: p }
                }
                ch.add(Pair(c.titles.getOrElse(i) { "第" + (i + 1) + "章" }, ps))
            }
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
            for (p in c.second) sb.append(RichText.toMd(p)).append("\n\n")
        }
        return sb.toString()
    }

    class PdfOpts(
        val fontPt: Float = 12f, val pageW: Int = 595, val pageH: Int = 842, val margin: Int = 56,
        val lineMul: Float = 1.5f, val indent: Boolean = true, val newPage: Boolean = true,
        val pageNo: Boolean = true, val serif: Boolean = false, val cover: Boolean = false
    )

    fun toPdf(r: RawBook, o: PdfOpts): ByteArray {
        val doc = PdfDocument()
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.BLACK
        paint.textSize = o.fontPt
        paint.typeface = if (o.serif) android.graphics.Typeface.SERIF else android.graphics.Typeface.DEFAULT
        val numPaint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        numPaint.color = 0xFF777777.toInt()
        numPaint.textSize = 9f
        numPaint.textAlign = android.graphics.Paint.Align.CENTER
        var pageNo = 1
        val textW = o.pageW - o.margin * 2
        val usableH = o.pageH - o.margin * 2
        fun finish(page: PdfDocument.Page) {
            if (o.pageNo) page.canvas.drawText(pageNo.toString(), o.pageW / 2f, o.pageH - o.margin / 2f + 3f, numPaint)
            doc.finishPage(page)
            pageNo++
        }
        fun drawBlock(layout: StaticLayout) {
            var line = 0
            while (line < layout.lineCount) {
                val top = layout.getLineTop(line)
                var end = line
                while (end < layout.lineCount && layout.getLineBottom(end) - top <= usableH) end++
                if (end == line) end = line + 1
                val h = layout.getLineBottom(end - 1) - top
                val page = doc.startPage(PdfDocument.PageInfo.Builder(o.pageW, o.pageH, pageNo).create())
                val cv = page.canvas
                cv.save()
                cv.clipRect(o.margin.toFloat(), o.margin.toFloat(), (o.margin + textW).toFloat(), (o.margin + h).toFloat())
                cv.translate(o.margin.toFloat(), (o.margin - top).toFloat())
                layout.draw(cv)
                cv.restore()
                finish(page)
                line = end
            }
        }
        if (o.cover) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(o.pageW, o.pageH, pageNo).create())
            val tp = TextPaint(paint)
            tp.textSize = o.fontPt * 2.4f
            tp.isFakeBoldText = true
            val tl = StaticLayout.Builder.obtain(r.title, 0, r.title.length, tp, textW).build()
            page.canvas.save()
            page.canvas.translate(o.margin.toFloat(), o.pageH * 0.35f)
            tl.draw(page.canvas)
            page.canvas.restore()
            if (r.author.isNotEmpty()) page.canvas.drawText(r.author, o.margin.toFloat(), o.pageH * 0.35f + tl.height + o.fontPt * 2f, paint)
            doc.finishPage(page)
            pageNo++
        }
        val body = StringBuilder()
        var pending: SpannableLike? = null
        for (c in r.chapters) {
            val txt = StringBuilder()
            txt.append(c.first).append("\n\n")
            for (p in c.second) txt.append(if (o.indent) "　　" else "").append(p).append("\n")
            val ss = android.text.SpannableStringBuilder(txt)
            ss.setSpan(android.text.style.AbsoluteSizeSpan((o.fontPt * 1.5f).toInt(), false), 0, c.first.length, 0)
            ss.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, c.first.length, 0)
            val lay = StaticLayout.Builder.obtain(ss, 0, ss.length, paint, textW)
                .setLineSpacing(0f, o.lineMul).setIncludePad(false).build()
            drawBlock(lay)
            if (!o.newPage) body.setLength(0)
        }
        if (pageNo == 1) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(o.pageW, o.pageH, 1).create())
            doc.finishPage(page)
        }
        val bo = ByteArrayOutputStream()
        doc.writeTo(bo)
        doc.close()
        return bo.toByteArray()
    }

    private class SpannableLike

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
    fun openFolder(act: AppCompatActivity, pictures: Boolean) {
        val rel = (if (pictures) "Pictures" else "Download") + "/书叶集"
        val tries = ArrayList<android.content.Intent>()
        tries.add(
            android.content.Intent(android.content.Intent.ACTION_VIEW)
                .setDataAndType(android.net.Uri.parse("content://com.android.externalstorage.documents/document/primary%3A" + android.net.Uri.encode(rel)), "vnd.android.document/directory")
        )
        tries.add(android.content.Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS))
        tries.add(android.content.Intent(android.content.Intent.ACTION_VIEW).setType("resource/folder"))
        for (i in tries) {
            try {
                act.startActivity(i)
                return
            } catch (e: Throwable) {
            }
        }
        Toast.makeText(act, "无法自动打开,请在文件管理器里进入 $rel", Toast.LENGTH_LONG).show()
    }

    fun showDone(act: AppCompatActivity, msg: String, pictures: Boolean) {
        val b = AlertDialog.Builder(act).setMessage(msg).setNegativeButton("关闭", null)
        if (!msg.startsWith("导出失败") && !msg.startsWith("生成失败") && !msg.startsWith("保存失败")) {
            b.setPositiveButton("打开导出文件夹") { _, _ -> openFolder(act, pictures) }
        }
        b.show()
    }

    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifEmpty { "book" }

    fun show(act: AppCompatActivity, b: Book) {
        if (b.type == "comic") {
            ComicExport.show(act, b)
            return
        }
        val items = arrayOf("导出 TXT", "导出 Markdown", "导出长图(选一章)", "导出 EPUB", "导出 PDF", "导出 Word(docx)")
        AlertDialog.Builder(act).setTitle("导出《" + b.title + "》").setItems(items) { _, w ->
            when (w) {
                0 -> run(act, "正在导出 TXT…") { r -> msg(Exporter.saveFile(act, safe(b.title) + ".txt", "text/plain", Exporter.toTxt(r).toByteArray())) }.invoke(b)
                1 -> run(act, "正在导出 Markdown…", true) { r -> msg(Exporter.saveFile(act, safe(b.title) + ".md", "text/markdown", Exporter.toMd(r).toByteArray())) }.invoke(b)
                2 -> pickChapter(act, b)
                3 -> epubDialog(act, b)
                4 -> pdfDialog(act, b)
                else -> run(act, "正在导出 Word…", true) { r -> msg(Exporter.saveFile(act, safe(b.title) + ".docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", DocxWriter.build(r))) }.invoke(b)
            }
        }.setNegativeButton("取消", null).show()
    }

    private fun msg(path: String?): String = if (path == null) "导出失败" else "已导出到 $path"

    private fun run(act: AppCompatActivity, start: String, rich: Boolean = false, job: (RawBook) -> String): (Book) -> Unit = { b ->
        Toast.makeText(act, start, Toast.LENGTH_SHORT).show()
        Thread {
            val res = try {
                job(Exporter.loadRaw(b, rich))
            } catch (e: Throwable) {
                "导出失败:" + (e.message ?: e.javaClass.simpleName)
            }
            act.runOnUiThread { showDone(act, res, false) }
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
                    act.runOnUiThread { showDone(act, res, true) }
                }.start()
            }.setNegativeButton("取消", null).show()
    }

    private fun epubDialog(act: AppCompatActivity, b: Book) {
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(act.dp(20), act.dp(8), act.dp(20), 0)
        val sels = ArrayList<android.widget.Spinner>()
        fun row(label: String, opts: Array<String>, def: Int) {
            val l = TextView(act)
            l.text = label
            l.textSize = 13f
            l.setPadding(0, act.dp(10), 0, 0)
            box.addView(l)
            val sp = android.widget.Spinner(act)
            sp.adapter = android.widget.ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, opts)
            sp.setSelection(def)
            box.addView(sp)
            sels.add(sp)
        }
        row("封面图", arrayOf("包含", "不包含"), 0)
        row("章节标题", arrayOf("显示", "不显示"), 0)
        row("段首缩进两字", arrayOf("是", "否"), 0)
        row("行距", arrayOf("1.4 倍", "1.6 倍", "1.8 倍", "2.0 倍"), 1)
        row("字体", arrayOf("默认(黑体)", "衬线(宋体风格)"), 0)
        row("作者信息", arrayOf("写入", "不写入"), 0)
        val sv = android.widget.ScrollView(act)
        sv.addView(box)
        AlertDialog.Builder(act).setTitle("EPUB 设置").setView(sv).setNegativeButton("取消", null)
            .setPositiveButton("导出") { _, _ ->
                val lh = floatArrayOf(1.4f, 1.6f, 1.8f, 2.0f)
                val o = Exporter.EpubOpts(
                    sels[0].selectedItemPosition == 0, sels[1].selectedItemPosition == 0, sels[2].selectedItemPosition == 0,
                    lh[sels[3].selectedItemPosition], sels[4].selectedItemPosition == 1, sels[5].selectedItemPosition == 0
                )
                run(act, "正在导出 EPUB…", true) { r ->
                    msg(Exporter.saveFile(act, safe(b.title) + ".epub", "application/epub+zip", Exporter.buildEpub(r, o)))
                }.invoke(b)
            }.show()
    }

    private fun pdfDialog(act: AppCompatActivity, b: Book) {
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(act.dp(20), act.dp(8), act.dp(20), 0)
        val sels = ArrayList<android.widget.Spinner>()
        fun row(label: String, opts: Array<String>, def: Int) {
            val l = TextView(act)
            l.text = label
            l.textSize = 13f
            l.setPadding(0, act.dp(10), 0, 0)
            box.addView(l)
            val sp = android.widget.Spinner(act)
            sp.adapter = android.widget.ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, opts)
            sp.setSelection(def)
            box.addView(sp)
            sels.add(sp)
        }
        row("页面大小", arrayOf("A4", "A5", "B5", "Letter", "手机比例"), 0)
        row("字号", arrayOf("10pt", "11pt", "12pt", "14pt", "16pt", "18pt"), 2)
        row("页边距", arrayOf("窄(36pt)", "标准(56pt)", "宽(72pt)"), 1)
        row("行距", arrayOf("1.0 倍", "1.3 倍", "1.5 倍", "1.8 倍", "2.0 倍"), 2)
        row("字体", arrayOf("默认(黑体)", "衬线(宋体风格)"), 0)
        row("段首缩进两字", arrayOf("是", "否"), 0)
        row("每章另起一页", arrayOf("是", "否"), 0)
        row("页码", arrayOf("显示", "不显示"), 0)
        row("封面页(书名/作者)", arrayOf("不加", "添加"), 0)
        val sv = android.widget.ScrollView(act)
        sv.addView(box)
        AlertDialog.Builder(act).setTitle("PDF 设置").setView(sv).setNegativeButton("取消", null)
            .setPositiveButton("导出") { _, _ ->
                val dims = arrayOf(intArrayOf(595, 842), intArrayOf(420, 595), intArrayOf(499, 709), intArrayOf(612, 792), intArrayOf(360, 640))
                val fonts = floatArrayOf(10f, 11f, 12f, 14f, 16f, 18f)
                val margins = intArrayOf(36, 56, 72)
                val lines = floatArrayOf(1.0f, 1.3f, 1.5f, 1.8f, 2.0f)
                val o = Exporter.PdfOpts(
                    fonts[sels[1].selectedItemPosition], dims[sels[0].selectedItemPosition][0], dims[sels[0].selectedItemPosition][1],
                    margins[sels[2].selectedItemPosition], lines[sels[3].selectedItemPosition], sels[5].selectedItemPosition == 0,
                    sels[6].selectedItemPosition == 0, sels[7].selectedItemPosition == 0, sels[4].selectedItemPosition == 1,
                    sels[8].selectedItemPosition == 1
                )
                run(act, "正在生成 PDF,书较长时需要一会儿…") { r ->
                    msg(Exporter.saveFile(act, safe(b.title) + ".pdf", "application/pdf", Exporter.toPdf(r, o)))
                }.invoke(b)
            }.show()
    }
}
