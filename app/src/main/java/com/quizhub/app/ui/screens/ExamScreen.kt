package com.quizhub.app.ui.screens

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.Book
import com.quizhub.app.data.Model
import com.quizhub.app.data.Rules
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/**
 * 考试专栏：从「考试题库」里选一套，自己选倒计时，限时模考。
 * 考试中不显示对错，交卷（或倒计时结束）后统一出成绩。
 */
class ExamScreen(nav: Nav) : Screen(nav) {

    private var durationMin = 30
    private var examCategoryId = 0L

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(Ui.toolbar(ctx, "考试专栏", { nav.pop() }))

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val intro = Ui.card(ctx, 16)
        intro.setCardBackgroundColor(C.primarySoft(ctx))
        intro.strokeWidth = 0
        val ib = intro.getChildAt(0) as LinearLayout
        ib.addView(Ui.text(ctx, "限时模考", 16f, C.text(ctx), true))
        ib.addView(
            Ui.text(
                ctx,
                "从考试题库里选一套，整套计时；倒计时结束自动交卷，交卷后才显示对错与解析。",
                12.5f, C.text2(ctx), false, 1.5f
            ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        )
        body.addView(intro)

        body.addView(Ui.sectionHeader(ctx, "倒计时"))
        body.addView(durationChips(ctx))
        Ui.vspace(ctx, 6).let { body.addView(it) }

        // 考试题库也能分类：全部 / 各分类 / ＋ 分类
        val catRow = Ui.row(ctx)
        catRow.addView(Ui.chip(ctx, "全部", examCategoryId == 0L) {
            examCategoryId = 0L
            nav.refresh()
        })
        for (c in Model.listTopCategories()) {
            catRow.addView(Ui.chip(ctx, c.name, examCategoryId == c.id) {
                examCategoryId = c.id
                nav.refresh()
            })
        }
        catRow.addView(Ui.chip(ctx, "＋ 分类", false) {
            com.quizhub.app.ui.CategoryPicker.create(ctx) { nav.refresh() }
        })
        val catScroll = android.widget.HorizontalScrollView(ctx)
        catScroll.isHorizontalScrollBarEnabled = false
        catScroll.addView(catRow)
        body.addView(catScroll)

        val allExams = Model.listBooks(Book.KIND_EXAM)
        val exams = if (examCategoryId == 0L) allExams else {
            val ids = Model.categoryIds(examCategoryId).toSet()
            allExams.filter { it.categoryId in ids }
        }
        body.addView(Ui.sectionHeader(ctx, "考试题库", "${exams.size} 套"))
        if (exams.isEmpty()) {
            body.addView(
                Ui.emptyState(
                    ctx, R.drawable.ic_doc, "还没有考试题库",
                    "在「导入题库」里把题库设为「考试题库」，就能在这里模考",
                    "去导入"
                ) { nav.push(ImportScreen(nav)) }
            )
            return root
        }

        for (book in exams) {
            body.addView(examRow(ctx, book))
        }
        return root
    }

    private fun durationChips(ctx: Context): View {
        val options = listOf(15, 30, 45, 60, 90)
        val scroll = android.widget.HorizontalScrollView(ctx)
        scroll.isHorizontalScrollBarEnabled = false
        val row = Ui.row(ctx)
        for (m in options) {
            row.addView(Ui.chip(ctx, "$m 分钟", durationMin == m) {
                durationMin = m
                nav.refresh()
            })
        }
        row.addView(Ui.chip(ctx, "自定义", false) {
            Ui.input(ctx, "自定义倒计时", "分钟（1-300）", durationMin.toString()) { text ->
                val v = text.trim().toIntOrNull()
                if (v == null || v !in 1..300) {
                    Ui.toast(ctx, "请输入 1~300 分钟")
                } else {
                    durationMin = v
                    nav.refresh()
                }
            }
        })
        scroll.addView(row)
        return scroll
    }

    private fun examRow(ctx: Context, book: Book): View {
        val count = Model.questionCount(book.id)
        val card = Ui.card(ctx, 16) { confirmStart(ctx, book, count) }
        val body = card.getChildAt(0) as LinearLayout

        val top = Ui.row(ctx)
        top.addView(
            Ui.text(ctx, book.title, 16f, C.text(ctx), true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        top.addView(Ui.badge(ctx, "考试", C.primary(ctx), C.primarySoft(ctx)))
        body.addView(top)

        body.addView(
            Ui.text(ctx, "$count 题 · 倒计时 $durationMin 分钟", 12f, C.text2(ctx)).apply {
                setPadding(0, ctx.dp(6f), 0, 0)
            }
        )
        val go = Ui.row(ctx)
        go.setPadding(0, ctx.dp(10f), 0, 0)
        go.addView(
            Ui.text(ctx, "开始考试", 13f, C.primary(ctx), true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val arrow = Ui.icon(ctx, R.drawable.ic_right, C.text3(ctx), 18)
        arrow.layoutParams = LinearLayout.LayoutParams(ctx.dp(18f), ctx.dp(18f)).apply { gravity = Gravity.END }
        go.addView(arrow)
        body.addView(go)
        return card
    }

    private fun confirmStart(ctx: Context, book: Book, count: Int) {
        if (count == 0) {
            Ui.toast(ctx, "这套题库还没有题目")
            return
        }
        Ui.confirm(
            ctx, "开始考试",
            "《${book.title}》共 $count 题，限时 $durationMin 分钟。\n开始后会立即计时，中途退出可以在首页继续。",
            positive = "开始"
        ) {
            val ids = Model.listQuestionsByBook(book.id).map { it.id }
            val sid = Model.createSession(
                book.id, 0L, Rules.MODE_EXAM, Model.nPerBatch, ids, durationMin
            )
            nav.push(QuizScreen(nav, sid))
        }
    }
}
