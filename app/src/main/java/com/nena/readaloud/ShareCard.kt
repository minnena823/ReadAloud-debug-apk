package com.nena.readaloud

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val THOUGHT_COLOR = 100

object ShareCard {
    class Scheme(val name: String, val bg: Int, val fg: Int, val sub: Int, val accent: Int)

    val schemes = listOf(
        Scheme("米黄", 0xFFF6F1E7.toInt(), 0xFF2B2B2B.toInt(), 0xFF8A8A8A.toInt(), 0xFF1F7A6D.toInt()),
        Scheme("纯白", 0xFFFFFFFF.toInt(), 0xFF222222.toInt(), 0xFF8A8A8A.toInt(), 0xFF1F7A6D.toInt()),
        Scheme("浅绿", 0xFFE6F0EA.toInt(), 0xFF22302A.toInt(), 0xFF7C8F85.toInt(), 0xFF1F7A6D.toInt()),
        Scheme("浅蓝", 0xFFE7EEF6.toInt(), 0xFF1F2A36.toInt(), 0xFF7F8C99.toInt(), 0xFF3B6EA5.toInt()),
        Scheme("浅粉", 0xFFF6E8E9.toInt(), 0xFF35252A.toInt(), 0xFF9A8387.toInt(), 0xFFB5535F.toInt()),
        Scheme("深夜", 0xFF1E1F22.toInt(), 0xFFDDDDDD.toInt(), 0xFF8C8C8C.toInt(), 0xFF4FB3A3.toInt())
    )
    val styleNames = listOf("经典", "居中", "卡片")

