package com.nena.readaloud

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object ComicExport {
    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifEmpty { "book" }

    private fun names(z: ZipFile): List<String> {
        val out = ArrayList<String>()
        for (e in z.entries()) if (!e.isDirectory && ComicImport.isImageName(e.name)) out.add(e.name)
        out.sort()
        return out
    }

    private fun extOf(n: String) = n.substringAfterLast('.', "jpg").lowercase()

    private fun mimeOf(ext: String) = when (ext) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        else -> "image/jpeg"
    }

    private fun decodeFit(bytes: ByteArray, maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > maxSide) s *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = s
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2)
    }

    private fun saveFromFile(ctx: Context, name: String, mime: String, f: File): String? {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name)
                cv.put(MediaStore.Downloads.MIME_TYPE, mime)
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/书叶集")
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return null
                ctx.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
                "下载/书叶集/$name"
            } else {
                val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "书叶集")
                dir.mkdirs()
                val d = File(dir, name)
                f.copyTo(d, true)
                d.absolutePath
            }
        } catch (e: Throwable) {
            null
        }
    }

    private fun background(act: AppCompatActivity, start: String, job: () -> String) {
        Toast.makeText(act, start, Toast.LENGTH_SHORT).show()
        Thread {
            val res = try {
                job()
            } catch (e: Throwable) {
                "导出失败:" + (e.message ?: e.javaClass.simpleName)
            }
            act.runOnUiThread { ExportUi.showDone(act, res, false) }
        }.start()
    }

    fun show(act: AppCompatActivity, b: Book) {
        AlertDialog.Builder(act).setTitle("导出《" + b.title + "》")
            .setItems(arrayOf("导出 PDF(图片)", "导出 EPUB(图片)", "导出全部图片到文件夹")) { _, w ->
                when (w) {
                    0 -> pdf(act, b)
                    1 -> epub(act, b)
                    else -> folderDialog(act, b)
                }
            }.setNegativeButton("取消", null).show()
    }

    private fun pdf(act: AppCompatActivity, b: Book) = background(act, "正在生成 PDF…") {
        ZipFile(Store.fileOf(b)).use { z ->
            val list = names(z)
            val doc = PdfDocument()
            var n = 0
            for ((i, name) in list.withIndex()) {
                val bytes = z.getInputStream(z.getEntry(name)).use { it.readBytes() }
                val bmp = decodeFit(bytes, 2400) ?: continue
                val page = doc.startPage(PdfDocument.PageInfo.Builder(bmp.width, bmp.height, i + 1).create())
                page.canvas.drawBitmap(bmp, 0f, 0f, null)
                doc.finishPage(page)
                bmp.recycle()
                n++
            }
            val tmp = File(act.cacheDir, "comic_export.pdf")
            tmp.outputStream().use { doc.writeTo(it) }
            doc.close()
            val p = saveFromFile(act, safe(b.title) + ".pdf", "application/pdf", tmp)
            tmp.delete()
            if (p == null) "导出失败" else "已导出 $n 页到 $p"
        }
    }

    private fun xesc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun epub(act: AppCompatActivity, b: Book) = background(act, "正在生成 EPUB…") {
        ZipFile(Store.fileOf(b)).use { z ->
            val list = names(z)
            val tmp = File(act.cacheDir, "comic_export.epub")
            ZipOutputStream(tmp.outputStream().buffered()).use { zo ->
                val mt = "application/epub+zip".toByteArray()
                val me = ZipEntry("mimetype")
                me.method = ZipEntry.STORED
                me.size = mt.size.toLong()
                me.compressedSize = mt.size.toLong()
                val crc = CRC32()
                crc.update(mt)
                me.crc = crc.value
                zo.putNextEntry(me)
                zo.write(mt)
                zo.closeEntry()
                fun put(name: String, data: ByteArray) {
                    zo.putNextEntry(ZipEntry(name))
                    zo.write(data)
                    zo.closeEntry()
                }
                put("META-INF/container.xml", "<?xml version=\"1.0\"?><container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>".toByteArray())
                val manifest = StringBuilder()
                val spine = StringBuilder()
                val nav = StringBuilder()
                for ((i, name) in list.withIndex()) {
                    val ext = extOf(name)
                    val id = String.format("%04d", i + 1)
                    zo.putNextEntry(ZipEntry("OEBPS/images/i$id.$ext"))
                    z.getInputStream(z.getEntry(name)).use { it.copyTo(zo) }
                    zo.closeEntry()
                    put("OEBPS/p$id.xhtml", ("<?xml version=\"1.0\" encoding=\"utf-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>$id</title><style>html,body{margin:0;padding:0}img{width:100%;height:auto;display:block}</style></head><body><img src=\"images/i$id.$ext\" alt=\"\"/></body></html>").toByteArray())
                    manifest.append("<item id=\"p$id\" href=\"p$id.xhtml\" media-type=\"application/xhtml+xml\"/><item id=\"i$id\" href=\"images/i$id.$ext\" media-type=\"${mimeOf(ext)}\"").append(if (i == 0) " properties=\"cover-image\"" else "").append("/>")
                    spine.append("<itemref idref=\"p$id\"/>")
                    nav.append("<li><a href=\"p$id.xhtml\">").append(i + 1).append("</a></li>")
                }
                put("OEBPS/nav.xhtml", ("<?xml version=\"1.0\" encoding=\"utf-8\"?><html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><head><title>目录</title></head><body><nav epub:type=\"toc\"><ol>$nav</ol></nav></body></html>").toByteArray())
                put("OEBPS/content.opf", ("<?xml version=\"1.0\" encoding=\"utf-8\"?><package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"uid\"><metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:identifier id=\"uid\">urn:uuid:" + UUID.randomUUID() + "</dc:identifier><dc:title>" + xesc(b.title) + "</dc:title><dc:language>zh</dc:language></metadata><manifest><item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>" + manifest + "</manifest><spine>" + spine + "</spine></package>").toByteArray())
            }
            val p = saveFromFile(act, safe(b.title) + ".epub", "application/epub+zip", tmp)
            tmp.delete()
            if (p == null) "导出失败" else "已导出 ${list.size} 页到 $p"
        }
    }

    private fun folderDialog(act: AppCompatActivity, b: Book) {
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(act.dp(20), act.dp(8), act.dp(20), 0)
        fun label(t: String): TextView {
            val v = TextView(act)
            v.text = t
            v.textSize = 13f
            v.setPadding(0, act.dp(12), 0, act.dp(4))
            return v
        }
        fun radios(items: Array<String>): RadioGroup {
            val g = RadioGroup(act)
            for ((i, s) in items.withIndex()) {
                val r = RadioButton(act)
                r.text = s
                r.id = 1000 + i
                g.addView(r)
            }
            g.check(1000)
            return g
        }
        box.addView(label("输出名称"))
        val nameG = radios(arrayOf("序号(001、002…)", "书名_序号", "自定义前缀_序号"))
        box.addView(nameG)
        val prefix = EditText(act)
        prefix.hint = "自定义前缀"
        box.addView(prefix)
        box.addView(label("图片格式"))
        val fmtG = radios(arrayOf("保持原格式", "JPG", "PNG"))
        box.addView(fmtG)
        val sv = android.widget.ScrollView(act)
        sv.addView(box)
        AlertDialog.Builder(act).setTitle("导出全部图片").setView(sv)
            .setPositiveButton("选择文件夹") { _, _ ->
                val mode = nameG.checkedRadioButtonId - 1000
                val fmt = fmtG.checkedRadioButtonId - 1000
                val pre = prefix.text.toString().trim()
                if (mode == 2 && pre.isEmpty()) {
                    Toast.makeText(act, "请填写自定义前缀", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                Toast.makeText(act, "请选择或新建一个文件夹,然后点「使用此文件夹」", Toast.LENGTH_LONG).show()
                var launcher: androidx.activity.result.ActivityResultLauncher<android.net.Uri?>? = null
                launcher = act.activityResultRegistry.register("comic_tree_" + UUID.randomUUID(), ActivityResultContracts.OpenDocumentTree()) { uri ->
                    launcher?.unregister()
                    if (uri != null) toFolder(act, b, uri, mode, pre, fmt)
                }
                launcher!!.launch(null)
            }
            .setNegativeButton("取消", null).show()
    }

    private fun toFolder(act: AppCompatActivity, b: Book, tree: android.net.Uri, mode: Int, pre: String, fmt: Int) {
        Toast.makeText(act, "正在导出…", Toast.LENGTH_SHORT).show()
        Thread {
            var ok = 0
            var err = ""
            try {
                val dir = DocumentFile.fromTreeUri(act, tree) ?: throw IllegalStateException("无法访问所选文件夹")
                ZipFile(Store.fileOf(b)).use { z ->
                    val list = names(z)
                    val digits = maxOf(3, list.size.toString().length)
                    for ((i, name) in list.withIndex()) {
                        val seq = String.format("%0" + digits + "d", i + 1)
                        val base = when (mode) {
                            1 -> safe(b.title) + "_" + seq
                            2 -> safe(pre) + "_" + seq
                            else -> seq
                        }
                        val srcExt = extOf(name)
                        val ext = when (fmt) {
                            1 -> "jpg"
                            2 -> "png"
                            else -> srcExt
                        }
                        val f = dir.createFile(mimeOf(ext), "$base.$ext") ?: continue
                        val out = act.contentResolver.openOutputStream(f.uri) ?: continue
                        out.use { o ->
                            if (fmt == 0 || ext == srcExt) {
                                z.getInputStream(z.getEntry(name)).use { it.copyTo(o) }
                            } else {
                                val bytes = z.getInputStream(z.getEntry(name)).use { it.readBytes() }
                                val bmp = decodeFit(bytes, 8000)
                                if (bmp != null) {
                                    bmp.compress(if (fmt == 2) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, o)
                                    bmp.recycle()
                                }
                            }
                            Unit
                        }
                        ok++
                    }
                }
            } catch (e: Throwable) {
                err = e.message ?: e.javaClass.simpleName
            }
            act.runOnUiThread {
                val bd = AlertDialog.Builder(act).setNegativeButton("关闭", null)
                if (ok > 0) {
                    bd.setMessage("已导出 $ok 张图片到所选文件夹")
                    bd.setPositiveButton("打开文件夹") { _, _ ->
                        try {
                            val i = Intent(Intent.ACTION_VIEW)
                                .setDataAndType(DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), "vnd.android.document/directory")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            act.startActivity(i)
                        } catch (e: Throwable) {
                            Toast.makeText(act, "无法自动打开,请在文件管理器里查看", Toast.LENGTH_LONG).show()
                        }
                    }
                } else bd.setMessage("导出失败" + if (err.isNotEmpty()) ":$err" else "")
                bd.show()
            }
        }.start()
    }
}
