package com.nena.readaloud

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.Executors

/**
 * 阅读页里的查词面板。不用对话框,这样原来的划线菜单照常出现。
 * onWord:当前查的词变了(用来在正文里高亮),null 表示不高亮。
 */
class YomiPopup(
    private val act: AppCompatActivity,
    private val root: FrameLayout,
    private val bookTitle: String,
    private val onWord: (YomiWord?) -> Unit
) {
    private val io = Executors.newSingleThreadExecutor()
    private var card: FrameLayout? = null
    private var web: WebView? = null
    private var ready = false
    private var pending: String? = null
    private var generation = 0

    private var para = ""
    private var words: List<YomiWord> = emptyList()
    private var active = 0
    private var selected = ""
    private var sentence = ""

    val showing: Boolean get() = card?.visibility == View.VISIBLE

    /** 查划线位置上的词。atTop:面板放在屏幕上半部(划线在下半部时) */
    fun lookup(paraText: String, a: Int, b: Int, atTop: Boolean) {
        val gen = ++generation
        para = paraText
        selected = paraText.substring(a.coerceIn(0, paraText.length), b.coerceIn(0, paraText.length))
        sentence = Yomi.sentence(paraText, a)
        place(atTop)
        io.execute {
            try {
                if (!Yomi.ensureLoaded(act)) {
                    post(gen) { words = emptyList(); send(emptyList(), JSONArray(), "还没有可用的词典。点右上角的设置按钮导入 Yomitan 词典。") }
                    return@execute
                }
                val found = Yomi.scan(act, paraText, a, b)
                val main = found.indexOfFirst { a >= it.start && a < it.start + it.len }.coerceAtLeast(0)
                val entries = if (found.isEmpty()) JSONArray() else entriesAt(paraText, found[main])
                post(gen) {
                    words = found
                    active = main
                    onWord(found.getOrNull(main))
                    send(found.map { paraText.substring(it.start, it.start + it.len) }, entries, null)
                }
            } catch (e: Throwable) {
                post(gen) { words = emptyList(); send(emptyList(), JSONArray(), "查词出错:" + (e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    private fun entriesAt(text: String, w: YomiWord) =
        Yomi.entries(act, text.substring(w.start, minOf(text.length, w.start + w.len)))

    private fun post(gen: Int, f: () -> Unit) {
        act.runOnUiThread { if (gen == generation && showing) f() }
    }

    private fun color(c: Int) = String.format("#%06x", c and 0xFFFFFF)

    private fun send(tabs: List<String>, entries: JSONArray, message: String?) {
        val th = Themes.cur()
        val d = JSONObject()
            .put("tabs", JSONArray(tabs))
            .put("active", active)
            .put("selected", selected)
            .put("entries", entries)
            .put("styles", if (entries.length() > 0) Yomi.styles() else JSONObject())
            .put("bg", color(th.bg))
            .put("fg", color(th.fg))
            .put("accent", color(Pal.accent))
            .put("scale", Yomi.fontPct(act) / 100.0)
        if (message != null) d.put("message", message)
        val js = "render(" + d.toString() + ")"
        if (ready) web?.evaluateJavascript(js, null) else pending = js
        if (entries.length() > 0 && YomiAudio.autoPlay(act)) {
            val e = entries.getJSONObject(0)
            play(e.getString("expression"), e.optString("reading").ifEmpty { e.getString("expression") })
        }
    }

    private fun place(atTop: Boolean) {
        val c = card ?: create()
        val th = Themes.cur()
        val g = GradientDrawable()
        g.setColor(th.bg)
        g.cornerRadius = act.dp(14).toFloat()
        g.setStroke(act.dp(1), (th.fg and 0x00FFFFFF) or 0x40000000)
        c.background = g
        val h = (root.height.takeIf { it > 0 } ?: act.resources.displayMetrics.heightPixels) * Yomi.heightPct(act) / 100
        val lp = FrameLayout.LayoutParams(-1, h, if (atTop) Gravity.TOP else Gravity.BOTTOM)
        val inset = root.rootWindowInsets
        @Suppress("DEPRECATION")
        val top = inset?.systemWindowInsetTop ?: 0
        @Suppress("DEPRECATION")
        val bottom = inset?.systemWindowInsetBottom ?: 0
        lp.setMargins(act.dp(8), top + act.dp(8), act.dp(8), bottom + act.dp(8))
        c.layoutParams = lp
        c.visibility = View.VISIBLE
        c.bringToFront()
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun create(): FrameLayout {
        val c = FrameLayout(act)
        c.elevation = act.dp(12).toFloat()
        c.setPadding(act.dp(2), act.dp(6), act.dp(2), act.dp(6))
        c.isClickable = true
        val w = WebView(act)
        w.setBackgroundColor(0)
        w.settings.javaScriptEnabled = true
        w.settings.allowFileAccess = false
        w.settings.allowContentAccess = false
        // 字号由面板自己控制,不跟随系统放大两次
        w.settings.textZoom = 100
        w.addJavascriptInterface(Host(), "Host")
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val u = request.url
                if (u.host == "yomi.local") {
                    if (u.path == "/popup.html") {
                        return WebResourceResponse("text/html", "utf-8", act.assets.open("yomi/popup.html"))
                    }
                    if (u.path == "/media") {
                        val p = u.getQueryParameter("p") ?: ""
                        val data = Yomi.media(u.getQueryParameter("d") ?: "", p)
                        if (data != null) return WebResourceResponse(mime(p), null, ByteArrayInputStream(data))
                    }
                }
                // 面板里的其他网络请求一律不放行
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
        }
        c.addView(w, FrameLayout.LayoutParams(-1, -1))
        root.addView(c)
        w.loadUrl("https://yomi.local/popup.html")
        card = c
        web = w
        return c
    }

    private fun mime(path: String) = when (path.substringAfterLast('.').lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "avif" -> "image/avif"
        "svg" -> "image/svg+xml"
        else -> "application/octet-stream"
    }

    fun dismiss() {
        if (!showing) return
        generation++
        hideKeyboard()
        card?.visibility = View.GONE
        YomiAudio.stop()
        onWord(null)
    }

    fun destroy() {
        generation++
        YomiAudio.stop()
        io.shutdown()
        web?.destroy()
        web = null
    }

    private fun hideKeyboard() {
        val w = web ?: return
        val im = act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
        im.hideSoftInputFromWindow(w.windowToken, 0)
        w.clearFocus()
    }

    private fun status(id: String, kind: String, msg: String) {
        act.runOnUiThread {
            web?.evaluateJavascript("status(" + JSONObject.quote(id) + "," + JSONObject.quote(kind) + "," + JSONObject.quote(msg) + ")", null)
        }
    }

    private fun play(term: String, reading: String) {
        if (io.isShutdown) return
        io.execute {
            val f = YomiAudio.fetch(act, term, reading)
            act.runOnUiThread {
                if (!showing) return@runOnUiThread
                if (f != null) YomiAudio.play(f) else status("", "", "没有找到这个词的发音,或网络不通")
            }
        }
    }

    private fun add(note: JSONObject) {
        val id = note.optString("id")
        try {
            val problem = YomiAnki.problem(act)
            if (problem.isNotEmpty()) {
                if (YomiAnki.installed(act)) {
                    act.runOnUiThread { ActivityCompat.requestPermissions(act, arrayOf(YomiAnki.PERMISSION), 7711) }
                    status(id, "fail", "请允许访问 AnkiDroid,然后再点一次")
                } else status(id, "fail", problem)
                return
            }
            val kana = note.getBoolean("kana")
            val model = YomiAnki.findModel(YomiAnki.models(act), YomiAnki.modelName(act))
            if (model == null) {
                status(id, "fail", "AnkiDroid 里没有模板「" + YomiAnki.modelName(act) + "」,请在查词设置里选择")
                return
            }
            val mapping = YomiAnki.mapping(act, model)
            val values = HashMap<String, String>()
            val v = note.getJSONObject("values")
            for (k in v.keys()) values[k] = v.optString(k)
            values["sentence"] = sentence
            values["book-title"] = bookTitle
            val freqs = note.getJSONObject("freqs")
            val first = YomiAnki.render(mapping[model.fields[0]] ?: "", values, freqs)
            if (first.isEmpty()) {
                status(id, "fail", "模板第一个字段是空的,请检查字段对应")
                return
            }
            if (!note.optBoolean("force") && !YomiAnki.allowDup(act) && YomiAnki.isDuplicate(act, model, first)) {
                status(id, "dup", "Anki 里已经有这个词,再点一次仍然添加")
                return
            }
            var noAudio = false
            if (mapping.values.any { it.contains("{audio}") }) {
                val term = note.getString("term")
                val reading = note.getString("termReading")
                val f = YomiAudio.fetch(act, term, reading)
                val name = if (f == null) null else YomiAnki.addMedia(act, f, f.nameWithoutExtension)
                values["audio"] = if (name == null) "" else "[sound:$name]"
                noAudio = name == null
            }
            val fields = ArrayList(model.fields.map { YomiAnki.render(mapping[it] ?: "", values, freqs) })
            addImages(note.getJSONArray("media"), fields)
            val deck = if (kana) YomiAnki.kanaDeck(act) else YomiAnki.wordDeck(act)
            if (YomiAnki.addNote(act, model, deck, fields)) {
                status(id, "done", "已添加到「" + deck + "」" + if (noAudio) "(没有找到发音)" else "")
            } else status(id, "fail", "AnkiDroid 没有接受这张卡片")
        } catch (e: SecurityException) {
            status(id, "fail", "AnkiDroid 拒绝访问:请在 AnkiDroid「设置 → 高级」里打开 API,并重新授权")
        } catch (e: Throwable) {
            status(id, "fail", "添加失败:" + (e.message ?: e.javaClass.simpleName))
        }
    }

    /** 释义里的图片:实际被字段用到的才导入 Anki 媒体库 */
    private fun addImages(media: JSONArray, fields: ArrayList<String>) {
        val dir = File(act.cacheDir, "yomi").apply { mkdirs() }
        for (i in 0 until media.length()) {
            val m = media.getJSONObject(i)
            val ph = m.getString("ph")
            if (fields.none { it.contains(ph) }) continue
            val path = m.getString("path")
            var name = ""
            val data = Yomi.media(m.getString("dict"), path)
            if (data != null) {
                val f = File(dir, "yomi_img_" + Integer.toHexString((m.getString("dict") + path).hashCode()) + "." + path.substringAfterLast('.'))
                f.writeBytes(data)
                name = YomiAnki.addMedia(act, f, f.nameWithoutExtension) ?: ""
            }
            for (j in fields.indices) fields[j] = fields[j].replace(ph, name)
        }
    }

    private inner class Host {
        @JavascriptInterface
        fun ready() {
            act.runOnUiThread {
                ready = true
                pending?.let { web?.evaluateJavascript(it, null) }
                pending = null
            }
        }

        @JavascriptInterface
        fun close() {
            act.runOnUiThread { dismiss() }
        }

        @JavascriptInterface
        fun settings() {
            act.runOnUiThread {
                dismiss()
                act.startActivity(Intent(act, YomiSettingsActivity::class.java))
            }
        }

        @JavascriptInterface
        fun focus() {
            act.runOnUiThread {
                // 输入时挪到上方,免得被键盘挡住
                val c = card ?: return@runOnUiThread
                val lp = c.layoutParams as FrameLayout.LayoutParams
                lp.gravity = Gravity.TOP
                c.layoutParams = lp
                web?.requestFocus()
                val im = act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
                web?.postDelayed({ im.showSoftInput(web, 0) }, 150)
            }
        }

        @JavascriptInterface
        fun tab(i: Int) {
            act.runOnUiThread {
                val w = words.getOrNull(i) ?: return@runOnUiThread
                val gen = ++generation
                val text = para
                val tabs = words.map { text.substring(it.start, it.start + it.len) }
                io.execute {
                    val e = entriesAt(text, w)
                    post(gen) {
                        active = i
                        onWord(w)
                        send(tabs, e, null)
                    }
                }
            }
        }

        /** 手动改词后重新查 */
        @JavascriptInterface
        fun search(text: String) {
            act.runOnUiThread {
                hideKeyboard()
                val gen = ++generation
                io.execute {
                    val e = if (Yomi.ensureLoaded(act)) Yomi.entries(act, text) else JSONArray()
                    post(gen) {
                        words = emptyList()
                        active = 0
                        onWord(null)
                        send(listOf(text), e, null)
                    }
                }
            }
        }

        @JavascriptInterface
        fun play(term: String, reading: String) {
            this@YomiPopup.play(term, reading)
        }

        @JavascriptInterface
        fun add(json: String) {
            if (!io.isShutdown) io.execute { this@YomiPopup.add(JSONObject(json)) }
        }
    }
}
