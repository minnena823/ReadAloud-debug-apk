package com.nena.readaloud

import android.view.MotionEvent
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

class DragSelect(
    private val rvSlop: Int,
    private val idAt: (Int) -> String?,
    private val isEdit: () -> Boolean,
    private val selected: MutableSet<String>,
    private val onChange: () -> Unit
) : RecyclerView.OnItemTouchListener {
    private var sx = 0f
    private var sy = 0f
    private var anchor = -1
    private var active = false
    private var target = true
    private var base: Set<String> = emptySet()

    private fun posAt(rv: RecyclerView, e: MotionEvent): Int {
        val v = rv.findChildViewUnder(e.x, e.y) ?: return -1
        return rv.getChildAdapterPosition(v)
    }

    private fun apply(from: Int, to: Int) {
        val s = HashSet(base)
        for (i in minOf(from, to)..maxOf(from, to)) {
            val id = idAt(i) ?: continue
            if (target) s.add(id) else s.remove(id)
        }
        selected.clear()
        selected.addAll(s)
        onChange()
    }

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        if (!isEdit()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sx = e.x
                sy = e.y
                anchor = posAt(rv, e)
                active = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!active && anchor >= 0) {
                    val dx = e.x - sx
                    val dy = e.y - sy
                    if (abs(dx) > rvSlop * 2 && abs(dx) > abs(dy) * 1.3f) {
                        active = true
                        base = HashSet(selected)
                        val id = idAt(anchor)
                        target = if (id == null) true else !selected.contains(id)
                        apply(anchor, anchor)
                        rv.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> active = false
        }
        return active
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (active) {
                    val p = posAt(rv, e)
                    if (p >= 0) apply(anchor, p)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> active = false
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}
}
