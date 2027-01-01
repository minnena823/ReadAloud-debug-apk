package com.nena.readaloud

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class SettingsActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    private lateinit var root: LinearLayout
    private lateinit var titleTv: TextView
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private var page = "hub"
    private var fitOpen = false
    private var entry = "hub"

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        entry = intent.getStringExtra("page") ?: "hub"
        page = entry
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        val back = TextView(this)
        back.text = "‹"
        back.textSize = 30f
        back.gravity = Gravity.CENTER
        back.setOnClickListener { goBack() }
        bar.addView(back, LinearLayout.LayoutParams(dp(52), dp(52)))
        titleTv = TextView(this)
        titleTv.textSize = 18f
        bar.addView(titleTv)
        root.addView(bar)
        scroll = ScrollView(this)
        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(20), dp(4), dp(20), dp(24))
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goBack()
            }
        })
        render()
    }

    private fun goBack() {
        if (page == "lockcover") {
            page = "view"
            render()
            return
        }
        if (page != entry) {
            page = entry
            render()
        } else {
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun tv(t: String, size: Float, color: Int): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun row(label: String, value: String?, click: () -> Unit): LinearLayout {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(16), 0, dp(16))
        r.addView(tv(label, 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        if (value != null) r.addView(tv(value, 14f, Pal.sub))
        r.setOnClickListener { click() }
        return r
    }

    private fun switchRow(label: String, on: Boolean, change: (Boolean) -> Unit): LinearLayout {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(10), 0, dp(10))
        r.addView(tv(label, 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        val sw = SwitchCompat(this)
        sw.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sw.isChecked = on
        sw.setOnCheckedChangeListener { b, v -> if (b.isPressed) change(v) }
        r.addView(sw)
        return r
    }

    private fun pill(t: String, on: Boolean, click: () -> Unit): TextView {
        val v = tv(t, 13f, if (on) 0xFFFFFFFF.toInt() else Pal.text)
        v.gravity = Gravity.CENTER
        v.setPadding(dp(14), dp(7), dp(14), dp(7))
        v.background = Pal.round(if (on) Pal.accent else Pal.card, dp(16).toFloat())
        v.setOnClickListener { click() }
        return v
    }

    private fun stepper(name: String, value: () -> String, minus: () -> Unit, plus: () -> Unit): LinearLayout {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(10), 0, dp(10))
        r.addView(tv(name, 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        val v = tv(value(), 15f, Pal.text)
        v.gravity = Gravity.CENTER
        fun btn(t: String, f: () -> Unit): TextView {
            val b = tv(t, 18f, Pal.text)
            b.gravity = Gravity.CENTER
            b.background = Pal.round(Pal.card, dp(16).toFloat())
            b.setOnClickListener {
                f()
                v.text = value()
            }
            return b
        }
        r.addView(btn("−", minus), LinearLayout.LayoutParams(dp(40), dp(36)))
        r.addView(v, LinearLayout.LayoutParams(dp(56), -2))
        r.addView(btn("+", plus), LinearLayout.LayoutParams(dp(40), dp(36)))
        return r
    }

    private fun render() {
        root.setBackgroundColor(Pal.bg)
        setBars(Pal.bg, !Prefs.night)
        titleTv.setTextColor(Pal.text)
        (root.getChildAt(0) as LinearLayout).getChildAt(0).let { (it as TextView).setTextColor(Pal.text) }
        body.removeAllViews()
        when (page) {
            "read" -> readPage()
            "listen" -> listenPage()
            "view" -> viewPage()
            "lockcover" -> lockCoverPage()
            "errors" -> errorsPage()
            else -> hubPage()
        }
    }

    private fun hubPage() {
        titleTv.text = "设置"
        body.addView(row("阅读设置", "›") {
            page = "read"
            render()
        })
        body.addView(row("朗读设置", "›") {
            page = "listen"
            render()
        })
        body.addView(row("消息通知设置", "›") { SettingsHub.openNotificationSettings(this) })
        body.addView(switchRow("Yomitan 查词(划词时弹出词典)", Yomi.enabled(this)) { on ->
            Yomi.setEnabled(this, on)
            if (on && Yomi.dicts(this).isEmpty()) startActivity(Intent(this, YomiSettingsActivity::class.java))
        })
        body.addView(row("Yomitan 查词设置", "›") { startActivity(Intent(this, YomiSettingsActivity::class.java)) })
        body.addView(switchRow("锁屏模式开启", SettingsHub.lockMode(this)) { on ->
            if (on && !Settings.canDrawOverlays(this)) {
                AlertDialog.Builder(this).setTitle("需要悬浮窗权限")
                    .setMessage("锁屏模式要在关屏后弹出控制页,需要「显示在其他应用上层」权限。")
                    .setPositiveButton("去开启") { _, _ ->
                        try {
                            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                        } catch (e: Exception) {
                        }
                    }
                    .setNegativeButton("取消", null).show()
                render()
            } else {
                SettingsHub.setLockMode(this, on)
                Toast.makeText(this, if (on) "已开启:朗读时关屏,锁屏上会出现播放控制页" else "已关闭", Toast.LENGTH_LONG).show()
            }
        })
        body.addView(row("测试锁屏控制页", "›") {
            startActivity(Intent(this, LockActivity::class.java))
        })
        body.addView(tv("若关屏后锁屏页不出现:请在手机「设置 → 应用 → 书叶集 → 权限」里打开「后台弹出界面」「锁屏显示」「悬浮窗」。点上面的测试能确认控制页本身是否正常。", 12f, Pal.sub).also { it.setPadding(0, 0, 0, dp(8)) })
        body.addView(row("隐私设置(存储、相机等权限)", "›") { SettingsHub.openAppDetails(this) })

    }

    private fun viewPage() {
        titleTv.text = "视图设置"
        body.addView(switchRow("书架使用网格视图", Prefs.view == 0) { on -> Prefs.view = if (on) 0 else 1 })
        body.addView(switchRow("通知栏显示作者", SettingsHub.notifAuthor(this)) { on -> SettingsHub.setNotifAuthor(this, on) })
        body.addView(switchRow("通知栏显示播放按键", SettingsHub.notifBar(this)) { on ->
            SettingsHub.setNotifBar(this, on)
            SpeakService.instance?.let { startService(Intent(this, SpeakService::class.java).setAction("fav_refresh")) }
        })
        body.addView(switchRow("适配墨水屏", SettingsHub.eink(this)) { on -> SettingsHub.setEink(this, on) })
        body.addView(tv("开启后,朗读中的句子改用下划线标出,想法改为双线,翻章不再有滑动动画,自动翻页改为整页翻动。", 12f, Pal.sub).also { it.setPadding(0, 0, dp(60), dp(8)) })
        body.addView(row("锁屏封面", "›") {
            page = "lockcover"
            render()
        })
    }

    private fun lockCoverPage() {
        titleTv.text = "锁屏封面"
        val shapes = arrayOf("唱片圆框", "圆形封面", "圆角方框", "直角方框")
        body.addView(row("封面形状", shapes[SettingsHub.lockShape(this).coerceIn(0, 3)]) {
            AlertDialog.Builder(this).setTitle("封面形状").setSingleChoiceItems(shapes, SettingsHub.lockShape(this)) { d, w ->
                SettingsHub.setLockShape(this, w)
                d.dismiss()
                render()
            }.show()
        })
        body.addView(switchRow("封面转动(仅圆形)", SettingsHub.lockSpin(this)) { on -> SettingsHub.setLockSpin(this, on) })
        body.addView(switchRow("显示封面图", SettingsHub.lockCover(this)) { on -> SettingsHub.setLockCover(this, on) })
    }

    private fun readPage() {
        titleTv.text = "阅读设置"
        body.addView(stepper("字号", { Prefs.font.toString() }, {
            Prefs.font = (Prefs.font - 1).coerceAtLeast(12)
        }, {
            Prefs.font = (Prefs.font + 1).coerceAtMost(48)
        }))
        body.addView(stepper("行距", { String.format("%.1f", Prefs.lineSp) }, {
            Prefs.lineSp = (Prefs.lineSp - 0.1f).coerceAtLeast(1.0f)
        }, {
            Prefs.lineSp = (Prefs.lineSp + 0.1f).coerceAtMost(2.6f)
        }))
        body.addView(row("更多间距", "›") { SettingsUi.spacing(this, { render() }) })
        val bg = LinearLayout(this)
        bg.gravity = Gravity.CENTER_VERTICAL
        bg.setPadding(0, dp(14), 0, dp(14))
        bg.addView(tv("背景", 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        val cur = if (Prefs.night) 5 else Prefs.theme.coerceIn(0, 4)
        for ((i, th) in Themes.list.withIndex()) {
            val v = View(this)
            val g = GradientDrawable()
            g.shape = GradientDrawable.OVAL
            g.setColor(th.bg)
            g.setStroke(dp(if (i == cur) 2 else 1), if (i == cur) Pal.accent else 0xFFBDBDBD.toInt())
            v.background = g
            val lp = LinearLayout.LayoutParams(dp(30), dp(30))
            lp.leftMargin = dp(10)
            v.setOnClickListener {
                if (i == 5) {
                    Prefs.night = true
                } else {
                    Prefs.night = false
                    Prefs.theme = i
                }
                render()
            }
            bg.addView(v, lp)
        }
        body.addView(bg)
        val ft = LinearLayout(this)
        ft.gravity = Gravity.CENTER_VERTICAL
        ft.setPadding(0, dp(10), 0, dp(10))
        ft.addView(tv("字体", 15f, Pal.text))
        ft.addView(SettingsUi.fontGrid(this, {}, null), LinearLayout.LayoutParams(0, -2, 1f).also { it.leftMargin = dp(20) })
        body.addView(ft)
        body.addView(switchRow("段首缩进", Prefs.indent) { on -> Prefs.indent = on })
        body.addView(switchRow("显示文字样式", SettingsHub.textStyles(this)) { on -> SettingsHub.setTextStyles(this, on) })
        body.addView(tv("导入自定义字体请在阅读页内的设置面板里操作。", 12f, Pal.sub).also { it.setPadding(0, dp(12), 0, 0) })
        val modes = arrayOf("竖向连续", "左→右翻页", "右→左翻页")
        val zooms = intArrayOf(100, 125, 150, 200, 250, 300)
        val g = getSharedPreferences("comic", MODE_PRIVATE)
        body.addView(tv("漫画", 14f, Pal.accent).also { it.setPadding(0, dp(24), 0, dp(4)) })
        body.addView(row("通用阅读方式", modes[g.getInt("mode", 0).coerceIn(0, 2)]) {
            AlertDialog.Builder(this).setTitle("漫画通用阅读方式").setSingleChoiceItems(modes, g.getInt("mode", 0)) { d, w ->
                g.edit().putInt("mode", w).apply()
                d.dismiss()
                render()
            }.show()
        })
        body.addView(row("默认缩放比例", Math.round(g.getFloat("defZoom", 1f) * 100).toString() + "%") {
            val labels = zooms.map { "$it%" }.toTypedArray()
            AlertDialog.Builder(this).setTitle("漫画默认缩放比例").setItems(labels) { _, w ->
                g.edit().putFloat("defZoom", zooms[w] / 100f).apply()
                render()
            }.show()
        })
        val fitNames = arrayOf("原始大小", "布满整个窗口", "符合窗口大小", "符合窗口高度", "符合窗口宽度")
        val curFit = g.getInt("fit", 2).coerceIn(0, 4)
        body.addView(row("图片展示", fitNames[curFit] + (if (fitOpen) "  ▴" else "  ▾")) {
            fitOpen = !fitOpen
            render()
        })
        if (fitOpen) {
            for (i in fitNames.indices) {
                body.addView(row(fitNames[i], if (i == curFit) "✓" else null) {
                    g.edit().putInt("fit", i).apply()
                    fitOpen = false
                    render()
                }.also { it.setPadding(dp(20), dp(12), 0, dp(12)) })
            }
        }
        body.addView(tv("已单独设置过的漫画以它自己的设置为准。", 12f, Pal.sub).also { it.setPadding(0, dp(6), 0, 0) })
    }

    private fun bar(max: Int, prog: Int, change: (Int) -> Unit, done: () -> Unit): SeekBar {
        val sb = SeekBar(this)
        sb.max = max
        sb.progress = prog
        sb.progressTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sb.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(x: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) change(p)
            }

            override fun onStartTrackingTouch(x: SeekBar?) {}
            override fun onStopTrackingTouch(x: SeekBar?) {
                done()
            }
        })
        return sb
    }

    private fun listenPage() {
        titleTv.text = "朗读设置"
        val svc = SpeakService.instance
        val rl = tv("语速 " + String.format("%.1f", Prefs.rate) + "x", 14f, Pal.sub)
        rl.setPadding(0, dp(12), 0, 0)
        body.addView(rl)
        body.addView(bar(25, Math.round((Prefs.rate - 0.5f) * 10), { p ->
            Prefs.rate = 0.5f + p / 10f
            rl.text = "语速 " + String.format("%.1f", Prefs.rate) + "x"
        }, { svc?.applyParams() }))
        val pl = tv("语调(仅系统语音) " + String.format("%.2f", Prefs.pitch), 14f, Pal.sub)
        pl.setPadding(0, dp(14), 0, 0)
        body.addView(pl)
        body.addView(bar(30, Math.round((Prefs.pitch - 0.5f) / 0.05f), { p ->
            Prefs.pitch = 0.5f + p * 0.05f
            pl.text = "语调(仅系统语音) " + String.format("%.2f", Prefs.pitch)
        }, { svc?.applyParams() }))
        val lg = tv("朗读语言", 14f, Pal.sub)
        lg.setPadding(0, dp(18), 0, dp(8))
        body.addView(lg)
        for (start in 0 until minOf(5, Prefs.LANGS.size) step 5) {
            val line = LinearLayout(this)
            for (i in start until minOf(start + 5, minOf(5, Prefs.LANGS.size))) {
                val c = pill(Prefs.LANGS[i], Prefs.lang == i) {
                    if (Prefs.lang != i) {
                        Prefs.lang = i
                        svc?.applyLanguage()
                        svc?.applyParams()
                        render()
                    }
                }
                c.maxLines = 1
                line.addView(c, LinearLayout.LayoutParams(0, -2, 1f).also {
                    it.rightMargin = dp(8)
                    it.bottomMargin = dp(8)
                })
            }
            body.addView(line)
        }
        body.addView(VoicePick.pauseBlock(this, Pal.accent, Pal.text, Pal.sub, Pal.card))
        body.addView(VoicePick.build(this, Pal.accent, Pal.text, Pal.sub, Pal.card))
        body.addView(row("设置语音库", "›") { startActivity(Intent(this, VoiceActivity::class.java)) })
    }

    private fun errorsPage() {
        titleTv.text = "报错记录"
        val text = Voices.errorLog(this)
        val t = tv(if (text.isEmpty()) "暂无报错记录" else text, 13f, Pal.text)
        t.setTextIsSelectable(true)
        t.setLineSpacing(0f, 1.2f)
        t.setPadding(0, dp(8), 0, dp(12))
        body.addView(t)
        val r = LinearLayout(this)
        r.addView(pill("复制全部", false) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("voice_error", text))
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-2, -2).also { it.rightMargin = dp(12) })
        r.addView(pill("清除记录", false) {
            Voices.clearErrorLog(this)
            render()
        })
        body.addView(r)
    }
}
