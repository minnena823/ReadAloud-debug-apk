package com.nena.readaloud

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.view.View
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

    private fun blend(base: Int, over: Int, a: Float): Int {
        val r = (Color.red(base) * (1 - a) + Color.red(over) * a).toInt()
        val g = (Color.green(base) * (1 - a) + Color.green(over) * a).toInt()
        val b = (Color.blue(base) * (1 - a) + Color.blue(over) * a).toInt()
        return Color.rgb(r, g, b)
    }

    fun render(ctx: Context, quote0: String, title: String, author: String, style: Int, scheme: Int, time: Long): Bitmap {
        val sc = schemes[scheme.coerceIn(0, schemes.size - 1)]
        val w = 1080
        val outer = if (style == 2) 70 else 0
        val pad = if (style == 2) 110 else 100
        val textW = w - pad * 2
        val quote = if (quote0.length > 700) quote0.take(700) + "…" else quote0
        val centered = style == 1
        val align = if (centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL

        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.color = sc.fg
        tp.textSize = 50f
        tp.typeface = Typeface.DEFAULT
        val layout = StaticLayout.Builder.obtain(quote, 0, quote.length, tp, textW)
            .setLineSpacing(0f, 1.6f).setAlignment(align).build()

        val t1 = TextPaint(Paint.ANTI_ALIAS_FLAG)
        t1.color = sc.fg
        t1.alpha = 220
        t1.textSize = 40f
        t1.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val tt = "\u300A" + title + "\u300B"
        val titleLayout = StaticLayout.Builder.obtain(tt, 0, tt.length, t1, textW)
            .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(0f, 1.25f).setAlignment(align).build()

        val t2 = TextPaint(Paint.ANTI_ALIAS_FLAG)
        t2.color = sc.sub
        t2.textSize = 32f
        val authorText = if (author.isNotBlank()) TextUtils.ellipsize(author, t2, textW.toFloat(), TextUtils.TruncateAt.END).toString() else ""

        val top0 = outer + (if (style == 1) 170 else 230) + 50
        val bodyH = layout.height + 64 + 36 + titleLayout.height + 42 + (if (authorText.isNotEmpty()) 20 else -30)
        val footH = 60
        val h0 = top0 + bodyH + 80 + footH + 90 + outer
        val minH = (w * 1.25f).toInt()
        val extra = maxOf(0, minH - h0) / 2
        val top = top0 + extra
        val ruleY = top + layout.height + 64
        val titleTop = ruleY + 36
        val authorBase = titleTop + titleLayout.height + 42
        val h = h0 + 2 * extra
        val footBase = h - outer - 90

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (style == 2) {
            c.drawColor(if (scheme == 5) 0xFF2A2B2F.toInt() else blend(Color.WHITE, sc.accent, 0.22f))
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

        val line = Paint(Paint.ANTI_ALIAS_FLAG)
        line.color = sc.accent
        if (centered) {
            c.drawRoundRect(RectF(w / 2f - 28f, ruleY.toFloat(), w / 2f + 28f, (ruleY + 5).toFloat()), 3f, 3f, line)
        } else {
            c.drawRoundRect(RectF(pad.toFloat(), ruleY.toFloat(), (pad + 56).toFloat(), (ruleY + 5).toFloat()), 3f, 3f, line)
        }
        c.save()
        c.translate(pad.toFloat(), titleTop.toFloat())
        titleLayout.draw(c)
        c.restore()
        if (authorText.isNotEmpty()) {
            t2.textAlign = if (centered) Paint.Align.CENTER else Paint.Align.LEFT
            c.drawText(authorText, if (centered) w / 2f else pad.toFloat(), authorBase.toFloat(), t2)
        }

        val tm = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tm.color = sc.sub
        tm.textSize = 24f
        val ts = SimpleDateFormat("yyyy.MM.dd  HH:mm", Locale.CHINA).format(Date(time))
        val logoSize = 40
        val lg = logo(ctx, logoSize)
        val tb = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tb.color = sc.sub
        tb.textSize = 26f
        tb.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        tb.letterSpacing = 0.06f
        val brand = "书叶集"
        val logoTop = footBase - logoSize / 2f - 8f
        if (centered) {
            tm.textAlign = Paint.Align.CENTER
            val total = logoSize + 10 + tb.measureText(brand) + 24 + tm.measureText(ts)
            var x = (w - total) / 2f
            c.drawBitmap(lg, x, logoTop, null)
            x += logoSize + 10
            c.drawText(brand, x, footBase.toFloat(), tb)
            x += tb.measureText(brand) + 24
            tm.textAlign = Paint.Align.LEFT
            c.drawText(ts, x, footBase.toFloat(), tm)
        } else {
            c.drawBitmap(lg, pad.toFloat(), logoTop, null)
            c.drawText(brand, pad + logoSize + 10f, footBase.toFloat(), tb)
            tm.textAlign = Paint.Align.RIGHT
            c.drawText(ts, (w - pad).toFloat(), footBase.toFloat(), tm)
        }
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
        val maxH = (act.resources.displayMetrics.heightPixels * 0.56f).toInt()
        val availW = act.resources.displayMetrics.widthPixels - act.dp(96)
        col.addView(sv, LinearLayout.LayoutParams(-1, maxH))
        var cur: Bitmap? = null
        fun redraw() {
            val b = render(act, quote, title, author, style, scheme, time)
            cur = b
            preview.setImageBitmap(b)
            val scaled = (b.height.toFloat() * availW / b.width).toInt()
            val lp = sv.layoutParams
            lp.height = minOf(scaled, maxH)
            sv.layoutParams = lp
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
                v.setSingleLine(true)
                v.gravity = Gravity.CENTER
                v.setPadding(act.dp(4), act.dp(6), act.dp(4), act.dp(6))
                v.setOnClickListener {
                    pick(i)
                    paint()
                    redraw()
                }
                val lp = LinearLayout.LayoutParams(0, -2, 1f)
                lp.leftMargin = act.dp(4)
                lp.rightMargin = act.dp(4)
                row.addView(v, lp)
                views.add(v)
            }
            paint()
            return row
        }
        fun colorRow(): LinearLayout {
            val row = LinearLayout(act)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, act.dp(14), 0, act.dp(4))
            val dots = ArrayList<View>()
            fun paint() {
                for ((i, v) in dots.withIndex()) {
                    val on = i == scheme
                    val g = android.graphics.drawable.GradientDrawable()
                    g.shape = android.graphics.drawable.GradientDrawable.OVAL
                    g.setColor(schemes[i].bg)
                    g.setStroke(act.dp(if (on) 3 else 1), if (on) 0xFF1F7A6D.toInt() else 0xFFBBBBBB.toInt())
                    v.background = g
                }
            }
            for (i in schemes.indices) {
                val cell = LinearLayout(act)
                cell.gravity = Gravity.CENTER
                val v = View(act)
                v.setOnClickListener {
                    scheme = i
                    paint()
                    redraw()
                }
                cell.addView(v, LinearLayout.LayoutParams(act.dp(28), act.dp(28)))
                row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
                dots.add(v)
            }
            paint()
            return row
        }
        col.addView(chipRow(styleNames, { style }, { style = it }))
        col.addView(colorRow())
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
