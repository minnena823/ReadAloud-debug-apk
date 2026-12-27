package com.nena.readaloud

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class VoiceActivity : AppCompatActivity() {
    private lateinit var box: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private val status = HashMap<String, String>()
    private var pendingImport: VoiceModel? = null
    private var lastTick = 0L

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val m = pendingImport
        pendingImport = null
        if (uri != null && m != null) importLocal(m, uri)
    }

    private val langNames = mapOf("zh" to "中文", "ja" to "日语", "en" to "英文")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(0xFFFFFFFF.toInt())
        val bar = TextView(this)
        bar.text = "←  语音库(离线音源)"
        bar.textSize = 18f
        bar.setTextColor(0xFFFFFFFF.toInt())
        bar.setBackgroundColor(0xFF1E88E5.toInt())
        bar.setPadding(dp(16), dp(16), dp(16), dp(16))
        bar.setOnClickListener { finish() }
        root.addView(bar)
        val sv = ScrollView(this)
        box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(12), dp(8), dp(12), dp(24))
        sv.addView(box)
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        render()
    }

    private fun tv(t: String, size: Float, color: Int): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        return v
    }

    private fun btn(t: String, w: Float = 1f, click: () -> Unit): Button {
        val b = Button(this)
        b.text = t
        b.textSize = 12f
        b.isAllCaps = false
        b.setOnClickListener { click() }
        b.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, w)
        return b
    }

    private fun render() {
        box.removeAllViews()
        val head = tv(
            "朗读语音优先级:为每种语言选一个离线音库;没有选择时使用手机系统语音(Google 等)。\n" +
                "离线音库下载后完全不需要网络。",
            13f, 0xFF555555.toInt()
        )
        head.setPadding(0, dp(4), 0, dp(8))
        box.addView(head)
        for (k in listOf("zh", "ja", "en")) {
            val id = Prefs.voice(k)
            val m = Voices.find(id)
            val sp = m?.speakers?.firstOrNull { it.sid == Prefs.sid(k) }?.name ?: ""
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val t = tv(
                langNames[k] + ":" + (if (m == null) "系统语音" else m.name + (if (sp.isNotEmpty()) " / $sp" else "")),
                14f, 0xFF222222.toInt()
            )
            t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 3f)
            row.addView(t)
            row.addView(btn("改回系统", 1.2f) {
                Prefs.setVoice(k, "")
                SpeakService.instance?.voiceChanged()
                render()
            })
            box.addView(row)
        }
        val mirror = btn("修改下载地址前缀(下载慢或失败时用)") { mirrorDialog() }
        mirror.layoutParams = LinearLayout.LayoutParams(-1, -2)
        box.addView(mirror)
        val hfBtn = btn("修改 HuggingFace 地址(日语音库用,可换镜像)") { hfDialog() }
        hfBtn.layoutParams = LinearLayout.LayoutParams(-1, -2)
        box.addView(hfBtn)

        for (m in Voices.list) {
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.setBackgroundResource(R.drawable.card_bg)
            card.setPadding(dp(12), dp(10), dp(12), dp(10))
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.topMargin = dp(10)
            card.layoutParams = lp
            val inst = Voices.installed(this, m)
            card.addView(tv(m.name + "  (" + m.size + ")", 16f, 0xFF111111.toInt()))
            card.addView(tv("语言:" + m.langs.joinToString("、") { langNames[it] ?: it }, 12f, 0xFF777777.toInt()))
            card.addView(tv(m.desc, 13f, 0xFF444444.toInt()))
            val st = status[m.id] ?: (if (inst) "已安装" else "未下载")
            card.addView(tv("状态:$st", 13f, if (inst) 0xFF2E7D32.toInt() else 0xFFB26A00.toInt()))
            val r1 = LinearLayout(this)
            r1.orientation = LinearLayout.HORIZONTAL
            if (!inst) {
                r1.addView(btn("下载") { startDownload(m) })
                if (m.type != "piperplus") {
                    r1.addView(btn("导入本地包") {
                        pendingImport = m
                        pick.launch(arrayOf("*/*"))
                    })
                }
            } else {
                r1.addView(btn("设为默认…") { chooseDefault(m) })
                r1.addView(btn("试听") { preview(m) })
                r1.addView(btn("删除") {
                    AlertDialog.Builder(this).setMessage("删除「${m.name}」?").setPositiveButton("删除") { _, _ ->
                        Voices.delete(this, m)
                        SpeakService.instance?.voiceChanged()
                        status.remove(m.id)
                        render()
                    }.setNegativeButton("取消", null).show()
                })
            }
            card.addView(r1)
            box.addView(card)
        }
    }

    private fun mirrorDialog() {
        val et = EditText(this)
        et.setText(Prefs.mirror)
        AlertDialog.Builder(this).setTitle("下载地址前缀(以 / 结尾,后面会拼上 模型名.tar.bz2)").setView(et)
            .setPositiveButton("保存") { _, _ ->
                Prefs.mirror = et.text.toString().trim().ifEmpty { Voices.DEFAULT_MIRROR }
            }
            .setNeutralButton("恢复默认") { _, _ -> Prefs.mirror = Voices.DEFAULT_MIRROR }
            .setNegativeButton("取消", null).show()
    }

    private fun hfDialog() {
        val et = EditText(this)
        et.setText(Prefs.hfBase)
        AlertDialog.Builder(this).setTitle("HuggingFace 地址(以 / 结尾)").setView(et)
            .setPositiveButton("保存") { _, _ ->
                Prefs.hfBase = et.text.toString().trim().ifEmpty { "https://huggingface.co/" }
            }
            .setNeutralButton("用 hf-mirror.com") { _, _ -> Prefs.hfBase = "https://hf-mirror.com/" }
            .setNegativeButton("取消", null).show()
    }

    private fun mb(n: Long): String = String.format(java.util.Locale.US, "%.1fMB", n / 1048576.0)

    private fun startDownload(m: VoiceModel) {
        if (Voices.busyId.isNotEmpty()) {
            Toast.makeText(this, "已有下载或导入在进行中", Toast.LENGTH_SHORT).show()
            return
        }
        Voices.busyId = m.id
        status[m.id] = "连接中…"
        render()
        val app = applicationContext
        Thread {
            var err = ""
            try {
                Voices.download(app, m) { done, total -> tick(m, done, total) }
            } catch (e: Throwable) {
                err = e.message ?: e.javaClass.simpleName
            }
            Voices.busyId = ""
            ui.post {
                if (err.isEmpty()) status.remove(m.id) else status[m.id] = "失败:$err"
                if (!isFinishing) render()
            }
        }.start()
    }

    private fun tick(m: VoiceModel, done: Long, total: Long) {
        val now = System.currentTimeMillis()
        if (now - lastTick < 700) return
        lastTick = now
        val t = if (total > 0) "下载并解压中 " + mb(done) + " / " + mb(total) + "(" + (done * 100 / total) + "%)"
        else "下载并解压中 " + mb(done)
        ui.post {
            status[m.id] = t
            if (!isFinishing) render()
        }
    }

    private fun importLocal(m: VoiceModel, uri: Uri) {
        if (Voices.busyId.isNotEmpty()) return
        Voices.busyId = m.id
        status[m.id] = "导入中…"
        render()
        val app = applicationContext
        Thread {
            var err = ""
            try {
                val ins = app.contentResolver.openInputStream(uri) ?: throw IllegalStateException("无法读取文件")
                ins.use { Voices.extract(app, m, it, -1L) { done, total -> tick(m, done, total) } }
            } catch (e: Throwable) {
                err = e.message ?: e.javaClass.simpleName
            }
            Voices.busyId = ""
            ui.post {
                if (err.isEmpty()) status.remove(m.id) else status[m.id] = "失败:$err"
                if (!isFinishing) render()
            }
        }.start()
    }

    private fun chooseDefault(m: VoiceModel) {
        val labels = m.langs.map { "用于" + (langNames[it] ?: it) }.toTypedArray()
        AlertDialog.Builder(this).setTitle("「${m.name}」设为…").setItems(labels) { _, w ->
            val k = m.langs[w]
            val sps = m.speakers.filter { it.lang == k }
            if (sps.isEmpty()) {
                apply(k, m, 0)
            } else {
                AlertDialog.Builder(this).setTitle("选择声音").setItems(sps.map { it.name }.toTypedArray()) { _, i ->
                    apply(k, m, sps[i].sid)
                }.show()
            }
        }.setNegativeButton("取消", null).show()
    }

    private fun apply(k: String, m: VoiceModel, sid: Int) {
        Prefs.setVoice(k, m.id)
        Prefs.setSid(k, sid)
        SpeakService.instance?.voiceChanged()
        Toast.makeText(this, "已设置", Toast.LENGTH_SHORT).show()
        render()
    }

    private fun preview(m: VoiceModel) {
        if (Voices.busyId.isNotEmpty()) {
            Toast.makeText(this, "请等当前任务结束", Toast.LENGTH_SHORT).show()
            return
        }
        Voices.busyId = m.id
        status[m.id] = "加载并试听中…"
        render()
        val app = applicationContext
        val key = m.langs.firstOrNull { Prefs.voice(it) == m.id } ?: m.langs[0]
        val sid = if (Prefs.voice(key) == m.id) Prefs.sid(key) else Voices.defaultSid(m, key)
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
                if (err.isEmpty()) status.remove(m.id) else status[m.id] = "试听失败:$err"
                if (!isFinishing) render()
            }
        }.start()
    }
}
