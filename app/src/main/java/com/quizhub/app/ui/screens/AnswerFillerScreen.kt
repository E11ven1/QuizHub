package com.quizhub.app.ui.screens

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.Model
import com.quizhub.app.data.PdfBook
import com.quizhub.app.data.Rules
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/**
 * 补答案：PDF 没有答案表、或答案表对不齐时，在这里补齐。
 * 两种补法：逐题点选项；或把答案整段粘进来（支持 1.A 2.B 或纯 ABCD 串）。
 */
class AnswerFillerScreen(nav: Nav, private val bookId: Long) : Screen(nav) {

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        val book = Model.getBook(bookId)
        root.addView(Ui.toolbar(ctx, "补答案 · ${book?.title ?: ""}", { nav.pop() }))

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val missing = Model.listMissingAnswers(bookId)
        val total = Model.questionCount(bookId)

        val card = Ui.card(ctx, 16)
        card.setCardBackgroundColor(C.primarySoft(ctx))
        card.strokeWidth = 0
        val cb = card.getChildAt(0) as LinearLayout
        cb.addView(
            Ui.text(ctx, "${missing.size} / $total 题缺答案", 17f, C.text(ctx), true)
        )
        cb.addView(
            Ui.text(
                ctx,
                "逐题点选项即可；也可以把答案表整段粘进来，按题号或按顺序自动填。",
                12f, C.text2(ctx), false, 1.5f
            ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        )
        cb.addView(Ui.secondaryButton(ctx, "批量粘贴答案…") { batch(ctx) })
        body.addView(card)

        if (missing.isEmpty()) {
            body.addView(
                Ui.emptyState(
                    ctx, R.drawable.ic_check, "答案都齐了",
                    "这本题库没有缺答案的题"
                )
            )
            return root
        }

        body.addView(Ui.sectionHeader(ctx, "待补题目", "${missing.size} 题"))
        for ((i, q) in missing.withIndex()) {
            body.addView(questionRow(ctx, i + 1, q.id, q.stem, q.options.size))
        }
        return root
    }

    private fun questionRow(ctx: Context, number: Int, questionId: Long, stem: String, optionCount: Int): View {
        val card = Ui.card(ctx, 14)
        val body = card.getChildAt(0) as LinearLayout

        val head = Ui.row(ctx)
        head.addView(
            Ui.text(ctx, "$number", 12f, C.text3(ctx), true).apply { setPadding(0, 0, ctx.dp(8f), 0) }
        )
        val text = Ui.text(ctx, stem.ifBlank { "（无题干）" }, 13.5f, C.text(ctx), false, 1.4f)
        text.maxLines = 2
        text.ellipsize = TextUtils.TruncateAt.END
        head.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(head)

        val row = Ui.row(ctx)
        row.setPadding(ctx.dp(20f), ctx.dp(8f), 0, 0)
        val count = optionCount.coerceAtLeast(2).coerceAtMost(6)
        for (i in 0 until count) {
            val chip = Ui.text(ctx, Rules.letter(i), 13f, C.text2(ctx), true)
            chip.gravity = Gravity.CENTER
            chip.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(C.surface2(ctx))
                setStroke(ctx.dp(1f), C.border(ctx))
            }
            chip.layoutParams = LinearLayout.LayoutParams(ctx.dp(38f), ctx.dp(38f)).apply {
                rightMargin = ctx.dp(8f)
            }
            chip.setOnClickListener {
                Model.fillAnswer(questionId, i)
                Ui.toast(ctx, "已设为 ${Rules.letter(i)}")
                nav.refresh()
            }
            row.addView(chip)
        }
        body.addView(row)
        return card
    }

    private fun batch(ctx: Context) {
        Ui.input(
            ctx,
            "批量补答案",
            "例：1.A 2.B 3.C，或直接粘贴 ABCDA…",
            "",
            multiline = true
        ) { text ->
            if (text.isBlank()) return@input
            val map = PdfBook.extractAnswers(listOf(text), 0)
            val applied = if (map.isNotEmpty()) {
                Model.fillAnswersByNumber(bookId, map)
            } else {
                Model.fillAnswersSequential(bookId, text)
            }
            Ui.toast(ctx, "已补 $applied 题")
            nav.refresh()
        }
    }
}
