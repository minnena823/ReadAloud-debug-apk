package com.nena.readaloud

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File

class AnkiModel(val id: Long, val name: String, val fields: List<String>)

/** 通过 AnkiDroid 自带的数据接口加卡(不需要 AnkiconnectAndroid) */
object YomiAnki {
    const val PKG = "com.ichi2.anki"
    const val PERMISSION = "com.ichi2.anki.permission.READ_WRITE_DATABASE"
    private const val BASE = "content://com.ichi2.anki.flashcards/"
    private const val SEP = "\u001f"

    const val DEFAULT_MODEL = "大家的日语 词汇3"

    private fun sp(ctx: Context) = ctx.getSharedPreferences("yomi", Context.MODE_PRIVATE)

    fun wordDeck(ctx: Context): String = sp(ctx).getString("deck_word", "单词")!!
    fun kanaDeck(ctx: Context): String = sp(ctx).getString("deck_kana", "注音")!!
    fun modelName(ctx: Context): String = sp(ctx).getString("model", DEFAULT_MODEL)!!
    fun tags(ctx: Context): String = sp(ctx).getString("tags", "书叶集")!!
    fun allowDup(ctx: Context): Boolean = sp(ctx).getBoolean("allow_dup", false)
    fun put(ctx: Context, key: String, v: String) = sp(ctx).edit().putString(key, v).apply()
    fun setAllowDup(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("allow_dup", v).apply()

    fun installed(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PKG, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun granted(ctx: Context): Boolean = ctx.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** 空字符串表示可以用;否则是给用户看的原因 */
    fun problem(ctx: Context): String = when {
        !installed(ctx) -> "没有找到 AnkiDroid,请先安装"
        !granted(ctx) -> "还没有授权访问 AnkiDroid"
        else -> ""
    }

    fun decks(ctx: Context): LinkedHashMap<String, Long> {
        val out = LinkedHashMap<String, Long>()
        ctx.contentResolver.query(Uri.parse(BASE + "decks"), null, null, null, null)?.use { c ->
            val id = c.getColumnIndexOrThrow("deck_id")
            val name = c.getColumnIndexOrThrow("deck_name")
            while (c.moveToNext()) out[c.getString(name)] = c.getLong(id)
        }
        return out
    }

    private fun ensureDeck(ctx: Context, name: String): Long? {
        decks(ctx)[name]?.let { return it }
        val v = ContentValues()
        v.put("deck_name", name)
        return ctx.contentResolver.insert(Uri.parse(BASE + "decks"), v)?.lastPathSegment?.toLongOrNull()
    }

    fun models(ctx: Context): List<AnkiModel> {
        val out = ArrayList<AnkiModel>()
        ctx.contentResolver.query(Uri.parse(BASE + "models"), null, null, null, null)?.use { c ->
            val id = c.getColumnIndexOrThrow("_id")
            val name = c.getColumnIndexOrThrow("name")
            val fields = c.getColumnIndexOrThrow("field_names")
            while (c.moveToNext()) out.add(AnkiModel(c.getLong(id), c.getString(name), c.getString(fields).split(SEP)))
        }
        return out
    }

    /** 名称完全一致优先;其次忽略空格比较(防止全角/半角空格的差异) */
    fun findModel(list: List<AnkiModel>, name: String): AnkiModel? {
        fun bare(s: String) = s.filter { !it.isWhitespace() }
        return list.firstOrNull { it.name == name } ?: list.firstOrNull { bare(it.name) == bare(name) }
    }

    fun defaultTemplate(field: String, index: Int): String = when (field.trim().lowercase()) {
        "kanji", "expression", "word", "单词", "词", "front", "正面" -> "{expression}"
        "hiragana" -> ""
        "reading", "kana", "假名", "读音", "读法" -> "{reading}"
        "sound2", "pitch", "音调", "声调" -> "{pitch-accent-graphs-jj}"
        "meaning", "glossary", "释义", "意思", "back", "背面" -> "{glossary}"
        "jpdb", "jpdbv2" -> "{single-frequency-number-jpdbv2}"
        "bccwj" -> "{single-frequency-number-bccwj}"
        "cc100" -> "{single-frequency-number-cc100}"
        "sound", "audio", "发音", "音频" -> "{audio}"
        "sentence", "例句" -> "{sentence}"
        else -> if (index == 0) "{expression}" else ""
    }

    fun mapping(ctx: Context, model: AnkiModel): LinkedHashMap<String, String> {
        val saved = try {
            JSONObject(sp(ctx).getString("map:" + model.name, "{}")!!)
        } catch (e: Exception) {
            JSONObject()
        }
        val out = LinkedHashMap<String, String>()
        model.fields.forEachIndexed { i, f -> out[f] = if (saved.has(f)) saved.getString(f) else defaultTemplate(f, i) }
        return out
    }

    fun setMapping(ctx: Context, model: String, field: String, template: String) {
        val o = try {
            JSONObject(sp(ctx).getString("map:$model", "{}")!!)
        } catch (e: Exception) {
            JSONObject()
        }
        o.put(field, template)
        put(ctx, "map:$model", o.toString())
    }

    private fun bare(s: String) = s.lowercase().filter { Character.isLetterOrDigit(it) }

    /** 按词典名找词频,如 jpdbv2 → 名称里带 JPDB 的词频词典 */
    fun frequencyOf(want: String, freqs: JSONObject): String {
        var w = bare(want)
        val names = freqs.keys().asSequence().toList()
        var hit = names.firstOrNull { bare(it).contains(w) }
        if (hit == null) {
            w = w.replace(Regex("v\\d+$"), "")
            if (w.isNotEmpty()) hit = names.firstOrNull { bare(it).contains(w) }
        }
        return if (hit == null) "" else freqs.optString(hit)
    }

    fun render(template: String, values: Map<String, String>, freqs: JSONObject): String =
        Regex("\\{([^{}]+)\\}").replace(template) { m ->
            val k = m.groupValues[1]
            if (k.startsWith("single-frequency-number-")) frequencyOf(k.removePrefix("single-frequency-number-"), freqs)
            else values[k] ?: ""
        }

    fun isDuplicate(ctx: Context, model: AnkiModel, first: String): Boolean {
        if (first.isEmpty()) return false
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("*", "\\*").replace("_", "\\_")
        val q = "\"" + esc(model.fields[0]) + ":" + esc(first) + "\" \"note:" + esc(model.name) + "\""
        return try {
            ctx.contentResolver.query(Uri.parse(BASE + "notes"), arrayOf("_id"), q, null, null)?.use { it.count > 0 } ?: false
        } catch (e: Exception) {
            false
        }
    }

    /** 把文件交给 AnkiDroid 的媒体库,返回它实际保存的文件名 */
    fun addMedia(ctx: Context, file: File, preferred: String): String? = try {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
        ctx.grantUriPermission(PKG, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val v = ContentValues()
        v.put("file_uri", uri.toString())
        v.put("preferred_name", preferred.replace(" ", "_"))
        val r = ctx.contentResolver.insert(Uri.parse(BASE + "media"), v)
        ctx.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        r?.lastPathSegment
    } catch (e: Exception) {
        null
    }

    fun addNote(ctx: Context, model: AnkiModel, deck: String, fields: List<String>): Boolean {
        val deckId = ensureDeck(ctx, deck) ?: return false
        val v = ContentValues()
        v.put("mid", model.id)
        v.put("flds", fields.joinToString(SEP))
        v.put("tags", tags(ctx).trim())
        val note = ctx.contentResolver.insert(Uri.parse(BASE + "notes"), v) ?: return false
        // 新笔记默认进模型的默认牌组,逐张挪到指定牌组
        val cards = Uri.withAppendedPath(note, "cards")
        ctx.contentResolver.query(cards, null, null, null, null)?.use { c ->
            val ord = c.getColumnIndexOrThrow("ord")
            while (c.moveToNext()) {
                val cv = ContentValues()
                cv.put("deck_id", deckId)
                ctx.contentResolver.update(Uri.withAppendedPath(cards, c.getString(ord)), cv, null, null)
            }
        }
        return true
    }
}
