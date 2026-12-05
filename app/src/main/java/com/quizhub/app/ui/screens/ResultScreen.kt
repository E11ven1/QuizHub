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

/** 交卷结果：正确率、用时、错题清单、重做错题。 */
class ResultScreen(nav: Nav, private val sessionId: Long) : Screen(nav) {

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(Ui.toolbar(ctx, "本次结果", { nav.pop() }))

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val session = Model.getSession(sessionId)
        val attempts = Model.sessionAttempts(sessionId)
        val total = if (session != null) Model.questionsOfSession(session).size else attempts.size
        val correct = attempts.count { it.correct }
        val accuracy = if (attempts.isEmpty()) 0.0 else correct.toDouble() / attempts.size
        val totalMs = if (session != null) {
            val end = if (session.finishedAt > 0) session.finishedAt else System.currentTimeMillis()
            (end - session.startedAt).coerceAtLeast(0)
        } else 0L

        // 成绩卡
        val card = Ui.card(ctx, 20)
        card.setCardBackgroundColor(C.primarySoft(ctx))
        card.strokeWidth = 0
        val inner = card.getChildAt(0) as LinearLayout
        val percent = Ui.text(ctx, Stats.percent(accuracy), 44f, C.primary(ctx), true)
        percent.gravity = Gravity.CENTER
        inner.addView(percent)
        val label = Ui.text(ctx, "正确率", 12f, C.text2(ctx))
        label.gravity = Gravity.CENTER
        inner.addView(label)

        val statsRow = Ui.row(ctx)
        statsRow.setPadding(0, ctx.dp(18f), 0, 0)
        statsRow.addView(statCell(ctx, "$correct/${attempts.size}", "答对/作答"))
        statsRow.addView(statCell(ctx, "${total}", "题目数"))
        statsRow.addView(statCell(ctx, Stats.formatDuration(totalMs), "用时"))
        inner.addView(statsRow)
        body.addView(card)

        val wrong = attempts.filter { !it.correct }
        if (wrong.isNotEmpty()) {
            body.addView(Ui.sectionHeader(ctx, "错题", "${wrong.size} 题"))
            for (a in wrong.take(50)) {
                val q = Model.getQuestion(a.questionId) ?: continue
                val item = Ui.card(ctx, 14)
                val ib = item.getChildAt(0) as LinearLayout
                val stem = Ui.text(ctx, q.stem, 14f, C.text(ctx), false, 1.4f)
                stem.maxLines = 3
                stem.ellipsize = android.text.TextUtils.TruncateAt.END
                ib.addView(stem)
                val row = Ui.row(ctx)
                row.setPadding(0, ctx.dp(8f), 0, 0)
                row.addView(Ui.badge(ctx, "你选 ${Rules.letter(a.sel)}", C.error(ctx), C.errorSoft(ctx)))
                row.addView(Ui.badge(ctx, "答案 ${Rules.letter(q.answer)}", C.success(ctx), C.successSoft(ctx)))
                row.addView(Ui.text(ctx, Stats.formatMs(a.ms), 11f, C.text3(ctx)))
                ib.addView(row)
                item.setOnClickListener { nav.push(EditScreen(nav, q.id)) }
                body.addView(item)
            }
        }

        // 继续下一组：整组做完、看完答案后，顺手进入同书下一组
        val nextGroup = run {
            val s = session ?: return@run null
            if (s.groupId <= 0L || s.mode == com.quizhub.app.data.Rules.MODE_EXAM) return@run null
            val groups = Model.listGroups(s.bookId)
            val i = groups.indexOfFirst { it.id == s.groupId }
            if (i < 0) null else groups.getOrNull(i + 1)
        }
        if (nextGroup != null) {
            val count = Model.groupQuestionCount(nextGroup.id)
            body.addView(
                Ui.primaryButton(ctx, "继续下一组：${nextGroup.name}（$count 题）") {
                    val s = session ?: return@primaryButton
                    val sid = Model.createSession(s.bookId, nextGroup.id, s.mode, s.batchN)
                    nav.replaceTop(QuizScreen(nav, sid))
                }
            )
        }

        if (wrong.isNotEmpty()) {
            val redo = Ui.primaryButton(ctx, "重做错题（${wrong.size} 题）") {
                val ids = wrong.map { it.questionId }
                val sid = Model.createSession(
                    session?.bookId ?: 0L, session?.groupId ?: 0L,
                    Model.answerMode, Model.nPerBatch, ids
                )
                nav.replaceTop(QuizScreen(nav, sid))
            }
            body.addView(redo)
        }
        body.addView(Ui.secondaryButton(ctx, "返回首页") {
            nav.switchTab(0)
        })
        body.addView(Ui.textButton(ctx, "再练一次同样的题") {
            if (session != null) {
                val s = Model.createSession(
                    session.bookId, session.groupId, session.mode, session.batchN,
                    session.questionIds
                )
                nav.replaceTop(QuizScreen(nav, s))
            }
        }.apply { gravity = Gravity.CENTER })
        return root
    }

    private fun statCell(ctx: Context, value: String, label: String): LinearLayout {
        val col = Ui.column(ctx)
        val v = Ui.text(ctx, value, 16f, C.text(ctx), true)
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
