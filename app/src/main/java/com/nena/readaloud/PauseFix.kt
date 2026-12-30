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
        val scale = Voices.pauseScale().coerceAtLeast(1f) / speed.coerceIn(0.6f, 2.5f)
        val strong = ArrayList<IntArray>()
        for (g in gaps) if (g[1] - g[0] >= 6) strong.add(g)
        val assigned = HashMap<IntArray, Int>()
        if (strong.size >= marks.size) {
            val pick = strong.sortedByDescending { it[1] - it[0] }.take(marks.size).sortedBy { it[0] }
            for ((k, g) in pick.withIndex()) {
                val d = abs((g[0] + g[1]) / 2f - (a + marks[k].first * span))
                if (d <= span * 0.15f) assigned[g] = marks[k].second
            }
        } else {
            val used = HashSet<IntArray>()
            for ((f, m) in marks) {
                var best: IntArray? = null
                var bd = Float.MAX_VALUE
                for (g in strong) {
                    if (g in used) continue
                    val d = abs((g[0] + g[1]) / 2f - (a + f * span))
                    if (d < bd) {
                        bd = d
                        best = g
                    }
                }
                if (best != null && bd <= span * 0.06f) {
                    used.add(best)
                    assigned[best] = m
                }
            }
        }
        val ops = ArrayList<IntArray>()
        val keep = sr * 50 / 1000
        for (g in gaps) {
            val have = (g[1] - g[0]) * win
            val m = assigned[g]
            if (m != null) {
                val extra = (sr * m * scale / 1000f).toInt() - have
                if (extra > sr / 50) ops.add(intArrayOf(((g[0] + g[1]) / 2) * win, 0, extra))
            } else if (have > sr * 90 / 1000) {
                val start = g[0] * win + keep / 2
                ops.add(intArrayOf(start, have - keep, 0))
            }
        }
        if (ops.isEmpty()) return x
        ops.sortBy { it[0] }
        var total2 = 0
        for (o in ops) total2 += o[2] - o[1]
        val out = FloatArray(x.size + total2)
        var src = 0
        var dst = 0
        for (o in ops) {
            val len = o[0] - src
            if (len < 0) continue
            System.arraycopy(x, src, out, dst, len)
            dst += len + o[2]
            src = o[0] + o[1]
        }
        System.arraycopy(x, src, out, dst, x.size - src)
        return out
    }
}


object ZhGuard {
    private var words: HashSet<String>? = null
    private var path = ""

    fun ok(dir: java.io.File, text: String): Boolean {
        val f = java.io.File(dir, "lexicon.txt")
        if (!f.exists()) return text.any { it in '\u4e00'..'\u9fff' }
        if (words == null || path != f.path) {
            val set = HashSet<String>()
            try {
                f.useLines { lines ->
                    for (l in lines) {
                        val w = l.substringBefore(' ').trim()
                        if (w.isNotEmpty()) set.add(w)
                    }
                }
            } catch (e: Throwable) {
            }
            words = set
            path = f.path
        }
        val w = words ?: return true
        if (w.isEmpty()) return true
        for (ch in text) if (w.contains(ch.toString())) return true
        return false
    }
}
