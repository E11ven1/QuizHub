package com.quizhub.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** 环形饼图（不去重、纯 Canvas），中间显示总数。 */
class PieChartView(ctx: Context) : View(ctx) {

    data class Slice(val label: String, val value: Int, val color: Int)

    var slices: List<Slice> = emptyList()

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.surface(context) }
    private val totalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.text(context)
        textSize = context.dp(20f).toFloat()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.text3(context)
        textSize = context.dp(10f).toFloat()
        textAlign = Paint.Align.CENTER
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            resolveSize(context.dp(170f), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val total = slices.sumOf { it.value }
        val size = minOf(width, height).toFloat() - context.dp(8f)
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        val rect = RectF(left, top, left + size, top + size)

        if (total <= 0) {
            arcPaint.color = C.border(context)
            canvas.drawArc(rect, 0f, 360f, true, arcPaint)
        } else {
            var start = -90f
            for (s in slices) {
                if (s.value <= 0) continue
                val sweep = 360f * s.value / total
                arcPaint.color = s.color
                canvas.drawArc(rect, start, sweep - 1.6f, true, arcPaint)
                start += sweep
            }
        }

        // 中间挖空做成环形
        val holeR = size * 0.30f
        canvas.drawCircle(width / 2f, height / 2f, holeR, holePaint)
        canvas.drawText("$total", width / 2f, height / 2f + context.dp(6f), totalPaint)
        canvas.drawText("题", width / 2f, height / 2f + context.dp(22f), labelPaint)
    }

    fun submit(slices: List<Slice>) {
        this.slices = slices
        invalidate()
    }
}
