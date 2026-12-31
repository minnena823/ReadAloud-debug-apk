package com.nena.readaloud

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import java.util.Locale

fun fmtDuration(ms: Long): String {
    val m = ms / 60000
    return if (m >= 60) (m / 60).toString() + " 小时 " + (m % 60) + " 分" else m.toString() + " 分钟"
}

class ReadingStatsDialog(private val act: AppCompatActivity) {
    private val dlg = Dialog(act, android.R.style.Theme_DeviceDefault_NoActionBar)
    private lateinit var box: LinearLayout

    fun show() {
        Tracker.save()
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)
        val bar = LinearLayout(act)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(act.dp(8), act.dp(10), act.dp(16), act.dp(6))
        val back = act.icon(R.drawable.ic_back, Pal.text, 44)
        back.setPadding(act.dp(10), act.dp(10), act.dp(10), act.dp(10))
        back.setOnClickListener { dlg.dismiss() }
        bar.addView(back, LinearLayout.LayoutParams(act.dp(44), act.dp(44)))
        val t = TextView(act)
        t.text = "阅读统计"
        t.textSize = 18f
        t.setTextColor(Pal.text)
        t.setPadding(act.dp(8), 0, 0, 0)
        bar.addView(t)
        root.addView(bar)
        val sv = ScrollView(act)
        box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(act.dp(24), act.dp(4), act.dp(24), act.dp(32))
        sv.addView(box)
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Pal.bg))
        dlg.window?.setLayout(-1, -1)
        dlg.window?.statusBarColor = Pal.bg
        render()
        dlg.show()
    }

    private fun tv(t: String, size: Float, color: Int): TextView {
        val v = TextView(act)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun kv(name: String, value: String) {
        val r = LinearLayout(act)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, act.dp(9), 0, act.dp(9))
        r.addView(tv(name, 15f, Pal.sub), LinearLayout.LayoutParams(act.dp(92), -2))
        val v = tv(value, 15f, Pal.text)
        v.setLineSpacing(0f, 1.2f)
        r.addView(v, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(r)
    }

    private fun section(title: String, week: Boolean) {
        val d = Tracker.range(week)
        val h = tv(title, 17f, Pal.accent)
        h.setPadding(0, act.dp(22), 0, act.dp(4))
        box.addView(h)
        kv("阅读时长", fmtDuration(d.ms))
        kv("阅读字数", String.format(Locale.US, "%.2f 万字", d.chars / 10000.0))
        val books = d.books.entries.sortedByDescending { it.value }.take(3).mapNotNull { e ->
            val b = Store.books.firstOrNull { it.id == e.key } ?: return@mapNotNull null
            "《" + b.title + "》 " + fmtDuration(e.value)
        }
        kv("最爱书目", if (books.isEmpty()) "暂无" else books.joinToString("\n"))
        val lists = d.lists.entries.sortedByDescending { it.value }.take(3).mapNotNull { e ->
            val p = Store.playlists.firstOrNull { it.id == e.key } ?: return@mapNotNull null
            p.name + " " + fmtDuration(e.value)
        }
        kv("书单前三", if (lists.isEmpty()) "暂无" else lists.joinToString("\n"))
        val comics = d.comics.entries.sortedByDescending { it.value }.mapNotNull { e ->
            val b = Store.books.firstOrNull { it.id == e.key } ?: return@mapNotNull null
            "《" + b.title + "》 " + fmtDuration(e.value)
        }.take(3)
        kv("最爱漫画", if (comics.isEmpty()) "暂无" else comics.joinToString("\n"))
    }

    private fun render() {
        box.removeAllViews()
        val sw = LinearLayout(act)
        sw.gravity = Gravity.CENTER_VERTICAL
        sw.setPadding(0, act.dp(10), 0, act.dp(10))
        sw.addView(tv("开启阅读统计", 16f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        val s = SwitchCompat(act)
        s.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        s.isChecked = Tracker.enabled
        s.setOnCheckedChangeListener { b, on ->
            if (b.isPressed) {
                Tracker.setEnabled(on)
                render()
            }
        }
        sw.addView(s)
        box.addView(sw)
        if (!Tracker.enabled) {
            val n = tv("阅读统计已关闭,不再记录和显示阅读数据。重新开启后会继续记录。", 13f, Pal.sub)
            n.setPadding(0, act.dp(8), 0, 0)
            n.setLineSpacing(0f, 1.3f)
            box.addView(n)
            return
        }
        section("本周", true)
        section("本月", false)
        val r = LinearLayout(act)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, act.dp(28), 0, act.dp(14))
        r.addView(tv("年度阅读报告", 16f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(tv("›", 18f, Pal.sub))
        r.setOnClickListener { ReportDialog(act).show() }
        box.addView(r)
    }
}

class ReportDialog(private val act: AppCompatActivity) {
    private val dlg = Dialog(act, android.R.style.Theme_DeviceDefault_NoActionBar)
    private var key = Tracker.yearKey()
    private lateinit var content: LinearLayout
    private lateinit var yearTv: TextView
    private val paper = 0xFFF6F1E7.toInt()
    private val ink = 0xFF2B2B2B.toInt()
    private val gray = 0xFF8A8A8A.toInt()
    private val green = 0xFF1F7A6D.toInt()

    fun show() {
        Tracker.save()
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)
        val bar = LinearLayout(act)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(act.dp(8), act.dp(10), act.dp(12), act.dp(6))
        val back = act.icon(R.drawable.ic_back, Pal.text, 44)
        back.setPadding(act.dp(10), act.dp(10), act.dp(10), act.dp(10))
        back.setOnClickListener { dlg.dismiss() }
        bar.addView(back, LinearLayout.LayoutParams(act.dp(44), act.dp(44)))
        yearTv = TextView(act)
        yearTv.textSize = 16f
        yearTv.setTextColor(Pal.text)
        yearTv.gravity = Gravity.CENTER
        yearTv.setOnClickListener { pickYear() }
        bar.addView(yearTv, LinearLayout.LayoutParams(0, -2, 1f))
        val save = TextView(act)
        save.text = "保存长图"
        save.textSize = 14f
        save.setTextColor(Pal.accent)
        save.setPadding(act.dp(10), act.dp(8), act.dp(10), act.dp(8))
        save.setOnClickListener { saveImage() }
        bar.addView(save)
        val share = TextView(act)
        share.text = "分享"
        share.textSize = 14f
        share.setTextColor(Pal.accent)
        share.setPadding(act.dp(10), act.dp(8), act.dp(4), act.dp(8))
        share.setOnClickListener { shareImage() }
        bar.addView(share)
        root.addView(bar)
        val sv = ScrollView(act)
        content = LinearLayout(act)
        content.orientation = LinearLayout.VERTICAL
        sv.addView(content, LinearLayout.LayoutParams(-1, -2))
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Pal.bg))
        dlg.window?.setLayout(-1, -1)
        dlg.window?.statusBarColor = Pal.bg
        render()
        dlg.show()
    }

    private fun pickYear() {
        val ks = Tracker.yearKeys()
        val names = ks.map { "$it 年" }.toMutableList()
        names.add("全部时间")
        AlertDialog.Builder(act).setTitle("选择年份").setItems(names.toTypedArray()) { _, w ->
            key = if (w < ks.size) ks[w] else "ALL"
            render()
        }.show()
    }

    private fun tv(t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(act)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        return v
    }

    private fun section(title: String): LinearLayout {
        val c = LinearLayout(act)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(act.dp(28), act.dp(22), act.dp(28), act.dp(6))
        c.addView(tv(title, 16f, green, true))
        content.addView(c, LinearLayout.LayoutParams(-1, -2))
        return c
    }

    private fun rankRows(box: LinearLayout, items: List<Pair<String, String>>) {
        if (items.isEmpty()) {
            val e = tv("暂无数据", 14f, gray)
            e.setPadding(0, act.dp(10), 0, 0)
            box.addView(e)
            return
        }
        for ((i, p) in items.withIndex()) {
            val r = LinearLayout(act)
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(0, act.dp(10), 0, act.dp(2))
            r.addView(tv((i + 1).toString(), 18f, if (i < 3) green else gray, true), LinearLayout.LayoutParams(act.dp(30), -2))
            val name = tv(p.first, 15f, ink)
            name.maxLines = 1
            name.ellipsize = android.text.TextUtils.TruncateAt.END
            r.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(tv(p.second, 13f, gray))
            box.addView(r)
        }
    }

    private fun rankBy(y: Tracker.Year, pick: (Book) -> List<String>, n: Int): List<Pair<String, String>> {
        val m = HashMap<String, Long>()
        val ms = HashMap<String, Long>()
        // 分类排行里书和漫画一起算
        for ((id, a) in y.books.entries + y.comics.entries) {
            val b = Store.books.firstOrNull { it.id == id } ?: continue
            for (k in pick(b)) {
                if (k.isBlank()) continue
                m[k] = (m[k] ?: 0L) + a.ms + a.plays * 60000L
                ms[k] = (ms[k] ?: 0L) + a.ms
            }
        }
        return m.entries.sortedByDescending { it.value }.take(n).map { Pair(it.key, fmtDuration(ms[it.key] ?: 0L)) }
    }

    private fun render() {
        content.removeAllViews()
        content.setBackgroundColor(paper)
        yearTv.text = (if (key == "ALL") "全部时间" else "$key 年") + "  ▾"
        val y = Tracker.merged(key)
        val head = LinearLayout(act)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(act.dp(28), act.dp(36), act.dp(28), act.dp(8))
        head.addView(tv(if (key == "ALL") "我的阅读报告" else "$key 年度阅读报告", 26f, ink, true))
        head.addView(tv("听书与阅读的一年", 13f, gray).also { it.setPadding(0, act.dp(6), 0, 0) })
        content.addView(head)

        val grid = LinearLayout(act)
        grid.orientation = LinearLayout.VERTICAL
        grid.setPadding(act.dp(28), act.dp(14), act.dp(28), act.dp(6))
        fun big(a: String, an: String, b: String, bn: String) {
            val row = LinearLayout(act)
            row.setPadding(0, act.dp(12), 0, act.dp(12))
            fun cell(v: String, name: String) {
                val c = LinearLayout(act)
                c.orientation = LinearLayout.VERTICAL
                c.addView(tv(v, 24f, ink, true))
                c.addView(tv(name, 12f, gray).also { it.setPadding(0, act.dp(2), 0, 0) })
                row.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
            }
            cell(a, an)
            cell(b, bn)
            grid.addView(row)
        }
        big(String.format(Locale.US, "%.2f 万字", y.chars / 10000.0), "阅读字数", fmtDuration(y.listenMs), "听书时长")
        big(fmtDuration(y.readMs), "看书时长", y.books.count { it.value.plays > 0 || it.value.ms > 0 }.toString() + " 本", "读过的书")
        big(fmtDuration(y.comics.values.sumOf { it.ms }), "看漫画时长", y.comics.size.toString() + " 本", "看过的漫画")
        content.addView(grid)

        rankRows(section("最爱 CP · 前三"), rankBy(y, { listOf(it.cp) }, 3))
        rankRows(section("最爱原作 · 前三"), rankBy(y, { listOf(it.extra[BookInfo.WORK] ?: "") }, 3))
        fun most(m: Map<String, Tracker.Agg>): List<Pair<String, String>> = m.entries.mapNotNull { e ->
            val b = Store.books.firstOrNull { it.id == e.key } ?: return@mapNotNull null
            Triple(b.title, e.value.plays, e.value.ms)
        }.sortedWith(compareByDescending<Triple<String, Int, Long>> { it.second }.thenByDescending { it.third }).take(10)
            .map { Pair(it.first, it.second.toString() + " 次") }
        rankRows(section("阅读次数最多的书籍 · 前十"), most(y.books))
        rankRows(section("阅读次数最多的漫画 · 前十"), most(y.comics))
        rankRows(section("最爱标签 · 前三"), rankBy(y, { it.tags }, 3))
        rankRows(section("最爱作者 · 前三"), rankBy(y, { listOf(it.author) }, 3))
        val lists = y.lists.entries.mapNotNull { e ->
            val p = Store.playlists.firstOrNull { it.id == e.key } ?: return@mapNotNull null
            Triple(p.name, e.value.plays, e.value.ms)
        }
        rankRows(section("最爱书单 · 前三"), lists.sortedByDescending { it.third }.take(3).map { Pair(it.first, fmtDuration(it.third)) })
        rankRows(section("书单播放次数 · 前三"), lists.sortedByDescending { it.second }.take(3).map { Pair(it.first, it.second.toString() + " 次") })

        val foot = LinearLayout(act)
        foot.gravity = Gravity.CENTER
        foot.setPadding(0, act.dp(40), 0, act.dp(36))
        val lg = ImageView(act)
        lg.setImageResource(R.drawable.ic_ball)
        foot.addView(lg, LinearLayout.LayoutParams(act.dp(32), act.dp(32)))
        val ft = tv("书叶集", 20f, green, true)
        ft.letterSpacing = 0.08f
        ft.setPadding(act.dp(10), 0, 0, 0)
        foot.addView(ft)
        content.addView(foot, LinearLayout.LayoutParams(-1, -2))
    }

    private fun capture(): Bitmap? {
        val w = content.width
        val h = content.height
        if (w <= 0 || h <= 0) return null
        val scale = if (h * 2 > 7000) 1.5f else 2f
        val bmp = Bitmap.createBitmap((w * scale).toInt(), (h * scale).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        content.draw(c)
        return bmp
    }

    private fun saveImage() {
        val bmp = capture() ?: return
        val ok = ShareCard.saveToGallery(act, bmp, "书叶集-" + (if (key == "ALL") "报告" else key) + "-" + System.currentTimeMillis() / 1000)
        Toast.makeText(act, if (ok) "长图已保存到相册(Pictures/书叶集)" else "保存失败,请用「分享」再保存", Toast.LENGTH_LONG).show()
    }

    private fun shareImage() {
        val bmp = capture() ?: return
        ShareCard.share(act, bmp, "report-" + key, true)
    }
}
