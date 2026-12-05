package com.quizhub.app.ui.screens

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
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

/** 错题详情：原题回顾 + 我的笔记 + 作答历史。 */
class WrongDetailScreen(nav: Nav, private val questionId: Long) : Screen(nav) {

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(Ui.toolbar(ctx, "错题详情", { nav.pop() }))

        val question = Model.getQuestion(questionId)
        val wrong = Model.wrongOf(questionId)
        if (question == null) {
            root.addView(Ui.emptyState(ctx, R.drawable.ic_close, "题目不存在", "可能已经被删除了"))
            return root
        }

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val qCard = Ui.card(ctx, 16)
        val qb = qCard.getChildAt(0) as LinearLayout
        val badges = Ui.row(ctx)
        if (wrong != null) {
            badges.addView(Ui.badge(ctx, "错 ${wrong.times} 次", C.error(ctx), C.errorSoft(ctx)))
            if (wrong.streak > 0) {
                badges.addView(Ui.badge(ctx, "连对 ${wrong.streak}", C.success(ctx), C.successSoft(ctx)))
            }
        }
        if (question.needsFix) badges.addView(Ui.badge(ctx, "待修正", C.warn(ctx), C.warnSoft(ctx)))
        qb.addView(badges)

        qb.addView(
            Ui.text(ctx, question.stem, 15.5f, C.text(ctx), false, 1.55f).apply {
                setPadding(0, ctx.dp(10f), 0, 0)
            }
        )

        question.options.forEachIndexed { i, option ->
            val row = Ui.row(ctx)
            row.setPadding(0, ctx.dp(10f), 0, 0)
            val letter = Ui.text(ctx, Rules.letter(i), 12.5f, if (i == question.answer) Color.WHITE else C.text2(ctx), true)
            letter.gravity = Gravity.CENTER
            letter.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (i == question.answer) C.success(ctx) else C.surface2(ctx))
            }
            row.addView(letter, LinearLayout.LayoutParams(ctx.dp(24f), ctx.dp(24f)).apply {
                rightMargin = ctx.dp(10f)
            })
            row.addView(
                Ui.text(ctx, option, 14f, if (i == question.answer) C.success(ctx) else C.text(ctx), false, 1.4f),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            qb.addView(row)
        }

        if (question.analysis.isNotBlank()) {
            qb.addView(Ui.divider(ctx))
            qb.addView(Ui.text(ctx, "解析", 12f, C.text3(ctx), true))
            qb.addView(
                Ui.text(ctx, question.analysis, 13.5f, C.text2(ctx), false, 1.5f).apply {
                    setPadding(0, ctx.dp(6f), 0, 0)
                }
            )
        }
        body.addView(qCard)

        body.addView(Ui.sectionHeader(ctx, "我的笔记"))
        val noteCard = Ui.card(ctx, 14)
        val nb = noteCard.getChildAt(0) as LinearLayout
        val noteEdit: EditText = Ui.editText(
            ctx, "记录错因、口诀、易错点…", wrong?.note ?: "", multiline = true, minLines = 3
        )
        nb.addView(noteEdit)
        nb.addView(Ui.textButton(ctx, "保存笔记", C.primary(ctx)) {
            if (wrong != null) {
                Model.setWrongNote(wrong.id, noteEdit.text.toString())
                Ui.toast(ctx, "已保存")
            }
        })
        body.addView(noteCard)

        val attempts = Model.attemptsOfQuestion(questionId)
        body.addView(Ui.sectionHeader(ctx, "作答历史", "${attempts.size} 次"))
        if (attempts.isEmpty()) {
            body.addView(Ui.text(ctx, "还没有作答记录", 12f, C.text3(ctx)))
        }
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        for (a in attempts.take(20)) {
            val row = Ui.row(ctx)
            row.setPadding(0, ctx.dp(7f), 0, ctx.dp(7f))
            row.addView(
                Ui.text(ctx, fmt.format(Date(a.at)), 12f, C.text3(ctx)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(Ui.badge(ctx, "选 ${Rules.letter(a.sel)}", if (a.correct) C.success(ctx) else C.error(ctx), if (a.correct) C.successSoft(ctx) else C.errorSoft(ctx)))
            row.addView(Ui.text(ctx, Stats.formatMs(a.ms), 11f, C.text3(ctx)))
            body.addView(row)
            body.addView(Ui.divider(ctx))
        }

        body.addView(Ui.primaryButton(ctx, "重做这道题") {
            val sid = Model.createSession(
                question.bookId, question.groupId, Model.answerMode, Model.nPerBatch, listOf(question.id)
            )
            nav.push(QuizScreen(nav, sid))
        })
        body.addView(Ui.secondaryButton(ctx, "编辑这道题") { nav.push(EditScreen(nav, question.id)) })
        if (wrong != null) {
            body.addView(Ui.textButton(ctx, "移出错题本", C.error(ctx)) {
                Model.removeWrong(wrong.id)
                Ui.toast(ctx, "已移出")
                nav.pop()
            }.apply { gravity = Gravity.CENTER })
        }
        return root
    }
}
