package com.nena.readaloud

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

object ShareCard {
    private fun logo(ctx: Context, size: Int): Bitmap {
        val src = android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.ic_ball)
        return Bitmap.createScaledBitmap(src, size, size, true)
    }

    fun render(ctx: Context, quote0: String, title: String, author: String): Bitmap {
        val w = 1080
        val pad = 100
        val quote = if (quote0.length > 700) quote0.take(700) + "…" else quote0
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.color = 0xFF2B2B2B.toInt()
        tp.textSize = 50f
        tp.typeface = Typeface.DEFAULT
        val layout = StaticLayout.Builder.obtain(quote, 0, quote.length, tp, w - pad * 2)
            .setLineSpacing(0f, 1.6f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        val top = 220
        val gapBelow = 110
        val titleBlock = 150
        val footer = 230
        val h = top + layout.height + gapBelow + titleBlock + footer
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFF6F1E7.toInt())
        val mark = Paint(Paint.ANTI_ALIAS_FLAG)
        mark.color = 0xFF1F7A6D.toInt()
        mark.textSize = 220f
        mark.typeface = Typeface.SERIF
        c.drawText("\u201C", pad.toFloat() - 6f, 230f, mark)
        c.save()
        c.translate(pad.toFloat(), top.toFloat())
        layout.draw(c)
        c.restore()
        var y = top + layout.height + gapBelow
        val line = Paint()
        line.color = 0x33000000
        c.drawRect(pad.toFloat(), y.toFloat(), (pad + 120).toFloat(), (y + 3).toFloat(), line)
        val t1 = TextPaint(Paint.ANTI_ALIAS_FLAG)
        t1.color = 0xFF555555.toInt()
        t1.textSize = 40f
        t1.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        y += 70
        c.drawText("\u300A" + title.take(22) + "\u300B", pad.toFloat(), y.toFloat(), t1)
        if (author.isNotBlank()) {
            val t2 = TextPaint(Paint.ANTI_ALIAS_FLAG)
            t2.color = 0xFF8A8A8A.toInt()
            t2.textSize = 32f
            c.drawText(author.take(24), pad.toFloat(), (y + 52).toFloat(), t2)
        }
        val base = h - 110
        val lg = logo(ctx, 72)
        val t3 = TextPaint(Paint.ANTI_ALIAS_FLAG)
        t3.color = 0xFF8A8A8A.toInt()
        t3.textSize = 32f
        val label = "分享自——书叶集"
        val tw = t3.measureText(label)
        val total = 72 + 20 + tw
        val x0 = (w - total) / 2f
        c.drawBitmap(lg, x0, (base - 52).toFloat(), null)
        c.drawText(label, x0 + 92f, base.toFloat(), t3)
        return bmp
    }

    fun cacheFile(ctx: Context, bmp: Bitmap, name: String, png: Boolean): File {
        val dir = File(ctx.cacheDir, "share")
        dir.mkdirs()
        val f = File(dir, name + (if (png) ".png" else ".jpg"))
        f.outputStream().use {
            if (png) bmp.compress(Bitmap.CompressFormat.PNG, 100, it) else bmp.compress(Bitmap.CompressFormat.JPEG, 92, it)
        }
        return f
    }

    fun share(ctx: Context, bmp: Bitmap, name: String, png: Boolean = false) {
        try {
            val f = cacheFile(ctx, bmp, name, png)
            val uri: Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
            val i = Intent(Intent.ACTION_SEND)
            i.type = if (png) "image/png" else "image/jpeg"
            i.putExtra(Intent.EXTRA_STREAM, uri)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(i, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(ctx, "分享失败:" + (e.message ?: ""), Toast.LENGTH_SHORT).show()
        }
    }

    fun saveToGallery(ctx: Context, bmp: Bitmap, name: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/书叶集")
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
                ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                true
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.insertImage(ctx.contentResolver, bmp, name, "书叶集") != null
            }
        } catch (e: Exception) {
            false
        }
    }
}
