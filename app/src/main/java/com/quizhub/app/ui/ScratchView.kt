package com.quizhub.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View

/**
 * 草算层：手指直接在题面上勾画，底下的题目照常可见。
 *
 * - 只负责画线，不参与滚动/点选；关掉时完全透明不拦截触摸
 * - 颜色按背景亮度自动切换：浅色底用胭脂红，深色底用亮黄，保证对比度
 */
class ScratchView(ctx: Context) : View(ctx) {

    private val strokes = ArrayList<Path>()
    private var current: Path? = null
    private var lastX = 0f
    private var lastY = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.dp(3.5f).toFloat()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = if (isDarkBackground()) Color.parseColor("#FDE047") else Color.parseColor("#E11D48")
    }

    private fun isDarkBackground(): Boolean {
        val bg = C.bg(context)
        val lum = 0.299 * Color.red(bg) + 0.587 * Color.green(bg) + 0.114 * Color.blue(bg)
        return lum < 120
    }

    /** 可撤销的笔数上限：一笔 = 一次按下到抬起 */
    private val undoStack = ArrayList<Path>()
    private val maxUndo = 3

    fun clear() {
        strokes.clear()
        undoStack.clear()
        current = null
        invalidate()
    }

    /** 撤销最近一笔，最多撤销 3 笔。返回是否撤销成功。 */
    fun undo(): Boolean {
        if (undoStack.size >= maxUndo) return false
        if (strokes.isEmpty()) return false
        val last = strokes.removeAt(strokes.size - 1)
        undoStack.add(last)
        invalidate()
        return true
    }

    /** 还有几次可撤销（用于按钮文案）。 */
    fun undoLeft(): Int = maxUndo - undoStack.size

    fun isEmpty(): Boolean = strokes.isEmpty()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                val p = Path()
                p.moveTo(event.x, event.y)
                strokes.add(p)
                undoStack.clear()
                current = p
                lastX = event.x
                lastY = event.y
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val p = current ?: return true
                // 用二次贝塞尔把折线画圆滑
                p.quadTo(lastX, lastY, (lastX + event.x) / 2f, (lastY + event.y) / 2f)
                lastX = event.x
                lastY = event.y
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                current?.lineTo(event.x, event.y)
                current = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (path in strokes) canvas.drawPath(path, paint)
    }
}
