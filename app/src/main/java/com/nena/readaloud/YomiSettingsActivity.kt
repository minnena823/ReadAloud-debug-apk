package com.nena.readaloud

import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class YomiSettingsActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView

    private var models: List<AnkiModel> = emptyList()
    private var decks: List<String> = emptyList()
    private var ankiError = ""

    private val pick = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importAll(uris)
    }

    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) Toast.makeText(this, "没有授权,可以在系统的应用权限里打开", Toast.LENGTH_LONG).show()
        loadAnki()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)
        setBars(Pal.bg, !Prefs.night)
        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        val back = tv("‹", 30f, Pal.text)
        back.gravity = Gravity.CENTER
        back.setOnClickListener { finish() }
        bar.addView(back, LinearLayout.LayoutParams(dp(52), dp(52)))
        bar.addView(tv("Yomitan 查词设置", 18f, Pal.text))
        root.addView(bar)
        scroll = ScrollView(this)
        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(20), dp(4), dp(20), dp(32))
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        loadAnki()
    }

    private fun loadAnki() {
        render()
        Thread {
            var error = YomiAnki.problem(this)
            var m: List<AnkiModel> = emptyList()
            var d: List<String> = emptyList()
            if (error.isEmpty()) {
                try {
                    m = YomiAnki.models(this)
                    d = YomiAnki.decks(this).keys.sorted()
                    if (m.isEmpty()) error = "读不到模板:请打开一次 AnkiDroid,并在它的「设置 → 高级」里确认 API 已启用"
                } catch (e: Exception) {
                    error = "连接 AnkiDroid 失败:" + (e.message ?: e.javaClass.simpleName)
                }
            }
            runOnUiThread {
                ankiError = error
                models = m
                decks = d
                render()
            }
        }.start()
    }

    private fun tv(t: String, size: Float, color: Int): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun section(t: String) {
        val v = tv(t, 13f, Pal.accent)
        v.setPadding(0, dp(22), 0, dp(6))
        body.addView(v)
    }

    private fun note(t: String) {
        val v = tv(t, 12f, Pal.sub)
        v.setPadding(0, 0, 0, dp(6))
        body.addView(v)
    }

    private fun row(label: String, value: String?, click: () -> Unit) {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(13), 0, dp(13))
        r.addView(tv(label, 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        if (value != null) {
            val v = tv(value, 14f, Pal.sub)
            v.gravity = Gravity.END
            r.addView(v, LinearLayout.LayoutParams(0, -2, 2f))
        }
        r.setOnClickListener { click() }
        body.addView(r)
    }

    private fun switchRow(label: String, on: Boolean, change: (Boolean) -> Unit) {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(8), 0, dp(8))
        r.addView(tv(label, 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        val sw = SwitchCompat(this)
        sw.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
        sw.isChecked = on
        sw.setOnCheckedChangeListener { b, v -> if (b.isPressed) change(v) }
        r.addView(sw)
        body.addView(r)
    }

    private fun smallButton(t: String, click: () -> Unit): TextView {
        val b = tv(t, 15f, Pal.text)
        b.gravity = Gravity.CENTER
        b.background = Pal.round(Pal.card, dp(14).toFloat())
        b.setOnClickListener { click() }
        return b
    }

    private fun stepper(name: String, value: () -> String, change: (Int) -> Unit) {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(8), 0, dp(8))
        r.addView(tv(name, 15f, Pal.text), LinearLayout.LayoutParams(0, -2, 1f))
        val v = tv(value(), 15f, Pal.text)
        v.gravity = Gravity.CENTER
        r.addView(smallButton("−") { change(-1); v.text = value() }, LinearLayout.LayoutParams(dp(40), dp(34)))
        r.addView(v, LinearLayout.LayoutParams(dp(60), -2))
        r.addView(smallButton("+") { change(1); v.text = value() }, LinearLayout.LayoutParams(dp(40), dp(34)))
        body.addView(r)
    }

    private fun render() {
        val y = scroll.scrollY
        body.removeAllViews()
        dictSection()
        popupSection()
        ankiSection()
        audioSection()
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun dictSection() {
        section("词典")
        val list = Yomi.dicts(this)
        if (list.isEmpty()) note("还没有词典。点下面导入 Yomitan 格式的 zip 文件(释义、词频、音调都可以,可一次多选)。")
        else note("按从上到下的顺序显示。点词典名可删除。")
        list.forEachIndexed { i, d ->
            val r = LinearLayout(this)
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(0, dp(8), 0, dp(8))
            val name = LinearLayout(this)
            name.orientation = LinearLayout.VERTICAL
            name.addView(tv(d.title, 15f, Pal.text))
            name.addView(tv(d.typeName(), 12f, Pal.sub))
            name.setOnClickListener {
                AlertDialog.Builder(this).setTitle("删除词典").setMessage("删除「" + d.title + "」?原来的 zip 文件不受影响。")
                    .setPositiveButton("删除") { _, _ ->
                        Yomi.delete(this, d)
                        render()
                    }
                    .setNegativeButton("取消", null).show()
            }
            r.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            fun move(to: Int) {
                if (to !in list.indices) return
                val l = ArrayList(list)
                l.add(to, l.removeAt(i))
                Yomi.saveDicts(this, l)
                render()
            }
            val lp = LinearLayout.LayoutParams(dp(34), dp(32))
            lp.leftMargin = dp(6)
            r.addView(smallButton("↑") { move(i - 1) }, lp)
            r.addView(smallButton("↓") { move(i + 1) }, LinearLayout.LayoutParams(lp))
            val sw = SwitchCompat(this)
            sw.thumbTintList = android.content.res.ColorStateList.valueOf(Pal.accent)
            sw.isChecked = d.on
            sw.setOnCheckedChangeListener { b, v ->
                if (b.isPressed) {
                    d.on = v
                    Yomi.saveDicts(this, list)
                }
            }
            r.addView(sw, LinearLayout.LayoutParams(-2, -2).also { it.leftMargin = dp(6) })
            body.addView(r)
        }
        row("导入词典", "›") { pick.launch(arrayOf("*/*")) }
    }

    private fun importAll(uris: List<Uri>) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.setPadding(dp(24), dp(16), dp(24), dp(16))
        box.addView(ProgressBar(this))
        val msg = tv("正在导入…大词典可能需要一两分钟,请不要离开", 14f, Pal.sub)
        msg.setPadding(0, dp(10), 0, 0)
        box.addView(msg)
        val dlg = AlertDialog.Builder(this).setView(box).setCancelable(false).show()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = applicationContext
        Thread {
            val results = ArrayList<String>()
            uris.forEachIndexed { i, u ->
                runOnUiThread { msg.text = "正在导入第 " + (i + 1) + " / " + uris.size + " 个…请不要离开" }
                results.add(Yomi.importZip(app, u))
            }
            runOnUiThread {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (isFinishing || isDestroyed) return@runOnUiThread
                dlg.dismiss()
                AlertDialog.Builder(this).setTitle("导入结果").setMessage(results.joinToString("\n\n"))
                    .setPositiveButton("好", null).show()
                render()
            }
        }.start()
    }

    private fun popupSection() {
        section("查词弹窗")
        stepper("弹窗高度(占屏幕)", { Yomi.heightPct(this).toString() + "%" }) { Yomi.setHeightPct(this, Yomi.heightPct(this) + it * 4) }
        stepper("字号", { Yomi.fontPct(this).toString() + "%" }) { Yomi.setFontPct(this, Yomi.fontPct(this) + it * 10) }
        stepper("最多结果数", { Yomi.maxResults(this).toString() }) { Yomi.setMaxResults(this, Yomi.maxResults(this) + it) }
        stepper("扫描长度(字)", { Yomi.scanLength(this).toString() }) { Yomi.setScanLength(this, Yomi.scanLength(this) + it * 2) }
        note("弹窗颜色跟随当前阅读背景和夜间模式。")
    }

    private fun choose(title: String, items: List<String>, current: String, extra: String?, onExtra: () -> Unit, onPick: (String) -> Unit) {
        val b = AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), items.indexOf(current)) { d, w ->
                onPick(items[w])
                d.dismiss()
                render()
            }
            .setNegativeButton("取消", null)
        if (extra != null) b.setNeutralButton(extra) { _, _ -> onExtra() }
        b.show()
    }

    private fun input(title: String, value: String, hint: String, ok: (String) -> Unit) {
        Dialogs.input(this, title, value, hint) {
            ok(it.trim())
            render()
        }
    }

    private fun deckRow(label: String, key: String, current: String) {
        row(label, current) {
            val manual = { input("牌组名称", current, "没有的话,加卡时会自动新建") { if (it.isNotEmpty()) YomiAnki.put(this, key, it) } }
            if (decks.isEmpty()) manual()
            else choose(label, decks, current, "手动输入", manual) { YomiAnki.put(this, key, it) }
        }
    }

    private fun ankiSection() {
        section("Anki 制卡(直接写入 AnkiDroid)")
        if (ankiError.isNotEmpty()) {
            note(ankiError)
            if (YomiAnki.installed(this) && !YomiAnki.granted(this)) row("授权访问 AnkiDroid", "›") { ask.launch(YomiAnki.PERMISSION) }
        }
        deckRow("单词牌组(大 +)", "deck_word", YomiAnki.wordDeck(this))
        deckRow("注音牌组(小 +)", "deck_kana", YomiAnki.kanaDeck(this))
        val name = YomiAnki.modelName(this)
        val model = YomiAnki.findModel(models, name)
        row("模板(笔记类型)", if (models.isNotEmpty() && model == null) "$name(未找到)" else name) {
            if (models.isEmpty()) Toast.makeText(this, ankiError.ifEmpty { "正在读取…" }, Toast.LENGTH_SHORT).show()
            else choose("模板", models.map { it.name }.sorted(), model?.name ?: "", null, {}) { YomiAnki.put(this, "model", it) }
        }
        if (model != null) {
            note("字段对应(点一行可改):")
            val map = YomiAnki.mapping(this, model)
            for ((field, template) in map) row(field, template.ifEmpty { "(空)" }) { editField(model.name, field, template) }
        } else if (name == YomiAnki.DEFAULT_MODEL) {
            note("授权后这里会显示字段对应。默认:kanji=单词,sound2=音调图,meaning=释义,jpdb / bccwj / cc100=词频,sound=发音,hiragana 留空。")
        }
        row("标签", YomiAnki.tags(this).ifEmpty { "(无)" }) {
            input("标签(空格分隔)", YomiAnki.tags(this), "书叶集") { YomiAnki.put(this, "tags", it) }
        }
        switchRow("允许重复添加", YomiAnki.allowDup(this)) { YomiAnki.setAllowDup(this, it) }
    }

    private fun editField(model: String, field: String, template: String) {
        val markers = listOf(
            "" to "留空",
            "{expression}" to "单词(注音卡为读音)",
            "{reading}" to "读音",
            "{furigana-plain}" to "单词[读音]",
            "{glossary}" to "全部释义",
            "{glossary-first}" to "第一条释义",
            "{pitch-accent-graphs-jj}" to "音调图",
            "{pitch-accent-positions}" to "音调数字",
            "{single-frequency-number-jpdbv2}" to "JPDB 词频",
            "{single-frequency-number-bccwj}" to "BCCWJ 词频",
            "{single-frequency-number-cc100}" to "CC100 词频",
            "{frequencies}" to "全部词频",
            "{audio}" to "发音",
            "{sentence}" to "所在句子",
            "{book-title}" to "书名"
        )
        AlertDialog.Builder(this).setTitle(field)
            .setItems(markers.map { it.second }.toTypedArray()) { _, w ->
                YomiAnki.setMapping(this, model, field, markers[w].first)
                render()
            }
            .setNeutralButton("自己输入") { _, _ ->
                input(field, template, "例如 {sentence} 或 {expression}({reading})") { YomiAnki.setMapping(this, model, field, it) }
            }
            .setNegativeButton("取消", null).show()
    }

    private fun audioSection() {
        section("发音(在线,需要联网)")
        switchRow("JapanesePod101", YomiAudio.useJpod(this)) { YomiAudio.set(this, "audio_jpod", it) }
        switchRow("Jisho(前一个没有时使用)", YomiAudio.useJisho(this)) { YomiAudio.set(this, "audio_jisho", it) }
        switchRow("查词时自动播放", YomiAudio.autoPlay(this)) { YomiAudio.set(this, "audio_auto", it) }
    }
}
