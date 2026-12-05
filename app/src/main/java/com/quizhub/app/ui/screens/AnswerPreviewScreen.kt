package com.quizhub.app.ui.screens

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.data.Model
import com.quizhub.app.data.Question
import com.quizhub.app.data.Rules
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/**
 * 识别结果的预览与修正：把 OCR 出来的答案按顺序对到缺答案的题上，
 * 逐题确认/改选，最后一次性写入。识别漏掉的题保持未选。
 */
class AnswerPreviewScreen(
    nav: Nav,
    private val bookId: Long,
    private val questions: List<Question>,
    private val detected: List<Int>
) : Screen(nav) {

    private val picked = HashMap<Long, Int>()
    private var applied = false

    override fun createView(ctx: Context): View {
        for ((i, q) in questions.withIndex()) {
            // 选项不全的题（只有 3 个选项）填不了 D，先跳过，等补选项
            if (i < detected.size && detected[i] in q.options.indices) picked[q.id] = detected[i]
        }

        val root = Ui.page(ctx)
        val book = Model.getBook(bookId)
        root.addView(
            Ui.toolbar(
                ctx, "确认答案 · ${book?.title ?: ""}", { nav.pop() },
                listOf(
                    Ui.icon(ctx, com.quizhub.app.R.drawable.ic_close, C.text2(ctx), 22) {
                        picked.clear()
                        nav.refresh()
                    }
                )
            )
        )

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val hit = picked.size
        val card = Ui.card(ctx, 16)
        card.setCardBackgroundColor(C.primarySoft(ctx))
        card.strokeWidth = 0
        val cb = card.getChildAt(0) as LinearLayout
        cb.addView(Ui.text(ctx, "识别到 $hit / ${questions.size} 题", 17f, C.text(ctx), true))
        val skipped = detected.count { it >= 0 } - hit
        if (skipped > 0) {
            cb.addView(
                Ui.text(ctx, "另有 $skipped 题识别到了字母，但该题选项不全（缺 D 等），先跳过", 11.5f, C.warn(ctx))
                    .apply { setPadding(0, ctx.dp(4f), 0, 0) }
            )
        }
        cb.addView(
            Ui.text(
                ctx,
                "逐题核对，点字母可改；识别漏掉的题保持空着，之后再补。确认后写入题库。",
                12f, C.text2(ctx), false, 1.5f
            ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        )
        body.addView(card)

        for ((i, q) in questions.withIndex()) {
            if (i >= detected.size + 40) break // 识别长度之外的多余题目不再铺开
            body.addView(row(ctx, i + 1, q))
        }

        val bar = Ui.row(ctx)
        bar.setPadding(ctx.dp(20f), ctx.dp(10f), ctx.dp(20f), ctx.dp(14f))
        bar.addView(
            Ui.textButton(ctx, "清空", C.text2(ctx)) {
                picked.clear()
                nav.refresh()
            }
        )
        bar.addView(
            Ui.primaryButton(ctx, "应用（${picked.size} 题）") {
                if (applied) return@primaryButton
                applied = true
                var n = 0
                for ((qid, ans) in picked) {
                    Model.fillAnswer(qid, ans)
                    n++
                }
                Ui.toast(ctx, "已写入 $n 题")
                nav.pop()
                nav.refresh()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(bar)
        return root
    }

    private fun row(ctx: Context, number: Int, q: Question): View {
        val card = Ui.card(ctx, 14)
        val body = card.getChildAt(0) as LinearLayout

        val head = Ui.row(ctx)
        head.addView(
            Ui.text(ctx, "$number", 12f, C.text3(ctx), true).apply { setPadding(0, 0, ctx.dp(8f), 0) }
        )
        val stem = Ui.text(ctx, q.stem.ifBlank { "（无题干）" }, 13.5f, C.text(ctx), false, 1.4f)
        stem.maxLines = 2
        stem.ellipsize = TextUtils.TruncateAt.END
        head.addView(stem, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(head)

        val row = Ui.row(ctx)
        row.setPadding(0, ctx.dp(8f), 0, 0)
        val count = q.options.size.coerceIn(2, 6)
        for (i in 0 until count) {
            val selected = picked[q.id] == i
            val chip = Ui.text(
                ctx, Rules.letter(i),
                if (selected) 14f else 13f,
                if (selected) C.surface(ctx) else C.text2(ctx), true
            )
            chip.gravity = Gravity.CENTER
            chip.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(if (selected) C.primary(ctx) else C.surface2(ctx))
                if (!selected) setStroke(ctx.dp(1f), C.border(ctx))
            }
            chip.layoutParams = LinearLayout.LayoutParams(ctx.dp(42f), ctx.dp(42f)).apply {
                rightMargin = ctx.dp(10f)
            }
            chip.setOnClickListener {
                if (picked[q.id] == i) picked.remove(q.id) else picked[q.id] = i
                nav.refresh()
            }
            row.addView(chip)
        }
        body.addView(row)
        return card
    }
}
