package com.nena.readaloud

import kotlin.math.abs
import kotlin.math.sqrt

object PauseFix {
    private const val WEAK = "，,、；;：:"

    private fun ms(c: Char): Int = when (c) {
        '；', ';' -> 420
        '：', ':' -> 380
        '，', ',' -> 340
        '、' -> 260
        else -> 300
    }

    fun insert(x: FloatArray, sr: Int, text: String, speed: Float): FloatArray {
        val total = text.count { it.isLetterOrDigit() }
        if (total < 4 || x.size < sr / 3) return x
        val marks = ArrayList<Pair<Float, Int>>()
        var spoken = 0
        for (ch in text) {
            if (ch.isLetterOrDigit()) spoken++
            else if (WEAK.indexOf(ch) >= 0 && spoken in 1 until total) marks.add(Pair(spoken.toFloat() / total, ms(ch)))
        }
        if (marks.isEmpty()) return x
        val win = maxOf(1, sr / 100)
        val n = x.size / win
        if (n < 30) return x
        val env = FloatArray(n)
        var peak = 0f
        for (i in 0 until n) {
            var sum = 0f
            for (k in 0 until win) {
                val v = x[i * win + k]
                sum += v * v
            }
            env[i] = sqrt(sum / win)
            if (env[i] > peak) peak = env[i]
        }
        if (peak < 1e-4f) return x
        val thr = peak * 0.05f
        var a = 0
        while (a < n && env[a] < thr) a++
        var b = n - 1
        while (b > a && env[b] < thr) b--
        if (b - a < 20) return x
        val gaps = ArrayList<IntArray>()
        var i = a
        while (i <= b) {
            if (env[i] < thr) {
                var j = i
                while (j <= b && env[j] < thr) j++
                if (j - i >= 3 && i > a + 5 && j < b - 5) gaps.add(intArrayOf(i, j))
                i = j
            } else i++
        }
        if (gaps.isEmpty()) return x
        val span = (b - a + 1).toFloat()
        val used = BooleanArray(gaps.size)
        val inserts = ArrayList<Pair<Int, Int>>()
        val scale = Voices.pauseScale() / speed.coerceIn(0.6f, 2.5f)
        for ((f, m) in marks) {
            val target = a + f * span
            var best = -1
            var bd = Float.MAX_VALUE
            for ((gi, g) in gaps.withIndex()) {
                if (used[gi]) continue
                val d = abs((g[0] + g[1]) / 2f - target)
                if (d < bd) {
                    bd = d
                    best = gi
                }
            }
            if (best < 0 || bd > span * 0.12f) continue
            used[best] = true
            val g = gaps[best]
            val have = (g[1] - g[0]) * win
            val want = (sr * m * scale / 1000f).toInt()
            val extra = want - have
            if (extra > sr / 50) inserts.add(Pair(((g[0] + g[1]) / 2) * win, extra))
        }
        if (inserts.isEmpty()) return x
        inserts.sortBy { it.first }
        var totalExtra = 0
        for (p in inserts) totalExtra += p.second
        val out = FloatArray(x.size + totalExtra)
        var src = 0
        var dst = 0
        for ((pos, extra) in inserts) {
            val len = pos - src
            System.arraycopy(x, src, out, dst, len)
            dst += len + extra
            src = pos
        }
        System.arraycopy(x, src, out, dst, x.size - src)
        return out
    }
}
