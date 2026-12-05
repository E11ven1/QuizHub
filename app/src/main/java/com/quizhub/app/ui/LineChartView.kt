package com.quizhub.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/** 折线图：用来画「近 7 天正确率」这类 0~100% 的趋势。 */
class LineChartView(ctx: Context) : View(ctx) {

    var values: List<Float> = emptyList()   // 0f..1f，null 用 -1 表示没有数据
    var labels: List<String> = emptyList()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.primary(context)
        style = Paint.Style.STROKE
        strokeWidth = context.dp(2f).toFloat()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.primary(context) }
    private val dotHole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.surface(context) }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.border(context)
        strokeWidth = context.dp(1f).toFloat()
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.text3(context)
        textSize = context.dp(10f).toFloat()
        textAlign = Paint.Align.CENTER
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.text3(context)
        textSize = context.dp(9f).toFloat()
        textAlign = Paint.Align.RIGHT
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            resolveSize(context.dp(150f), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = context.dp(34f).toFloat()
        val right = width - context.dp(10f).toFloat()
        val top = context.dp(10f).toFloat()
        val bottom = height - context.dp(20f).toFloat()
        if (right <= left || bottom <= top) return

        // 三条参考线 0% / 50% / 100%
        for (level in 0..2) {
            val y = bottom - (bottom - top) * level / 2f
            canvas.drawLine(left, y, right, y, gridPaint)
            canvas.drawText("${level * 50}%", left - context.dp(6f), y + context.dp(3f), axisPaint)
        }

        val n = values.size
        if (n == 0) return
        val step = if (n > 1) (right - left) / (n - 1) else 0f
        val points = ArrayList<android.graphics.PointF>()
        for ((i, v) in values.withIndex()) {
            if (v < 0f) continue
            val x = left + step * i
            val y = bottom - (bottom - top) * v.coerceIn(0f, 1f)
            points.add(android.graphics.PointF(x, y))
        }

        if (points.size >= 2) {
            val path = Path()
            path.moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val cur = points[i]
                val midX = (prev.x + cur.x) / 2f
                path.cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
            }
            canvas.drawPath(path, linePaint)
        }
        for (p in points) {
            canvas.drawCircle(p.x, p.y, context.dp(4.5f).toFloat(), dotPaint)
            canvas.drawCircle(p.x, p.y, context.dp(2f).toFloat(), dotHole)
        }

        for ((i, label) in labels.withIndex()) {
            if (i >= n) break
            val x = left + step * i
            canvas.drawText(label, x, (height - context.dp(4f)).toFloat(), textPaint)
        }
    }

    fun submit(values: List<Float>, labels: List<String>) {
        this.values = values
        this.labels = labels
        invalidate()
    }
}