    fun logo(ctx: Context, size: Int): Bitmap {
        val src = android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.ic_ball)
        return Bitmap.createScaledBitmap(src, size, size, true)
    }

    private fun drawBrand(ctx: Context, c: Canvas, cx: Float, baseY: Float, color: Int) {
        val lg = logo(ctx, 64)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.color = color
        tp.textSize = 40f
        tp.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        tp.letterSpacing = 0.08f
        val tw = tp.measureText("书叶集")
        val total = 64 + 16 + tw
        val x0 = cx - total / 2f
        c.drawBitmap(lg, x0, baseY - 50f, null)
        c.drawText("书叶集", x0 + 80f, baseY, tp)
    }

    fun render(ctx: Context, quote0: String, title: String, author: String, style: Int, scheme: Int, time: Long): Bitmap {
        val sc = schemes[scheme.coerceIn(0, schemes.size - 1)]
        val w = 1080
        val outer = if (style == 2) 70 else 0
        val pad = if (style == 2) 110 else 100
        val quote = if (quote0.length > 700) quote0.take(700) + "…" else quote0
        val centered = style == 1
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.color = sc.fg
        tp.textSize = 50f
        tp.typeface = Typeface.DEFAULT
        val layout = StaticLayout.Builder.obtain(quote, 0, quote.length, tp, w - pad * 2)
            .setLineSpacing(0f, 1.6f)
            .setAlignment(if (centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL).build()
        val top = outer + (if (style == 1) 170 else 230)
        val h = top + layout.height + 110 + 150 + 260 + outer
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (style == 2) {
            c.drawColor(if (scheme == 5) 0xFF2A2B2F.toInt() else (sc.accent and 0x00FFFFFF) or 0x33000000)
            val card = Paint(Paint.ANTI_ALIAS_FLAG)
            card.color = sc.bg
            card.setShadowLayer(24f, 0f, 8f, 0x33000000)
            c.drawRoundRect(RectF(outer.toFloat(), outer.toFloat(), (w - outer).toFloat(), (h - outer).toFloat()), 36f, 36f, card)
        } else {
            c.drawColor(sc.bg)
        }
        val mark = Paint(Paint.ANTI_ALIAS_FLAG)
        mark.color = sc.accent
        mark.typeface = Typeface.SERIF
        if (style == 1) {
            mark.textSize = 120f
            mark.textAlign = Paint.Align.CENTER
            c.drawText("\u201C", w / 2f, outer + 190f, mark)
        } else {
            mark.textSize = 220f
            c.drawText("\u201C", pad.toFloat() - 6f, outer + 240f, mark)
        }
        c.save()
        c.translate(pad.toFloat(), top.toFloat())
        layout.draw(c)
        c.restore()
        var y = top + layout.height + 110
        val line = Paint()
        line.color = (sc.sub and 0x00FFFFFF) or 0x55000000
        if (centered) {
            c.drawRect(w / 2f - 60f, y.toFloat(), w / 2f + 60f, (y + 3).toFloat(), line)
        } else {
            c.drawRect(pad.toFloat(), y.toFloat(), (pad + 120).toFloat(), (y + 3).toFloat(), line)
        }
        val t1 = TextPaint(Paint.ANTI_ALIAS_FLAG)
        t1.color = sc.fg
        t1.alpha = 220
        t1.textSize = 40f
        t1.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val t2 = TextPaint(Paint.ANTI_ALIAS_FLAG)
        t2.color = sc.sub
        t2.textSize = 32f
        y += 72
        val tt = "\u300A" + title.take(22) + "\u300B"
        if (centered) {
            t1.textAlign = Paint.Align.CENTER
            t2.textAlign = Paint.Align.CENTER
            c.drawText(tt, w / 2f, y.toFloat(), t1)
            if (author.isNotBlank()) c.drawText(author.take(24), w / 2f, (y + 52).toFloat(), t2)
        } else {
            c.drawText(tt, pad.toFloat(), y.toFloat(), t1)
            if (author.isNotBlank()) c.drawText(author.take(24), pad.toFloat(), (y + 52).toFloat(), t2)
        }
        val tm = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tm.color = sc.sub
        tm.textSize = 28f
        tm.textAlign = Paint.Align.CENTER
        val ts = SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(Date(time))
        c.drawText(ts, w / 2f, (h - outer - 150).toFloat(), tm)
        drawBrand(ctx, c, w / 2f, (h - outer - 70).toFloat(), sc.accent)
        return bmp
    }

    fun cacheFile(ctx: Context, bmp: Bitmap, name: String, png: Boolean): File {
        val dir = File(ctx.cacheDir, "share")
        dir.mkdirs()
        val f = File(dir, name + (if (png) ".png" else ".jpg"))
        f.outputStream().use {
            if (png) bmp.compress(Bitmap.CompressFormat.PNG, 100, it) else bmp.compress(Bitmap.CompressFormat.JPEG, 94, it)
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

    fun saveToGallery(ctx: Context, bmp: Bitmap, name: String, png: Boolean = true): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, name + (if (png) ".png" else ".jpg"))
                cv.put(MediaStore.Images.Media.MIME_TYPE, if (png) "image/png" else "image/jpeg")
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/书叶集")
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
                ctx.contentResolver.openOutputStream(uri)?.use {
                    if (png) bmp.compress(Bitmap.CompressFormat.PNG, 100, it) else bmp.compress(Bitmap.CompressFormat.JPEG, 94, it)
                }
                true
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.insertImage(ctx.contentResolver, bmp, name, "书叶集") != null
            }
        } catch (e: Exception) {
            false
        }
    }

    fun pick(act: AppCompatActivity, quote: String, title: String, author: String) {
        var style = 0
        var scheme = 0
        val time = System.currentTimeMillis()
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        val preview = ImageView(act)
        preview.adjustViewBounds = true
        preview.scaleType = ImageView.ScaleType.FIT_CENTER
        val sv = ScrollView(act)
        sv.addView(preview, LinearLayout.LayoutParams(-1, -2))
        col.addView(sv, LinearLayout.LayoutParams(-1, (act.resources.displayMetrics.heightPixels * 0.42f).toInt()))
        var cur: Bitmap? = null
        fun redraw() {
            val b = render(act, quote, title, author, style, scheme, time)
            cur = b
            preview.setImageBitmap(b)
        }
        fun chipRow(names: List<String>, selected: () -> Int, pick: (Int) -> Unit): LinearLayout {
            val row = LinearLayout(act)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, act.dp(10), 0, 0)
            val views = ArrayList<TextView>()
            fun paint() {
                for ((i, v) in views.withIndex()) {
                    val on = i == selected()
                    v.setTextColor(if (on) 0xFFFFFFFF.toInt() else 0xFF444444.toInt())
                    v.background = Pal.round(if (on) 0xFF1F7A6D.toInt() else 0xFFE6E6E6.toInt(), act.dp(14).toFloat())
                }
            }
            for ((i, n) in names.withIndex()) {
                val v = TextView(act)
                v.text = n
                v.textSize = 13f
                v.setPadding(act.dp(13), act.dp(5), act.dp(13), act.dp(5))
                v.setOnClickListener {
                    pick(i)
                    paint()
                    redraw()
                }
                val lp = LinearLayout.LayoutParams(-2, -2)
                lp.rightMargin = act.dp(8)
                row.addView(v, lp)
                views.add(v)
            }
            paint()
            return row
        }
        col.addView(chipRow(styleNames, { style }, { style = it }))
        col.addView(chipRow(schemes.map { it.name }, { scheme }, { scheme = it }))
        redraw()
        AlertDialog.Builder(act).setTitle("分享样式").setView(Dialogs.wrap(act, col))
            .setPositiveButton("分享") { _, _ ->
                cur?.let { share(act, it, "quote-" + System.currentTimeMillis() / 1000) }
            }
            .setNeutralButton("保存") { _, _ ->
                val ok = cur?.let { saveToGallery(act, it, "书叶集-摘录-" + System.currentTimeMillis() / 1000, false) } ?: false
                Toast.makeText(act, if (ok) "已保存到相册(Pictures/书叶集)" else "保存失败,请用「分享」", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("取消", null).show()
    }
}
