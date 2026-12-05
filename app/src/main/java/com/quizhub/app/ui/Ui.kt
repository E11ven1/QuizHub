package com.quizhub.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.quizhub.app.R

/** 程序化 UI 的构件库：统一圆角、间距、颜色，避免每个页面各写一套。 */
object Ui {

    // ---------- 基础 ----------

    fun text(
        ctx: Context,
        value: CharSequence,
        sizeSp: Float = 15f,
        color: Int = C.text(ctx),
        bold: Boolean = false,
        lineSpacing: Float = 1.25f
    ): TextView {
        val tv = TextView(ctx)
        tv.text = value
        tv.setTextSize(sizeSp)
        tv.setTextColor(color)
        tv.setLineSpacing(0f, lineSpacing)
        if (bold) tv.typeface = Typeface.DEFAULT_BOLD
        tv.includeFontPadding = false
        return tv
    }

    fun column(ctx: Context, padding: Int = 0): LinearLayout {
        val ll = LinearLayout(ctx)
        ll.orientation = LinearLayout.VERTICAL
        ll.setPadding(padding, padding, padding, padding)
        return ll
    }

    fun row(ctx: Context, gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout {
        val ll = LinearLayout(ctx)
        ll.orientation = LinearLayout.HORIZONTAL
        ll.gravity = gravity
        return ll
    }

    fun vspace(ctx: Context, dp: Int): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(1, ctx.dp(dp))
        return v
    }

