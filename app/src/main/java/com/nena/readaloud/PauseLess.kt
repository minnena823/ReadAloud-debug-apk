package com.nena.readaloud

import android.content.Context

/**
 * 朗读停顿,五档:很短、较短、标准、较长、很长。
 *
 * 朗读时一句话会在逗号、顿号处切开分别合成,每一小段音频末尾都带着音库自己的静音,
 * 所以逗号、顿号的停顿由这里统一收到固定长度;句号、问号等保留音库原有的停顿,
 * 只在「很短」「较短」时缩短,「较长」「很长」时加长。
 */
object PauseLess {
    val names = arrayOf("很短", "较短", "标准", "较长", "很长")
    private const val STANDARD = 2
    /** 系统朗读引擎在逗号处自带的停顿,约数 */
    private const val SYSTEM_BASE = 140

    // 各档的停顿,单位毫秒(语速 1.0 时)。
    private val DUN = intArrayOf(40, 60, 140, 250, 380)
    private val COMMA = intArrayOf(60, 90, 200, 350, 540)
    private val COLON = intArrayOf(80, 130, 280, 450, 660)
    private val STRONG = intArrayOf(120, 200)
    private val EXTRA = floatArrayOf(0f, 0f, 0f, 0.6f, 1.2f)

    private const val WEAK = "，,、；;：:"
    private const val CLOSE = "」』”’）)】》〉\"'"
    private const val QUIET = 0.004f

    /** 存储沿用原来的两个字段,每本书单独保存的设置照常可用。 */
    fun level(): Int {
        val c = Voices.appCtx ?: return STANDARD
        val less = c.getSharedPreferences("voices", Context.MODE_PRIVATE).getBoolean("pause_less", false)
        val v = Voices.pauseScale()
        return when {
            less -> if (v < 0f) 0 else 1
            v < 0.3f -> 2
            v < 1.1f -> 3
            else -> 4
        }
    }

    fun pick(ctx: Context, i: Int) {
        Voices.setPauseScale(ctx, if (i == 0) -1f else EXTRA[i.coerceIn(0, 4)])
        set(ctx, i < STANDARD)
    }

    fun on(): Boolean = level() < STANDARD

    fun set(ctx: Context, v: Boolean) {
        ctx.getSharedPreferences("voices", Context.MODE_PRIVATE).edit().putBoolean("pause_less", v).apply()
    }

    fun weakMs(c: Char): Int {
        val l = level()
        return when (c) {
            '、' -> DUN[l]
            '，', ',' -> COMMA[l]
            else -> COLON[l]
        }
    }

    /** 这一小段末尾的弱标点;不是弱标点结尾,或已到段末时返回 null。 */
    private fun weakEnd(piece: String, endOfPara: Boolean): Char? {
        if (endOfPara) return null
        val c = piece.lastOrNull { !it.isWhitespace() && CLOSE.indexOf(it) < 0 } ?: return null
        return if (WEAK.indexOf(c) >= 0) c else null
    }

    private fun rate(speed: Float) = speed.coerceIn(0.6f, 2.5f)

    /** 音频末尾再补多少毫秒。逗号、顿号的长度已在 shape 里定好,不再补。 */
    fun pad(piece: String, endOfPara: Boolean, speed: Float): Float =
        if (weakEnd(piece, endOfPara) != null) 0f
        else Sent.pauseMs(piece, endOfPara) * EXTRA[level()] / rate(speed)

    /** 系统自带朗读引擎的音频拿不到,只能在后面加停顿,不能减。 */
    fun systemPad(piece: String, endOfPara: Boolean, speed: Float): Long {
        val c = weakEnd(piece, endOfPara)
        val ms = if (c == null) pad(piece, endOfPara, speed)
        else if (level() >= STANDARD) (weakMs(c) - SYSTEM_BASE).coerceAtLeast(0) / rate(speed) else 0f
        return ms.toLong().coerceAtLeast(if (level() < STANDARD) 1L else 30L)
    }

    fun shape(x: FloatArray, sr: Int, piece: String, endOfPara: Boolean, speed: Float): FloatArray {
        var b = x.size
        while (b > 0 && Math.abs(x[b - 1]) < QUIET) b--
        if (b == 0) return x
        var a = 0
        while (a < b && Math.abs(x[a]) < QUIET) a++
        a = maxOf(0, a - sr * 30 / 1000)
        val l = level()
        val weak = weakEnd(piece, endOfPara)
        val ms = when {
            weak != null -> weakMs(weak)
            l < STANDARD -> STRONG[l] + if (endOfPara) 100 else 0
            else -> -1
        }
        // 至少留 30 毫秒,免得切掉尾音。
        val end = if (ms < 0) x.size else b + (sr * maxOf(ms / rate(speed), 30f) / 1000f).toInt()
        // 短句会和后一句合在一起合成,中间的逗号、顿号停顿也按同一标准收短。
        val inner = piece.trimEnd { it.isWhitespace() || CLOSE.indexOf(it) >= 0 }.dropLast(1).filter { WEAK.indexOf(it) >= 0 }
        val body = x.copyOfRange(a, end)
        if (inner.isEmpty()) return body
        val cap = (sr * inner.maxOf { weakMs(it) } / rate(speed) / 1000f).toInt()
        return squeeze(body, b - a, sr, cap)
    }

    /** 把 [0, voiced) 里超过 cap 的静音缩到 cap,两侧各留一半。 */
    private fun squeeze(x: FloatArray, voiced: Int, sr: Int, cap: Int): FloatArray {
        val out = FloatArray(x.size)
        var n = 0
        var i = 0
        val least = maxOf(cap, sr * 40 / 1000)
        while (i < x.size) {
            var j = i
            while (j < voiced && Math.abs(x[j]) < QUIET) j++
            val len = j - i
            if (i > 0 && len > least) {
                val left = least / 2
                val right = least - left
                System.arraycopy(x, i, out, n, left)
                System.arraycopy(x, j - right, out, n + left, right)
                n += least
                i = j
            } else {
                val e = maxOf(j, i + 1)
                System.arraycopy(x, i, out, n, e - i)
                n += e - i
                i = e
            }
        }
        return out.copyOf(n)
    }
}
