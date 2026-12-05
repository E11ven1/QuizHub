package com.quizhub.app.ui

import android.content.Context
import android.view.View
import androidx.core.content.ContextCompat
import com.quizhub.app.R

/** 语义色板：真正的颜色在 colors.xml / values-night 里，这里只做取值。 */
object C {
    fun bg(ctx: Context): Int = color(ctx, R.color.ui_bg)
    fun surface(ctx: Context): Int = color(ctx, R.color.ui_surface)
    fun surface2(ctx: Context): Int = color(ctx, R.color.ui_surface_2)
    fun text(ctx: Context): Int = color(ctx, R.color.ui_text)
    fun text2(ctx: Context): Int = color(ctx, R.color.ui_text2)
    fun text3(ctx: Context): Int = color(ctx, R.color.ui_text3)
    fun border(ctx: Context): Int = color(ctx, R.color.ui_border)
    fun primary(ctx: Context): Int = color(ctx, R.color.ui_primary)
    fun primarySoft(ctx: Context): Int = color(ctx, R.color.ui_primary_soft)
    fun success(ctx: Context): Int = color(ctx, R.color.ui_success)
    fun successSoft(ctx: Context): Int = color(ctx, R.color.ui_success_soft)
    fun error(ctx: Context): Int = color(ctx, R.color.ui_error)
    fun errorSoft(ctx: Context): Int = color(ctx, R.color.ui_error_soft)
    fun warn(ctx: Context): Int = color(ctx, R.color.ui_warn)
    fun warnSoft(ctx: Context): Int = color(ctx, R.color.ui_warn_soft)

    private fun color(ctx: Context, id: Int): Int = ContextCompat.getColor(ctx, id)
}

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dp(value: Int): Int = dp(value.toFloat())

/** 给普通 View 加一个圆角水波纹背景（用来做 chip / 卡片按钮）。 */
fun View.rippleBackground(
    fill: Int,
    radiusPx: Float,
    strokeColor: Int = 0,
    strokeWidth: Int = 0
) {
    val shape = android.graphics.drawable.GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radiusPx
        if (strokeColor != 0 && strokeWidth > 0) setStroke(strokeWidth, strokeColor)
    }
    val mask = android.graphics.drawable.GradientDrawable().apply {
        setColor(android.graphics.Color.WHITE)
        cornerRadius = radiusPx
    }
    background = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x22000000),
        shape,
        mask
    )
}
