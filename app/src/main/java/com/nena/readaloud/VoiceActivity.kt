package com.nena.readaloud

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.tabs.TabLayout

class VoiceActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(FontGuard.wrap(newBase))
    }

    private lateinit var box: LinearLayout
    private lateinit var root: LinearLayout
    private lateinit var titleBar: LinearLayout
    private lateinit var tabs: TabLayout
    private val ui = Handler(Looper.getMainLooper())
    private var pendingImport: VoiceModel? = null
    private val keys = listOf("zh", "ja", "en")
    private var cur = "zh"

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val m = pendingImport
        pendingImport = null
        if (uri != null && m != null) importLocal(m, uri)
    }

    private val langNames = mapOf("zh" to "中文", "ja" to "日语", "en" to "英文")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        titleBar = LinearLayout(this)
        titleBar.orientation = LinearLayout.HORIZONTAL
        titleBar.gravity = Gravity.CENTER_VERTICAL
        titleBar.setPadding(dp(8), dp(12), dp(16), dp(4))
        val back = icon(R.drawable.ic_back, Pal.text, 44)
        back.setPadding(dp(10), dp(10), dp(10), dp(10))
        back.setOnClickListener { finish() }
        titleBar.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val t = TextView(this)
        t.text = "语音库"
        t.textSize = 22f
        t.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        t.setTextColor(Pal.text)
        titleBar.addView(t)
        root.addView(titleBar)
        tabs = TabLayout(this)
        tabs.tabMode = TabLayout.MODE_FIXED
        tabs.setSelectedTabIndicatorHeight(dp(2))
        tabs.tabRippleColor = null
        for (k in keys) tabs.addTab(tabs.newTab().setText(langNames[k]))
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                cur = keys[tab.position]
                render()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        root.addView(tabs)
        val sv = ScrollView(this)
        box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(32))
        sv.addView(box)
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        render()
        if (intent.getBooleanExtra("showError", false)) showError()
    }

    private fun tv(t: String, size: Float, color: Int): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun link(t: String, click: () -> Unit): TextView {
        val v = tv(t, 14f, Pal.accent)
        v.setPadding(dp(12), dp(8), dp(0), dp(8))
        v.setOnClickListener { click() }
        return v
    }

    private fun section(t: String): TextView {
        val v = tv(t, 13f, Pal.sub)
        v.setPadding(0, dp(20), 0, dp(6))
        return v
    }

    private fun voiceRow(title: String, sub: String, selected: Boolean, onPreview: (() -> Unit)?, onPick: () -> Unit): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(12), 0, dp(12))
        val dot = View(this)
        val g = android.graphics.drawable.GradientDrawable()
        g.shape = android.graphics.drawable.GradientDrawable.OVAL
        if (selected) g.setColor(Pal.accent) else g.setStroke(dp(2), Pal.sub)
        dot.background = g
        row.addView(dot, LinearLayout.LayoutParams(dp(16), dp(16)))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), 0, dp(8), 0)
        col.addView(tv(title, 15f, Pal.text))
        if (sub.isNotEmpty()) {
            val s = tv(sub, 12f, Pal.sub)
            s.setPadding(0, dp(2), 0, 0)
            col.addView(s)
        }
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (onPreview != null) row.addView(link("试听") { onPreview() })
        row.setOnClickListener { onPick() }
        return row
    }

    private fun openSystemTts() {
        val tries = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (i in tries) {
            try {
                startActivity(i)
                return
            } catch (e: Exception) {
            }
        }
        Toast.makeText(this, "无法打开系统设置", Toast.LENGTH_SHORT).show()
    }

    private fun openGoogleTts() {
        val pkg = "com.google.android.tts"
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
        } catch (e: Exception) {
            Toast.makeText(this, "无法打开 Google 语音服务页面,请在手机系统设置里搜索「语音服务」", Toast.LENGTH_LONG).show()
        }
    }

    private fun render() {
        val k = cur
        Voices.appCtx = applicationContext
        window.statusBarColor = Pal.bg
        root.setBackgroundColor(Pal.bg)
        tabs.setBackgroundColor(Pal.bg)
        tabs.setTabTextColors(Pal.sub, Pal.text)
        tabs.setSelectedTabIndicatorColor(Pal.accent)
        box.removeAllViews()

        box.addView(
            voiceRow("系统语音", "使用手机自带语音(Google 等)", Prefs.voice(k).isEmpty() || Voices.find(Prefs.voice(k)) == null, null) {
                Prefs.setVoice(k, "")
                SpeakService.instance?.voiceChanged()
                render()
            }
        )
        val sysLinks = LinearLayout(this)
        sysLinks.orientation = LinearLayout.HORIZONTAL
        sysLinks.setPadding(dp(30), 0, 0, dp(4))
        val l1 = link("手机系统语音设置") { openSystemTts() }
        l1.setPadding(0, dp(6), dp(18), dp(6))
        sysLinks.addView(l1)
        if (!googleTtsInstalled()) {
            val l2 = link("下载 Google 语音服务") { googleDownloadDialog() }
            l2.setPadding(0, dp(6), 0, dp(6))
            sysLinks.addView(l2)
        }
        box.addView(sysLinks)
        val selList = LinearLayout(this)
        selList.orientation = LinearLayout.VERTICAL
        box.addView(selList)
        var any = false
        val acc = ArrayList<Pair<String, View>>()
        for (m in Voices.list) {
            if (k !in m.langs || !Voices.installed(this, m)) continue
            any = true
            val sps = m.speakers.filter { it.lang == k }
            if (sps.isEmpty()) {
                val sid = Voices.defaultSid(m, k)
                acc.add(
                    Pair(
                        m.id + "#d",
                        withRemove(voiceRow(m.name, if (m.type == "online") "在线音库" else "离线音库", Prefs.voice(k) == m.id, { preview(m, k, sid) }) { apply(k, m, sid) }, m)
                    )
                )
            } else {
                for (sp in sps) {
                    acc.add(
                        Pair(
                            m.id + "#" + sp.sid,
                            withRemove(voiceRow(sp.name, m.name, Prefs.voice(k) == m.id && Prefs.sid(k) == sp.sid, { preview(m, k, sp.sid) }) {
                            apply(k, m, sp.sid)
                            }, m)
                        )
                    )
                }
            }
        }
        val ro = Voices.rowOrder()
        val sortedRows = acc.withIndex().sortedBy { (i, p) ->
            val idx = ro.indexOf(p.first)
            if (idx >= 0) idx else 1000 + i
        }.map { it.value }
        for ((key, view) in sortedRows) {
            view.tag = key
            selList.addView(view)
            attachDrag(view, selList)
        }
        if (!any) {
            val h = tv("还没有下载" + langNames[k] + "的离线音库。下载后,里面的声音会自动出现在上面,点一下即可使用。", 13f, Pal.sub)
            h.setPadding(0, dp(8), 0, 0)
            h.setLineSpacing(0f, 1.2f)
            box.addView(h)
        }

        box.addView(section("音库管理"))
        box.addView(link("＋ 添加在线音库") { onlineDialog() })
        for (m in Voices.list) {
            if (k !in m.langs) continue
            val inst = Voices.installed(this, m)
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.background = Pal.round(Pal.card, dp(12).toFloat())
            card.setPadding(dp(16), dp(14), dp(16), dp(8))
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.bottomMargin = dp(12)
            card.layoutParams = lp
            card.addView(tv(m.name, 15f, Pal.text))
            card.addView(tv(m.size, 12f, Pal.sub))
            val d = tv(m.desc, 13f, Pal.sub)
            d.setPadding(0, dp(6), 0, dp(6))
            d.setLineSpacing(0f, 1.15f)
            card.addView(d)
            val busyHere = Voices.busyId == m.id
            val st = Voices.status[m.id] ?: (if (inst) "已安装" else "未下载")
            card.addView(tv(st, 13f, if (inst) Pal.accent else 0xFFB26A00.toInt()))
            val r1 = LinearLayout(this)
            r1.orientation = LinearLayout.HORIZONTAL
            r1.gravity = Gravity.END
            if (busyHere) {
                r1.addView(tv("后台进行中,可退出本页", 12f, Pal.sub).also { it.setPadding(0, dp(8), 0, dp(8)) })
            } else if (!inst) {
                if (m.type != "piperplus") {
                    r1.addView(link("导入本地包") {
                        pendingImport = m
                        pick.launch(arrayOf("*/*"))
                    })
                }
                r1.addView(link(if (Voices.status[m.id]?.startsWith("失败") == true) "重新下载" else "下载") { startDownload(m) })
            } else if (m.type == "online" && !m.id.startsWith("online:edge:")) {
            r1.addView(link("删除") {
                    AlertDialog.Builder(this).setMessage("删除「${m.name}」?").setPositiveButton("删除") { _, _ ->
                        Voices.delete(this, m)
                        SpeakService.instance?.voiceChanged()
                        Voices.status.remove(m.id)
                        render()
                    }.setNegativeButton("取消", null).show()
                })
            }
            card.addView(r1)
            box.addView(card)
        }

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, dp(8), 0, 0)
        row.addView(link("下载地址前缀") { mirrorDialog() })
        row.addView(link("HuggingFace 地址(日语)") { hfDialog() })
        box.addView(row)
        box.addView(link("朗读停顿:" + pauseNames[pauseIdx()]) { pauseDialog() })
        box.addView(link("日语句尾拖长(piper-plus):" + tailNames[tailIdx()]) { tailDialog() })

        box.addView(link("原生库诊断") { showNativeReport() })
    }

    private fun attachDrag(row: View, list: LinearLayout) {
        row.setOnLongClickListener {
            row.alpha = 0.4f
            row.startDragAndDrop(null, View.DragShadowBuilder(row), row, 0)
            true
        }
        row.setOnDragListener { v, ev ->
            val dragged = ev.localState as? View
            when (ev.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> dragged != null
                android.view.DragEvent.ACTION_DRAG_ENTERED, android.view.DragEvent.ACTION_DRAG_LOCATION -> {
                    if (dragged != null && dragged !== v && dragged.parent === list) {
                        val from = list.indexOfChild(dragged)
                        val to = list.indexOfChild(v)
                        if (from >= 0 && to >= 0 && from != to) {
                            list.removeViewAt(from)
                            list.addView(dragged, to)
                        }
                    }
                    true
                }
                android.view.DragEvent.ACTION_DROP -> true
                android.view.DragEvent.ACTION_DRAG_ENDED -> {
                    if (v === dragged) {
                        v.alpha = 1f
                        val ids = ArrayList<String>()
                        for (i in 0 until list.childCount) (list.getChildAt(i).tag as? String)?.let { ids.add(it) }
                        Voices.setRowOrder(this, ids)
                    }
                    true
                }
                else -> true
            }
        }
    }

    private fun googleTtsInstalled(): Boolean = try {
        packageManager.getPackageInfo("com.google.android.tts", 0)
        true
    } catch (e: Exception) {
        false
    }

    private fun googleDownloadDialog() {
        AlertDialog.Builder(this).setTitle("下载 Google 语音服务")
            .setItems(arrayOf("在 Google Play 中打开", "用浏览器搜索 APK 下载(APKMirror)")) { _, w ->
                try {
                    if (w == 0) {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.tts")))
                        } catch (e: Exception) {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.tts")))
                        }
                    } else {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.apkmirror.com/?post_type=app_release&searchtype=apk&s=google+text-to-speech")))
                    }
                } catch (e: Exception) {
                    Toast.makeText(this, "无法打开,请手动搜索「Speech Services by Google」", Toast.LENGTH_LONG).show()
                }
            }.setNegativeButton("取消", null).show()
    }

    private fun mirrorDialog() {
        val et = Dialogs.field(this, "", Prefs.mirror)
        AlertDialog.Builder(this).setTitle("下载地址前缀(以 / 结尾,后面会拼上 模型名.tar.bz2)").setView(Dialogs.wrap(this, et))
            .setPositiveButton("保存") { _, _ ->
                Prefs.mirror = et.text.toString().trim().ifEmpty { Voices.DEFAULT_MIRROR }
            }
            .setNeutralButton("恢复默认") { _, _ -> Prefs.mirror = Voices.DEFAULT_MIRROR }
            .setNegativeButton("取消", null).show()
    }

    private fun hfDialog() {
        val et = Dialogs.field(this, "", Prefs.hfBase)
        AlertDialog.Builder(this).setTitle("HuggingFace 地址(以 / 结尾)").setView(Dialogs.wrap(this, et))
            .setPositiveButton("保存") { _, _ ->
                Prefs.hfBase = et.text.toString().trim().ifEmpty { "https://huggingface.co/" }
            }
            .setNeutralButton("用 hf-mirror.com") { _, _ -> Prefs.hfBase = "https://hf-mirror.com/" }
            .setNegativeButton("取消", null).show()
    }

    private fun startDownload(m: VoiceModel) {
        if (!Voices.startDownload(this, m)) {
            Toast.makeText(this, "已有下载或导入在进行中", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "已在后台开始下载,可以退出本页或去阅读", Toast.LENGTH_LONG).show()
        render()
    }

    private fun importLocal(m: VoiceModel, uri: Uri) {
        if (!Voices.startImport(this, m, uri)) {
            Toast.makeText(this, "已有下载或导入在进行中", Toast.LENGTH_SHORT).show()
            return
        }
        render()
    }

    private val pauseVals = floatArrayOf(0f, 0.6f, 1.0f, 1.4f, 1.8f)
    private val pauseNames = arrayOf("无额外停顿", "较短", "标准", "较长", "很长")

    private val tailVals = floatArrayOf(1.0f, 1.4f, 1.8f, 2.4f, 3.0f)
    private val tailNames = arrayOf("关闭", "轻", "标准", "强", "最强")

    private fun tailIdx(): Int {
        val c = Voices.tailStretch()
        var best = 2
        for (i in tailVals.indices) if (Math.abs(tailVals[i] - c) < Math.abs(tailVals[best] - c)) best = i
        return best
    }

    private fun tailDialog() {
        AlertDialog.Builder(this).setTitle("每个断句前最后一个字念得更慢(仅 piper-plus)")
            .setSingleChoiceItems(tailNames, tailIdx()) { d, w ->
                Voices.setTailStretch(this, tailVals[w])
                d.dismiss()
                Toast.makeText(this, "下一句起生效", Toast.LENGTH_SHORT).show()
                render()
            }
            .setNegativeButton("关闭", null).show()
    }

    private fun pauseIdx(): Int {
        val c = Voices.pauseScale()
        var best = 2
        for (i in pauseVals.indices) if (Math.abs(pauseVals[i] - c) < Math.abs(pauseVals[best] - c)) best = i
        return best
    }

    private fun pauseDialog() {
        AlertDialog.Builder(this).setTitle("朗读停顿(逗号、句号、段落之间的间隔)")
            .setSingleChoiceItems(pauseNames, pauseIdx()) { d, w ->
                Voices.setPauseScale(this, pauseVals[w])
                PauseLess.set(this, false)
                d.dismiss()
                Toast.makeText(this, "下一句起生效", Toast.LENGTH_SHORT).show()
                render()
            }
            .setNegativeButton("关闭", null).show()
    }

    private fun onlineDialog() {
        val kinds = arrayOf("edge", "bcut", "azure", "openai", "volc", "voicevox", "vitsapi", "sovits")
        val names = arrayOf(
            "Edge TTS",
            "必剪 BCUT TTS",
            "Azure 语音服务",
            "OpenAI 兼容接口",
            "火山引擎",
            "VOICEVOX",
            "vits-simple-api(自建服务,可接 VITS / Bert-VITS2 / GPT-SoVITS)",
            "GPT-SoVITS 接口(自建服务,api_v2)"
        )
        AlertDialog.Builder(this).setTitle("添加在线音库")
            .setItems(names) { _, w -> onlineForm(kinds[w]) }
            .setNegativeButton("取消", null).show()
    }

    private class Fld(val key: String, val label: String, val def: String, val required: Boolean = false)

    private fun withRemove(row: View, m: VoiceModel): View {

    val isOnline = m.type == "online"
    val l = link("移除") {
    val msg = if (isOnline) "移除在线音库「${m.name}」?音库管理里对应的项目也会一起删除。" else "移除离线音库「${m.name}」?已下载的文件会被删除,音库管理里这一项会变回「下载」。"
    AlertDialog.Builder(this).setMessage(msg).setPositiveButton("移除") { _, _ ->
    Voices.delete(this, m)
    SpeakService.instance?.voiceChanged()
    Voices.status.remove(m.id)
    if (m.id.startsWith("online:edge:")) EdgeHide.hide(this, m.id.removePrefix("online:edge:"))
    render()
    }.setNegativeButton("取消", null).show()
    }
    l.setTextColor(Pal.sub)
    (row as LinearLayout).addView(l)
    return row
    }
    private fun edgeName(k: String, v: String): String {
    val hit = edgeVoices(k).firstOrNull { it.first == v }
    return "Edge " + (hit?.second?.substringBefore("(")?.trim() ?: v.substringAfterLast('-').removeSuffix("Neural"))
    }
    private fun edgeVoices(k: String): List<Pair<String, String>> = when (k) {
    "ja" -> listOf("ja-JP-NanamiNeural" to "Nanami 七海(女)", "ja-JP-KeitaNeural" to "Keita 圭太(男)")
    "en" -> listOf("en-US-AvaNeural" to "Ava(女)", "en-US-EmmaNeural" to "Emma(女)", "en-US-JennyNeural" to "Jenny(女)", "en-US-AriaNeural" to "Aria(女)", "en-GB-SoniaNeural" to "Sonia 英式(女)", "en-US-GuyNeural" to "Guy(男)", "en-US-BrianNeural" to "Brian(男)", "en-US-AndrewNeural" to "Andrew(男)", "en-US-ChristopherNeural" to "Christopher(男)", "en-GB-RyanNeural" to "Ryan 英式(男)")
    else -> listOf("zh-CN-XiaoxiaoNeural" to "晓晓(女)", "zh-CN-XiaoyiNeural" to "晓伊(女)", "zh-CN-YunxiNeural" to "云希(男)", "zh-CN-YunyangNeural" to "云扬(男)", "zh-CN-YunjianNeural" to "云健(男)", "zh-CN-YunxiaNeural" to "云夏(男,少年)")
    }
    private fun withRemove(row: View, m: VoiceModel): View {

    val isOnline = m.type == "online"
    val l = link("移除") {
    val msg = if (isOnline) "移除在线音库「${m.name}」?音库管理里对应的项目也会一起删除。" else "移除离线音库「${m.name}」?已下载的文件会被删除,音库管理里这一项会变回「下载」。"
    AlertDialog.Builder(this).setMessage(msg).setPositiveButton("移除") { _, _ ->
    Voices.delete(this, m)
    SpeakService.instance?.voiceChanged()
    Voices.status.remove(m.id)
    render()
    }.setNegativeButton("取消", null).show()
    }
    l.setTextColor(Pal.sub)
    (row as LinearLayout).addView(l)
    return row
    }
    private fun edgeVoices(k: String): List<Pair<String, String>> = when (k) {
    "ja" -> listOf("ja-JP-NanamiNeural" to "Nanami 七海(女)", "ja-JP-KeitaNeural" to "Keita 圭太(男)")
    "en" -> listOf("en-US-AvaNeural" to "Ava(女)", "en-US-EmmaNeural" to "Emma(女)", "en-US-JennyNeural" to "Jenny(女)", "en-US-AriaNeural" to "Aria(女)", "en-GB-SoniaNeural" to "Sonia 英式(女)", "en-US-GuyNeural" to "Guy(男)", "en-US-BrianNeural" to "Brian(男)", "en-US-AndrewNeural" to "Andrew(男)", "en-US-ChristopherNeural" to "Christopher(男)", "en-GB-RyanNeural" to "Ryan 英式(男)")
    else -> listOf("zh-CN-XiaoxiaoNeural" to "晓晓(女)", "zh-CN-XiaoyiNeural" to "晓伊(女)", "zh-CN-YunxiNeural" to "云希(男)", "zh-CN-YunyangNeural" to "云扬(男)", "zh-CN-YunjianNeural" to "云健(男)", "zh-CN-YunxiaNeural" to "云夏(男,少年)")
    }
    private fun onlineForm(kind: String) {
        val k = cur
        val azVoice = when (k) {
            "ja" -> "ja-JP-NanamiNeural"
            "zh" -> "zh-CN-XiaoxiaoNeural"
            else -> "en-US-JennyNeural"
        }
        val title = when (kind) {
            "edge" -> "Edge TTS"
            "bcut" -> "必剪 BCUT"
            "azure" -> "Azure"
            "openai" -> "在线"
            "volc" -> "火山引擎"
            "voicevox" -> "VOICEVOX"
            "vitsapi" -> "vits-simple-api"
            else -> "GPT-SoVITS"
        }
        val edgeVoice = when (k) {
            "ja" -> "ja-JP-NanamiNeural"
            "zh" -> "zh-CN-XiaoxiaoNeural"
            else -> "en-US-JennyNeural"
        }
        val fields = when (kind) {
            "edge" -> listOf(Fld("voice", "声音名", edgeVoice))
            "bcut" -> listOf(Fld("voice", "声音(留空自动选择)", ""))
            "azure" -> listOf(Fld("endpoint", "区域(如 japaneast、eastasia)", "japaneast", true), Fld("key", "密钥", "", true), Fld("voice", "声音名", azVoice))
            "openai" -> listOf(Fld("endpoint", "接口地址", "https://api.openai.com/v1", true), Fld("key", "密钥", "", true), Fld("model", "模型", "tts-1"), Fld("voice", "声音名", "alloy"))
            "volc" -> listOf(Fld("endpoint", "AppID", "", true), Fld("key", "Access Token", "", true), Fld("model", "业务集群", "volcano_tts"), Fld("voice", "音色(voice_type)", "BV001_streaming"))
            "voicevox" -> listOf(Fld("endpoint", "服务地址(电脑的局域网 IP)", "http://192.168.1.2:50021", true), Fld("voice", "说话人编号(speaker)", "1"))
            "vitsapi" -> listOf(Fld("endpoint", "服务地址", "http://192.168.1.2:23456", true), Fld("model", "接口类型(vits / bert-vits2 / gpt-sovits)", "vits"), Fld("voice", "说话人编号(id)", "0"))
            else -> listOf(Fld("endpoint", "服务地址", "http://192.168.1.2:9880", true), Fld("voice", "参考音频路径(在服务器上的路径)", "", true), Fld("model", "参考音频里说的文字", ""), Fld("refLang", "参考音频语言(zh / ja / en)", k))
        }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        fun add(label: String, def: String): android.widget.EditText {
            val t = tv(label, 12f, Pal.sub)
            t.setPadding(0, dp(8), 0, 0)
            box.addView(t)
            val e = Dialogs.field(this, "", def)
            box.addView(e)
            return e
        }
        val name = add("名称", title + " " + langNames[k])
        val edits = fields.map { add(it.label, it.def) }
        if (kind == "edge") {
        val pickV = link("▾ 从列表选择声音") {
        val vl = edgeVoices(k)
        AlertDialog.Builder(this).setTitle("选择声音")
        .setItems(vl.map { it.second }.toTypedArray()) { _, w -> edits[0].setText(vl[w].first) }
        .show()
        }
        pickV.setPadding(0, dp(6), 0, dp(2))
        box.addView(pickV)
        }
        if (kind == "edge") {
        val pickV = link("▾ 从列表选择声音") {
        val vl = edgeVoices(k)
        AlertDialog.Builder(this).setTitle("选择声音")
        .setItems(vl.map { it.second }.toTypedArray()) { _, w -> edits[0].setText(vl[w].first)
 name.setText("Edge " + vl[w].second.substringBefore("(").trim()) }
        .show()
        }
        pickV.setPadding(0, dp(6), 0, dp(2))
        box.addView(pickV)
        }
        val sv = android.widget.ScrollView(this)
        sv.addView(box)
        AlertDialog.Builder(this).setTitle("添加" + langNames[k] + "在线音库").setView(Dialogs.wrap(this, sv))
            .setPositiveButton("保存") { _, _ ->
                for ((n, f) in fields.withIndex()) {
                    if (f.required && edits[n].text.toString().isBlank()) {
                        Toast.makeText(this, "「" + f.label + "」不能为空", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                }
                val o = org.json.JSONObject()
                o.put("id", "online:" + java.util.UUID.randomUUID().toString())
                o.put("name", (if (kind == "edge" && name.text.toString().trim() == title + " " + langNames[k]) edgeName(k, edits[0].text.toString().trim()) else name.text.toString().trim()).ifEmpty { "在线音库" })
                o.put("kind", kind)
                for ((n, f) in fields.withIndex()) o.put(f.key, edits[n].text.toString().trim())
                o.put("lang", k)
                Voices.addOnline(this, o)
                Toast.makeText(this, "已添加,在上方列表里点试听", Toast.LENGTH_LONG).show()
                render()
            }
            .setNegativeButton("取消", null).show()
    }

    private fun plusSpeedDialog() {
        val vals = floatArrayOf(1.0f, 1.2f, 1.4f, 1.6f, 1.8f, 2.0f)
        val names = arrayOf("1.0(原速)", "1.2(稍慢)", "1.4(较慢)", "1.6(慢)", "1.8(很慢)", "2.0(最慢)")
        val cur = vals.indexOfFirst { Math.abs(it - Voices.plusScale()) < 0.05f }
        AlertDialog.Builder(this).setTitle("日语 piper-plus 语速校正(数值越大越慢)")
            .setSingleChoiceItems(names, cur) { d, w ->
                Voices.setPlusScale(this, vals[w])
                d.dismiss()
                SpeakService.instance?.voiceChanged()
                Toast.makeText(this, "已设置,下一句起生效", Toast.LENGTH_SHORT).show()
                render()
            }
            .setNegativeButton("关闭", null).show()
    }

    private fun showNativeReport() {
        Toast.makeText(this, "正在检查…", Toast.LENGTH_SHORT).show()
        val app = applicationContext
        Thread {
            val text = Voices.nativeReport(app)
            ui.post {
                if (isFinishing) return@post
                val t = TextView(this)
                t.text = text
                t.textSize = 13f
                t.setTextIsSelectable(true)
                val sv = ScrollView(this)
                sv.addView(t)
                AlertDialog.Builder(this).setTitle("原生库诊断").setView(Dialogs.wrap(this, sv))
                    .setPositiveButton("复制") { _, _ ->
                        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("native", text))
                    }
                    .setNegativeButton("关闭", null).show()
            }
        }.start()
    }

    private var errDlg: AlertDialog? = null

    private fun showError() {
        val text = Voices.lastError(this)
        if (text.isEmpty()) return
        errDlg?.dismiss()
        val t = TextView(this)
        t.text = text
        t.textSize = 13f
        t.setTextIsSelectable(true)
        t.setLineSpacing(0f, 1.2f)
        val sv = ScrollView(this)
        sv.addView(t)
        sv.minimumHeight = (resources.displayMetrics.heightPixels * 0.62f).toInt()
        errDlg = AlertDialog.Builder(this).setTitle("音库报错详情").setView(Dialogs.wrap(this, sv))
            .setPositiveButton("复制") { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("voice_error", text))
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("清除") { _, _ ->
                Voices.clearError(this)
                render()
            }
            .setNegativeButton("关闭", null).show()
    }

    override fun onResume() {
        super.onResume()
        Voices.onChange = { if (!isFinishing) render() }
        Voices.onErrorListener = {
            if (!isFinishing) {
                render()
                showError()
            }
        }
        render()
    }

    override fun onPause() {
        Voices.onChange = null
        Voices.onErrorListener = null
        super.onPause()
    }

    private fun apply(k: String, m: VoiceModel, sid: Int) {
        Prefs.setVoice(k, m.id)
        Prefs.setSid(k, sid)
        SpeakService.instance?.voiceChanged()
        Toast.makeText(this, "已设置", Toast.LENGTH_SHORT).show()
        render()
    }

    private fun preview(m: VoiceModel, key: String, sid: Int) {
        if (Voices.busyId.isNotEmpty()) {
            Toast.makeText(this, "请等当前任务结束", Toast.LENGTH_SHORT).show()
            return
        }
        Voices.busyId = m.id
        Toast.makeText(this, "加载并试听中…", Toast.LENGTH_SHORT).show()
        val app = applicationContext
        val text = when (key) {
            "ja" -> "こんにちは、これはオフライン音声の試聴です。"
            "en" -> "Hello, this is a preview of the offline voice."
            else -> "你好,这是离线语音的试听效果。今天天气很好。"
        }
        Thread {
            var err = ""
            try {
                val v = Voices.load(app, m)
                try {
                    val r = v.generate(text, sid, Prefs.rate)
                    val track = Pcm.track(r.second)
                    track.play()
                    var off = 0
                    while (off < r.first.size) {
                        val w = track.write(r.first, off, minOf(4096, r.first.size - off), android.media.AudioTrack.WRITE_BLOCKING)
                        if (w <= 0) break
                        off += w
                    }
                    Thread.sleep(400)
                    track.stop()
                    track.release()
                } finally {
                    v.release()
                }
            } catch (e: Throwable) {
                err = e.message ?: e.javaClass.simpleName
            }
            Voices.busyId = ""
            ui.post {
                if (err.isNotEmpty()) Toast.makeText(this, "试听失败:$err", Toast.LENGTH_LONG).show()
            }
        }.start()
    }
}
