package com.quizhub.app.ui.screens

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.Group
import com.quizhub.app.data.Model
import com.quizhub.app.data.Rules
import com.quizhub.app.data.Stats
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/** 书详情：分组列表、整本练习、续做、分组管理。 */
class BookScreen(nav: Nav, private val bookId: Long) : Screen(nav) {

    override fun createView(ctx: Context): View {
        val book = Model.getBook(bookId)
        val root = Ui.page(ctx)
        if (book == null) {
            root.addView(Ui.toolbar(ctx, "题库", { nav.pop() }))
            root.addView(Ui.emptyState(ctx, R.drawable.ic_close, "题库不存在", "可能已经被删除了"))
            return root
        }

        root.addView(
            Ui.toolbar(
                ctx, book.title, { nav.pop() },
                listOf(Ui.icon(ctx, R.drawable.ic_more, C.text2(ctx), 22) {
                    BookOps.menu(ctx, nav, book.id) { nav.pop() }
                })
            )
        )

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val groups = Model.listGroups(bookId)
        val questions = Model.questionCount(bookId)
        val attempts = Model.attemptsOfBook(bookId)
        val summary = Stats.summarize(attempts, false)
        val needsFix = Model.needsFixCount(bookId)

        val meta = Ui.card(ctx, 16)
        val mb = meta.getChildAt(0) as LinearLayout
        mb.addView(
            Ui.text(
                ctx,
                if (attempts.isEmpty()) "还没有练习记录"
                else "作答 ${summary.count} 次 · 正确率 ${Stats.percent(summary.accuracy)}",
                14f, C.text(ctx), true
            )
        )
        mb.addView(
            Ui.text(
                ctx,
                "${groups.size} 组 · $questions 题" + if (needsFix > 0) " · $needsFix 题待修正" else "",
                12f, if (needsFix > 0) C.warn(ctx) else C.text2(ctx)
            ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        )
        body.addView(meta)

        if (needsFix > 0) {
            body.addView(Ui.secondaryButton(ctx, "补答案 · $needsFix 题待修正") {
                nav.push(AnswerFillerScreen(nav, bookId))
            })
        }

        body.addView(Ui.primaryButton(ctx, "整本练习 · 共 $questions 题") {
            val sid = Model.startPractice(bookId, 0L, Model.answerMode, Model.nPerBatch)
            nav.push(QuizScreen(nav, sid))
        })

        val wrongOfBook = Model.listWrong(bookId).size
        if (wrongOfBook > 0) {
            body.addView(Ui.secondaryButton(ctx, "只刷错题 · $wrongOfBook 题") {
                val sid = Model.startPractice(bookId, 0L, Model.answerMode, Model.nPerBatch, onlyWrong = true)
                nav.push(QuizScreen(nav, sid))
            })
        }

        val unfinished = Model.latestUnfinishedSession()?.takeIf { it.bookId == bookId }
        if (unfinished != null) {
            body.addView(Ui.secondaryButton(ctx, "继续上次练习") {
                nav.push(QuizScreen(nav, unfinished.id))
            })
        }

        body.addView(Ui.sectionHeader(ctx, "分组 · ${groups.size} 组", "＋ 新建") {
            Ui.input(ctx, "新建分组", "分组名称") { name ->
                if (name.isNotBlank()) {
                    Model.addGroup(bookId, name)
                    nav.refresh()
                }
            }
        })

        if (groups.isEmpty()) {
            body.addView(Ui.emptyState(ctx, R.drawable.ic_bank, "还没有分组", "导入题库时会自动建组"))
        }
        for (g in groups) {
            body.addView(groupRow(ctx, g))
        }
        return root
    }

    private fun groupRow(ctx: Context, group: Group): View {
        val count = Model.groupQuestionCount(group.id)
        val card = Ui.card(ctx, 14) { nav.push(QListScreen(nav, bookId, group.id)) }
        val body = card.getChildAt(0) as LinearLayout

        val row = Ui.row(ctx)
        val left = Ui.column(ctx)
        left.addView(Ui.text(ctx, group.name, 15f, C.text(ctx), true).apply { maxLines = 2 })
        left.addView(
            Ui.text(ctx, "$count 题", 12f, C.text2(ctx)).apply { setPadding(0, ctx.dp(4f), 0, 0) }
        )
        row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.icon(ctx, R.drawable.ic_right, C.text3(ctx), 20))
        body.addView(row)

        card.setOnLongClickListener {
            Ui.sheetActions(
                ctx, group.name,
                listOf(
                    "开始练习" to {
                        val sid = Model.startPractice(bookId, group.id, Model.answerMode, Model.nPerBatch)
                        nav.push(QuizScreen(nav, sid))
                    },
                    "查看题目" to { nav.push(QListScreen(nav, bookId, group.id)) },
                    "重命名" to {
                        Ui.input(ctx, "重命名分组", "分组名称", group.name) { name ->
                            if (name.isNotBlank()) {
                                Model.renameGroup(group.id, name)
                                nav.refresh()
                            }
                        }
                    },
                    "删除分组" to {
                        Ui.confirm(ctx, "删除分组", "「${group.name}」下的 $count 道题都会被删除。", danger = true) {
                            Model.deleteGroup(group.id)
                            nav.refresh()
                        }
                    }
                )
            )
            true
        }
        return card
    }
}
