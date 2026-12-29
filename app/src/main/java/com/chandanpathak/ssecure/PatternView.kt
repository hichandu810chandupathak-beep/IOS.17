package com.chandanpathak.ssecure

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/** 3x3 pattern pad. Reports the dot order, e.g. "03678". */
class PatternView(context: Context, private val onDone: (String) -> Unit) : View(context) {
    private val dots = mutableListOf<Int>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF3D6BFF.toInt()
        strokeWidth = 10f
    }

    private fun x(i: Int) = width * (i % 3 * 2 + 1) / 6f
    private fun y(i: Int) = height * (i / 3 * 2 + 1) / 6f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return true
        if (event.action == MotionEvent.ACTION_DOWN) {
            parent.requestDisallowInterceptTouchEvent(true)
            dots.clear()
        }
        for (i in 0..8) {
            if (i !in dots && hypot(event.x - x(i), event.y - y(i)) < width / 9f) dots.add(i)
        }
        if (event.action == MotionEvent.ACTION_UP) {
            val result = dots.joinToString("")
            dots.clear()
            if (result.isNotEmpty()) onDone(result)
        }
        if (event.action == MotionEvent.ACTION_CANCEL) dots.clear()
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        for (i in 1 until dots.size) {
            canvas.drawLine(x(dots[i - 1]), y(dots[i - 1]), x(dots[i]), y(dots[i]), paint)
        }
        for (i in 0..8) {
            canvas.drawCircle(x(i), y(i), if (i in dots) width / 22f else width / 40f, paint)
        }
    }
}
