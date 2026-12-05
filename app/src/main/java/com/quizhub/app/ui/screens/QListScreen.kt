package com.quizhub.app.ui.screens

import android.content.Context
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.Model
import com.quizhub.app.data.Rules
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/** 题目列表：逐题状态，点进编辑。 */
class QListScreen(nav: Nav, private val bookId: Long, private val groupId: Long) : Screen(nav) {

    override fun createView(ctx: Context): View {
        val group = Model.getGroup(groupId)
        val root = Ui.page(ctx)
        root.addView(Ui.toolbar(ctx, group?.name ?: "题目列表", { nav.pop() }))

        val questions = Model.listQuestions(groupId)
        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val needsFix = questions.count { it.needsFix }
        body.addView(
            Ui.primaryButton(ctx, "开始练习这一组 · ${questions.size} 题") {
                val sid = Model.createSession(bookId, groupId, Model.answerMode, Model.nPerBatch)
                nav.push(QuizScreen(nav, sid))
            }
        )
        body.addView(
            Ui.text(
                ctx,
                if (needsFix > 0) "共 ${questions.size} 题 · $needsFix 题待修正" else "共 ${questions.size} 题",
                12f, if (needsFix > 0) C.warn(ctx) else C.text2(ctx)
            ).apply { setPadding(ctx.dp(4f), ctx.dp(10f), 0, ctx.dp(6f)) }
        )

        if (questions.isEmpty()) {
            body.addView(Ui.emptyState(ctx, R.drawable.ic_bank, "这一组还没有题目", "去导入题库，或在题目编辑里添加"))
        }
        for ((i, q) in questions.withIndex()) {
            body.addView(questionRow(ctx, i + 1, q.id, q.stem, q.status, q.answer, q.options.size))
        }
        return root
    }

    private fun questionRow(
        ctx: Context,
        number: Int,
        questionId: Long,
        stem: String,
        status: String,
        answer: Int,
        optionCount: Int
    ): View {
        val card = Ui.card(ctx, 14) { nav.push(EditScreen(nav, questionId)) }
        val body = card.getChildAt(0) as LinearLayout

        val row = Ui.row(ctx)
        val num = Ui.text(ctx, "$number", 12f, C.text3(ctx), true)
        num.setPadding(0, 0, ctx.dp(10f), 0)
        row.addView(num)

        val text = Ui.text(ctx, stem, 14f, C.text(ctx), false, 1.4f)
        text.maxLines = 3
        text.ellipsize = TextUtils.TruncateAt.END
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(row)

        val badges = Ui.row(ctx)
        badges.setPadding(ctx.dp(22f), ctx.dp(8f), 0, 0)
        if (status != "normal" || answer < 0 || optionCount < 2) {
            badges.addView(Ui.badge(ctx, "待修正", C.warn(ctx), C.warnSoft(ctx)))
        } else {
            badges.addView(Ui.badge(ctx, "答案 ${Rules.letter(answer)}", C.primary(ctx), C.primarySoft(ctx)))
            badges.addView(Ui.badge(ctx, "$optionCount 选项", C.text2(ctx), C.surface2(ctx)))
        }
        body.addView(badges)
        return card
    }
}