    fun hspace(ctx: Context, dp: Int): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(ctx.dp(dp), 1)
        return v
    }

    fun divider(ctx: Context): View {
        val v = View(ctx)
        v.setBackgroundColor(C.border(ctx))
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(1f)).apply {
            topMargin = ctx.dp(12f)
            bottomMargin = ctx.dp(12f)
        }
        return v
    }

    fun card(ctx: Context, padding: Int = 16, onClick: (() -> Unit)? = null): MaterialCardView {
        val card = MaterialCardView(ctx)
        card.radius = ctx.dp(20f).toFloat()
        card.cardElevation = 0f
        card.strokeWidth = ctx.dp(1f)
        card.strokeColor = C.border(ctx)
        card.setCardBackgroundColor(C.surface(ctx))
        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = ctx.dp(14f) }
        val body = column(ctx, ctx.dp(padding))
        card.addView(body)
        if (onClick != null) card.setOnClickListener { onClick() }
        return card
    }

    /** 卡片里放内容：返回卡片，body 通过 tag 拿。 */
    class CardBody(val card: MaterialCardView) {
        val body: LinearLayout = card.getChildAt(0) as LinearLayout
    }

    fun cardWithBody(ctx: Context, padding: Int = 16): CardBody {
        val c = card(ctx, padding)
        return CardBody(c)
    }

    // ---------- 按钮 ----------

    fun primaryButton(ctx: Context, label: String, onClick: () -> Unit): MaterialButton =
        materialButton(ctx, label, C.primary(ctx), 0xFFFFFFFF.toInt(), onClick)

    fun secondaryButton(ctx: Context, label: String, onClick: () -> Unit): MaterialButton =
        materialButton(ctx, label, C.primarySoft(ctx), C.primary(ctx), onClick)

    fun dangerButton(ctx: Context, label: String, onClick: () -> Unit): MaterialButton =
        materialButton(ctx, label, C.errorSoft(ctx), C.error(ctx), onClick)

    fun materialButton(ctx: Context, label: String, bg: Int, fg: Int, onClick: () -> Unit): MaterialButton {
        val b = MaterialButton(ctx)
        b.text = label
        b.isAllCaps = false
        b.textSize = 15f
        b.cornerRadius = ctx.dp(16f)
        b.backgroundTintList = ColorStateList.valueOf(bg)
        b.setTextColor(fg)
        b.insetTop = 0
        b.insetBottom = 0
        b.minHeight = 0
        b.minimumHeight = 0
        b.stateListAnimator = null
        b.elevation = 0f
        b.minHeight = ctx.dp(50f)
        b.setPadding(ctx.dp(12f), ctx.dp(12f), ctx.dp(12f), ctx.dp(12f))
        // 高度用 wrap_content + minHeight：小米/红米开大字体时按钮不会被裁
        b.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = ctx.dp(8f) }
        b.setOnClickListener { onClick() }
        return b
    }

    /** 小号文字按钮（不带背景）。 */
    fun textButton(ctx: Context, label: String, color: Int = C.primary(ctx), onClick: () -> Unit): TextView {
        val tv = text(ctx, label, 13.5f, color, true)
        tv.setPadding(ctx.dp(8f), ctx.dp(6f), ctx.dp(8f), ctx.dp(6f))
        tv.setOnClickListener { onClick() }
        tv.isClickable = true
        return tv
    }

    // ---------- 图标 ----------

    fun icon(ctx: Context, resId: Int, tint: Int = C.text2(ctx), sizeDp: Int = 22, onClick: (() -> Unit)? = null): ImageView {
        val iv = ImageView(ctx)
        iv.setImageResource(resId)
        iv.imageTintList = ColorStateList.valueOf(tint)
        val lp = LinearLayout.LayoutParams(ctx.dp(sizeDp), ctx.dp(sizeDp))
        iv.layoutParams = lp
        if (onClick != null) {
            iv.setPadding(ctx.dp(6f), ctx.dp(6f), ctx.dp(6f), ctx.dp(6f))
            iv.setOnClickListener { onClick() }
            iv.isClickable = true
        }
        return iv
    }

    // ---------- Chip ----------

    fun chip(ctx: Context, label: String, selected: Boolean, onClick: () -> Unit): TextView {
        val tv = text(
            ctx, label, 13.5f,
            if (selected) 0xFFFFFFFF.toInt() else C.text2(ctx),
            bold = selected
        )
        tv.gravity = Gravity.CENTER
        tv.setPadding(ctx.dp(16f), ctx.dp(9f), ctx.dp(16f), ctx.dp(9f))
        tv.rippleBackground(
            fill = if (selected) C.primary(ctx) else C.surface(ctx),
            radiusPx = ctx.dp(999f).toFloat(),
            strokeColor = if (selected) 0 else C.border(ctx),
            strokeWidth = ctx.dp(1f)
        )
        tv.setOnClickListener { onClick() }
        tv.isClickable = true
        tv.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = ctx.dp(8f) }
        return tv
    }

    /** 分段选择器（统计口径、看答案时机）。 */
    fun segmented(
        ctx: Context,
        labels: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit
    ): LinearLayout {
        val wrap = row(ctx)
        wrap.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(C.surface2(ctx))
            cornerRadius = ctx.dp(14f).toFloat()
        }
        wrap.setPadding(ctx.dp(4f), ctx.dp(4f), ctx.dp(4f), ctx.dp(4f))
        labels.forEachIndexed { i, label ->
            val tv = text(
                ctx, label, 13f,
                if (i == selectedIndex) C.primary(ctx) else C.text2(ctx),
                bold = i == selectedIndex
            )
            tv.gravity = Gravity.CENTER
            tv.setPadding(0, ctx.dp(8f), 0, ctx.dp(8f))
            if (i == selectedIndex) {
                tv.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(C.surface(ctx))
                    cornerRadius = ctx.dp(11f).toFloat()
                    setStroke(ctx.dp(1f), C.primarySoft(ctx))
                }
            }
            tv.setOnClickListener { onSelect(i) }
            wrap.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        return wrap
    }

    // ---------- 结构 ----------

    fun toolbar(
        ctx: Context,
        title: String,
        onBack: (() -> Unit)? = null,
        actions: List<View> = emptyList()
    ): LinearLayout {
        val bar = row(ctx)
        bar.setPadding(ctx.dp(12f), ctx.dp(10f), ctx.dp(8f), ctx.dp(6f))
        if (onBack != null) {
            bar.addView(icon(ctx, R.drawable.ic_back, C.text(ctx), 24, onBack))
        } else {
            bar.addView(hspace(ctx, 4))
        }
        val tv = text(ctx, title, 18f, C.text(ctx), true)
        tv.maxLines = 1
        tv.ellipsize = TextUtils.TruncateAt.END
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.leftMargin = ctx.dp(4f)
        bar.addView(tv, lp)
        for (a in actions) bar.addView(a)
        return bar
    }

    fun sectionHeader(ctx: Context, title: String, actionLabel: String? = null, onAction: (() -> Unit)? = null): LinearLayout {
        val row = row(ctx)
        row.setPadding(0, ctx.dp(12f), 0, ctx.dp(8f))
        val tv = text(ctx, title, 15.5f, C.text(ctx), true)
        row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (actionLabel != null) {
            if (onAction != null) {
                row.addView(textButton(ctx, actionLabel, C.primary(ctx), onAction))
            } else {
                row.addView(Ui.text(ctx, actionLabel, 12f, C.text3(ctx)))
            }
        }
        return row
    }

    fun badge(ctx: Context, label: String, fg: Int, bg: Int): TextView {
        val tv = text(ctx, label, 11f, fg, true)
        tv.setPadding(ctx.dp(8f), ctx.dp(3f), ctx.dp(8f), ctx.dp(3f))
        tv.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(bg)
            cornerRadius = ctx.dp(7f).toFloat()
        }
        tv.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = ctx.dp(6f) }
        return tv
    }

    class ScrollPane(val scroll: ScrollView, val body: LinearLayout)

    fun scrollPane(ctx: Context, paddingH: Int = 16): ScrollPane {
        val scroll = ScrollView(ctx)
        scroll.isFillViewport = true
        scroll.clipToPadding = false
        val body = column(ctx)
        body.setPadding(ctx.dp(paddingH.toFloat()), ctx.dp(6f), ctx.dp(paddingH.toFloat()), ctx.dp(28f))
        scroll.addView(body, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        return ScrollPane(scroll, body)
    }

    fun page(ctx: Context): LinearLayout {
        val root = column(ctx)
        root.setBackgroundColor(C.bg(ctx))
        return root
    }

    fun emptyState(
        ctx: Context,
        iconRes: Int,
        title: String,
        desc: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null
    ): LinearLayout {
        val box = column(ctx)
        box.gravity = Gravity.CENTER
        box.setPadding(0, ctx.dp(72f), 0, 0)
        val ic = ImageView(ctx)
        ic.setImageResource(iconRes)
        ic.imageTintList = ColorStateList.valueOf(C.text3(ctx))
        box.addView(ic, LinearLayout.LayoutParams(ctx.dp(44f), ctx.dp(44f)).apply {
            gravity = Gravity.CENTER
        })
        val t = text(ctx, title, 16f, C.text(ctx), true)
        t.gravity = Gravity.CENTER
        t.setPadding(0, ctx.dp(14f), 0, 0)
        box.addView(t)
        val d = text(ctx, desc, 13f, C.text2(ctx))
        d.gravity = Gravity.CENTER
        d.setPadding(ctx.dp(24f), ctx.dp(8f), ctx.dp(24f), 0)
        box.addView(d)
        if (actionLabel != null && onAction != null) {
            val b = primaryButton(ctx, actionLabel, onAction)
            b.layoutParams = LinearLayout.LayoutParams(ctx.dp(180f), ctx.dp(44f)).apply {
                gravity = Gravity.CENTER
                topMargin = ctx.dp(20f)
            }
            box.addView(b)
        }
        return box
    }

    // ---------- 输入框 ----------

    fun editText(
        ctx: Context,
        hint: String,
        value: String = "",
        multiline: Boolean = false,
        numeric: Boolean = false,
        minLines: Int = 1
    ): EditText {
        val e = EditText(ctx)
        e.hint = hint
        e.setText(value)
        e.setTextSize(15f)
        e.setTextColor(C.text(ctx))
        e.setHintTextColor(C.text3(ctx))
        e.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(C.surface2(ctx))
            cornerRadius = ctx.dp(12f).toFloat()
            setStroke(ctx.dp(1f), C.border(ctx))
        }
        e.setPadding(ctx.dp(14f), ctx.dp(12f), ctx.dp(14f), ctx.dp(12f))
        if (multiline) {
            e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            e.minLines = minLines
            e.gravity = Gravity.TOP or Gravity.START
            e.imeOptions = EditorInfo.IME_FLAG_NO_ENTER_ACTION
        }
        if (numeric) {
            e.inputType = InputType.TYPE_CLASS_NUMBER
        }
        return e
    }

    // ---------- 弹窗 ----------

    fun toast(ctx: Context, msg: String) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }

    fun confirm(
        ctx: Context,
        title: String,
        message: String,
        positive: String = "确定",
        negative: String = "取消",
        danger: Boolean = false,
        onConfirm: () -> Unit
    ) {
        val builder = MaterialAlertDialogBuilder(ctx).setTitle(title).setMessage(message)
        builder.setPositiveButton(positive) { _, _ -> onConfirm() }
        builder.setNegativeButton(negative, null)
        val dialog = builder.show()
        if (danger) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(C.error(ctx))
        }
    }

    fun input(
        ctx: Context,
        title: String,
        hint: String,
        value: String = "",
        multiline: Boolean = false,
        onOk: (String) -> Unit
    ) {
        val wrap = column(ctx, ctx.dp(20f))
        val e = editText(ctx, hint, value, multiline, minLines = if (multiline) 5 else 1)
        wrap.addView(e, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (multiline) ctx.dp(140f) else ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(wrap)
            .setPositiveButton("确定") { _, _ -> onOk(e.text.toString()) }
            .setNegativeButton("取消", null)
            .show()
    }

    fun choose(ctx: Context, title: String, items: List<String>, onPick: (Int) -> Unit) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, which -> onPick(which) }
            .setNegativeButton("取消", null)
            .show()
    }

    fun actions(ctx: Context, title: String, items: List<Pair<String, () -> Unit>>) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton("取消", null)
            .show()
    }

    fun progress(ctx: Context, message: String): AlertDialog {
        val wrap = row(ctx)
        wrap.setPadding(ctx.dp(24f), ctx.dp(24f), ctx.dp(24f), ctx.dp(24f))
        val bar = android.widget.ProgressBar(ctx)
        wrap.addView(bar)
        val tv = text(ctx, message, 14f, C.text2(ctx))
        tv.setPadding(ctx.dp(16f), 0, 0, 0)
        wrap.addView(tv)
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setView(wrap)
            .setCancelable(false)
            .create()
        dialog.show()
        return dialog
    }

    /** 底部动作条（长按菜单）。 */
    fun sheetActions(ctx: Context, title: String, items: List<Pair<String, () -> Unit>>) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .show()
    }
}
