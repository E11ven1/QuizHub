package com.quizhub.app.ui.screens

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.Model
import com.quizhub.app.data.Rules
import com.quizhub.app.data.Stats
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 单题统计：作答记录、正确率、平均用时。 */
class QStatScreen(nav: Nav, private val questionId: Long) : Screen(nav) {

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(Ui.toolbar(ctx, "单题统计", { nav.pop() }))

        val question = Model.getQuestion(questionId)
        if (question == null) {
            root.addView(Ui.emptyState(ctx, R.drawable.ic_close, "题目不存在", "可能已经被删除了"))
            return root
        }

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val attempts = Model.attemptsOfQuestion(questionId)
        val correct = attempts.count { it.correct }
        val accuracy = if (attempts.isEmpty()) 0.0 else correct.toDouble() / attempts.size
        val avg = Stats.avgMs(attempts, Model.avgThresholdMs)

        val statCard = Ui.card(ctx, 16)
        statCard.setCardBackgroundColor(C.primarySoft(ctx))
        statCard.strokeWidth = 0
        val sb = statCard.getChildAt(0) as LinearLayout
        val row = Ui.row(ctx)
        row.addView(cell(ctx, "${attempts.size}", "作答次数"))
        row.addView(cell(ctx, Stats.percent(accuracy), "正确率"))
        row.addView(cell(ctx, Stats.formatMs(avg), "平均用时"))
        sb.addView(row)
        body.addView(statCard)

        val qCard = Ui.card(ctx, 16)
        val qb = qCard.getChildAt(0) as LinearLayout
        qb.addView(Ui.text(ctx, question.stem, 15f, C.text(ctx), false, 1.55f))
        question.options.forEachIndexed { i, option ->
            val r = Ui.row(ctx)
            r.setPadding(0, ctx.dp(9f), 0, 0)
            val letter = Ui.text(ctx, Rules.letter(i), 12f, if (i == question.answer) Color.WHITE else C.text2(ctx), true)
            letter.gravity = Gravity.CENTER
            letter.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (i == question.answer) C.success(ctx) else C.surface2(ctx))
            }
            r.addView(letter, LinearLayout.LayoutParams(ctx.dp(22f), ctx.dp(22f)).apply {
                rightMargin = ctx.dp(10f)
            })
            r.addView(
                Ui.text(ctx, option, 13.5f, if (i == question.answer) C.success(ctx) else C.text2(ctx), false, 1.4f),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            qb.addView(r)
        }
        body.addView(qCard)

        body.addView(Ui.sectionHeader(ctx, "作答记录", "${attempts.size} 次"))
        if (attempts.isEmpty()) {
            body.addView(Ui.text(ctx, "还没有作答记录", 12f, C.text3(ctx)))
        }
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        for (a in attempts.take(30)) {
            val r = Ui.row(ctx)
            r.setPadding(0, ctx.dp(8f), 0, ctx.dp(8f))
            r.addView(
                Ui.text(ctx, fmt.format(Date(a.at)), 12f, C.text3(ctx)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            r.addView(
                Ui.badge(
                    ctx,
                    if (a.correct) "答对" else "选 ${Rules.letter(a.sel)}",
                    if (a.correct) C.success(ctx) else C.error(ctx),
                    if (a.correct) C.successSoft(ctx) else C.errorSoft(ctx)
                )
            )
            r.addView(Ui.text(ctx, Stats.formatMs(a.ms), 11f, C.text3(ctx)))
            body.addView(r)
            body.addView(Ui.divider(ctx))
        }

        body.addView(Ui.primaryButton(ctx, "再做一次") {
            val sid = Model.createSession(
                question.bookId, question.groupId, Model.answerMode, Model.nPerBatch, listOf(question.id)
            )
            nav.push(QuizScreen(nav, sid))
        })
        body.addView(Ui.secondaryButton(ctx, "编辑这道题") { nav.push(EditScreen(nav, question.id)) })
        return root
    }

    private fun cell(ctx: Context, value: String, label: String): View {
        val col = Ui.column(ctx)
        val v = Ui.text(ctx, value, 19f, C.text(ctx), true)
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
