package com.quizhub.app.ui.screens

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.ImportResult
import com.quizhub.app.data.Model
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/** 导入完成：给个明确的收尾，别让用户猜导入到哪了。 */
class ImportedScreen(nav: Nav, private val result: ImportResult) : Screen(nav) {

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(Ui.toolbar(ctx, "导入完成", { nav.switchTab(1) }))

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val icon = Ui.icon(ctx, R.drawable.ic_check, C.success(ctx), 56)
        icon.layoutParams = LinearLayout.LayoutParams(ctx.dp(56f), ctx.dp(56f)).apply {
            gravity = Gravity.CENTER
            topMargin = ctx.dp(28f)
        }
        body.addView(icon)

        val title = Ui.text(ctx, "导入成功", 20f, C.text(ctx), true)
        title.gravity = Gravity.CENTER
        title.setPadding(0, ctx.dp(16f), 0, 0)
        body.addView(title)

        val book = Model.getBook(result.bookId)
        val sub = Ui.text(ctx, "《${book?.title ?: "题库"}》", 13f, C.text2(ctx))
        sub.gravity = Gravity.CENTER
        sub.setPadding(0, ctx.dp(6f), 0, 0)
        body.addView(sub)

        val card = Ui.card(ctx, 16)
        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = ctx.dp(20f) }
        val cb = card.getChildAt(0) as LinearLayout
        val row = Ui.row(ctx)
        row.addView(cell(ctx, "${result.total}", "题目"))
        row.addView(cell(ctx, "${result.groupCount}", "分组"))
        row.addView(cell(ctx, "${result.needsFix}", "待修正"))
        cb.addView(row)
        if (result.needsFix > 0) {
            cb.addView(
                Ui.text(
                    ctx,
                    "有 ${result.needsFix} 道题缺答案或缺选项，已标为「待修正」，可在题目列表里逐题修正。",
                    11.5f, C.warn(ctx), false, 1.5f
                ).apply { setPadding(0, ctx.dp(12f), 0, 0) }
            )
        }
        body.addView(card)

        body.addView(Ui.primaryButton(ctx, "开始练习") {
            nav.replaceTop(GroupsScreen(nav, result.bookId))
        })
        body.addView(Ui.secondaryButton(ctx, "查看题库") {
            nav.switchTab(1)
        })
        return root
    }

    private fun cell(ctx: Context, value: String, label: String): View {
        val col = Ui.column(ctx)
        val v = Ui.text(ctx, value, 22f, C.text(ctx), true)
        v.gravity = Gravity.CENTER
        val l = Ui.text(ctx, label, 11f, C.text3(ctx))
        l.gravity = Gravity.CENTER
        l.setPadding(0, ctx.dp(4f), 0, 0)
        col.addView(v)
        col.addView(l)
        col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        return col
    }
}
