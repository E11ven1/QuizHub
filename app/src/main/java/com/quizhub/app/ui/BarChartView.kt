package com.quizhub.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import com.quizhub.app.ui.C
import com.quizhub.app.ui.dp

/** 近 N 天做题量柱状图（纯 Canvas 绘制，不引第三方图表库）。 */
class BarChartView(ctx: Context) : View(ctx) {

    var values: List<Int> = emptyList()
    var labels: List<String> = emptyList()

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.primary(context) }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.border(context) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.text3(context)
        textSize = context.dp(10f).toFloat()
        textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.text2(context)
        textSize = context.dp(9.5f).toFloat()
        textAlign = Paint.Align.CENTER
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = context.dp(120f)
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(h, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return
        val count = values.size
        val gap = context.dp(8f).toFloat()
        val barWidth = ((width - gap * (count + 1)) / count).coerceAtLeast(context.dp(6f).toFloat())
        val labelH = context.dp(16f).toFloat()
        val topPad = context.dp(16f).toFloat()
        val chartBottom = height - labelH
        val usable = (chartBottom - topPad).coerceAtLeast(context.dp(10f).toFloat())
        val max = values.maxOrNull()?.coerceAtLeast(1) ?: 1

        for (i in 0 until count) {
            val left = gap + i * (barWidth + gap)
            val value = values[i]
            val barH = if (value == 0) context.dp(3f).toFloat()
            else (usable * value.toFloat() / max).coerceAtLeast(context.dp(6f).toFloat())
            val top = chartBottom - barH
            val rect = RectF(left, top, left + barWidth, chartBottom)
            val radius = minOf(barWidth / 2, context.dp(6f).toFloat())
            canvas.drawRoundRect(rect, radius, radius, if (value == 0) emptyPaint else barPaint)
            if (value > 0) {
                canvas.drawText("$value", rect.centerX(), top - context.dp(4f), valuePaint)
            }
            if (i < labels.size) {
                canvas.drawText(labels[i], left + barWidth / 2, (height - context.dp(3f)).toFloat(), textPaint)
            }
        }
    }

    fun setData(values: List<Int>, labels: List<String>) {
        this.values = values
        this.labels = labels
        invalidate()
    }
}
