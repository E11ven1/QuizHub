package com.quizhub.app.ui.screens

import android.content.Context
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.Model
import com.quizhub.app.data.Wrong
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/** 错题本：按书筛选、看笔记、重刷、移出。 */
class WrongScreen(nav: Nav) : Screen(nav) {

    override val showsBottomBar: Boolean = true

    private var bookId: Long = 0L

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(Ui.toolbar(ctx, "错题本", null, listOf(
            Ui.icon(ctx, R.drawable.ic_settings, C.text2(ctx), 22) { nav.push(SettingsScreen(nav)) }
        )))

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val all = Model.listWrong(if (bookId == 0L) null else bookId)
        val total = Model.wrongCount()

        body.addView(filterChips(ctx))

        val card = Ui.card(ctx, 16)
        card.setCardBackgroundColor(C.primarySoft(ctx))
        card.strokeWidth = 0
        val cb = card.getChildAt(0) as LinearLayout
        cb.addView(Ui.text(ctx, "待巩固 $total 题", 17f, C.text(ctx), true))
        cb.addView(
            Ui.text(
                ctx,
                if (Model.exitN > 0) "连续答对 ${Model.exitN} 次会自动移出" else "默认不自动移出，可手动移出",
                12f, C.text2(ctx)
            ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        )
        if (all.isNotEmpty()) {
            cb.addView(Ui.primaryButton(ctx, "重刷当前错题（${all.size} 题）") {
                val ids = all.map { it.question.id }
                val sid = Model.createSession(
                    all.first().wrong.bookId, 0L, Model.answerMode, Model.nPerBatch, ids
                )
                nav.push(QuizScreen(nav, sid))
            })
        }
        body.addView(card)

        if (all.isEmpty()) {
            body.addView(
                Ui.emptyState(
                    ctx, R.drawable.ic_wrong, "没有错题",
                    "答错的题会自动进来；连对多次后按设置移出",
                    "去刷题"
                ) { nav.switchTab(0) }
            )
            return root
        }

        body.addView(Ui.sectionHeader(ctx, "错题列表", "${all.size} 题"))
        for (item in all) {
            body.addView(wrongRow(ctx, item))
        }
        return root
    }

    private fun filterChips(ctx: Context): View {
        val books = Model.listBooks()
        val scroll = HorizontalScrollView(ctx)
        scroll.isHorizontalScrollBarEnabled = false
        val row = Ui.row(ctx)
        row.addView(Ui.chip(ctx, "全部", bookId == 0L) {
            bookId = 0L
            nav.refresh()
        })
        for (b in books) {
            if (Model.listWrong(b.id).isEmpty()) continue
            row.addView(Ui.chip(ctx, b.title, bookId == b.id) {
                bookId = b.id
                nav.refresh()
            })
        }
        scroll.addView(row)
        return scroll
    }

    private fun wrongRow(ctx: Context, item: Model.WrongItem): View {
        val card = Ui.card(ctx, 14) { nav.push(WrongDetailScreen(nav, item.question.id)) }
        val body = card.getChildAt(0) as LinearLayout

        val stem = Ui.text(ctx, item.question.stem, 14f, C.text(ctx), false, 1.45f)
        stem.maxLines = 3
        stem.ellipsize = TextUtils.TruncateAt.END
        body.addView(stem)

        val row = Ui.row(ctx)
        row.setPadding(0, ctx.dp(8f), 0, 0)
        row.addView(Ui.badge(ctx, "错 ${item.wrong.times} 次", C.error(ctx), C.errorSoft(ctx)))
        if (item.wrong.fixed) {
            row.addView(Ui.badge(ctx, "已答对 ${item.wrong.streak} 次", C.success(ctx), C.successSoft(ctx)))
        }
        row.addView(Ui.text(ctx, item.bookTitle, 11f, C.text3(ctx)))
        body.addView(row)

        if (item.wrong.note.isNotBlank()) {
            body.addView(
                Ui.text(ctx, "笔记：${item.wrong.note}", 12f, C.text2(ctx), false, 1.4f).apply {
                    setPadding(0, ctx.dp(8f), 0, 0)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }
            )
        }

        card.setOnLongClickListener {
            Ui.sheetActions(
                ctx, "错题操作",
                listOf(
                    "查看详情" to { nav.push(WrongDetailScreen(nav, item.question.id)) },
                    "重做这道题" to { redo(ctx, item) },
                    "写笔记" to { editNote(ctx, item.wrong) },
                    "移出错题本" to {
                        Model.removeWrong(item.wrong.id)
                        Ui.toast(ctx, "已移出")
                        nav.refresh()
                    }
                )
            )
            true
        }
        return card
    }

    private fun redo(ctx: Context, item: Model.WrongItem) {
        val sid = Model.createSession(
            item.wrong.bookId, 0L, Model.answerMode, Model.nPerBatch, listOf(item.question.id)
        )
        nav.push(QuizScreen(nav, sid))
    }

    private fun editNote(ctx: Context, wrong: Wrong) {
        Ui.input(ctx, "我的笔记", "记录错因、口诀、易错点…", wrong.note, multiline = true) { text ->
            Model.setWrongNote(wrong.id, text)
            Ui.toast(ctx, "已保存")
            nav.refresh()
        }
    }
}
