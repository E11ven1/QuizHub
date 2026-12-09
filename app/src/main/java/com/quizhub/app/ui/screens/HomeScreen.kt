package com.quizhub.app.ui.screens

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.quizhub.app.R
import com.quizhub.app.data.Model
import com.quizhub.app.data.Stats
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp
import java.util.Calendar

/** 刷题首页：今日概况、继续上次、按分类筛选题库。 */
class HomeScreen(nav: Nav) : Screen(nav) {

    override val showsBottomBar: Boolean = true

    private var categoryId: Long = 0L

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(
            Ui.toolbar(
                ctx, "刷题", null,
                listOf(Ui.icon(ctx, R.drawable.ic_settings, C.text2(ctx), 22) {
                    nav.push(SettingsScreen(nav))
                })
            )
        )

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val cards = Model.bookCards()
        val attempts = Model.allAttempts()
        val today = attempts.filter { isToday(it.at) }
        val todayCorrect = today.count { it.correct }
        val overall = Stats.summarize(attempts, false)

        body.addView(todayCard(ctx, today.size, if (today.isEmpty()) 0.0 else todayCorrect.toDouble() / today.size))
        Ui.vspace(ctx, 4).let { body.addView(it) }
        body.addView(quoteCard(ctx))
        Ui.vspace(ctx, 4).let { body.addView(it) }

        body.addView(examCard(ctx, Model.listBooks(com.quizhub.app.data.Book.KIND_EXAM).size))

        val unfinished = Model.latestUnfinishedSession()
        if (unfinished != null) {
            body.addView(continueCard(ctx, unfinished))
        }

        if (cards.isEmpty()) {
            body.addView(
                Ui.emptyState(
                    ctx, R.drawable.ic_bank, "还没有题库",
                    "从 PDF、文本或题库文件导入，开始刷题",
                    "去导入题库"
                ) { nav.switchTab(1) }
            )
            return root
        }

        body.addView(Ui.sectionHeader(ctx, "选择题库", "全部 ${cards.size} 本"))
        body.addView(categoryChips(ctx))
        Ui.vspace(ctx, 8).let { body.addView(it) }

        val filtered = cards.filter { categoryId == 0L || it.book.categoryId == categoryId }
        if (filtered.isEmpty()) {
            body.addView(Ui.emptyState(ctx, R.drawable.ic_bank, "这个分类下还没有题库", "换个分类看看，或导入新题库"))
        }
        for (card in filtered) {
            body.addView(bookCard(ctx, card))
        }

        val totalQuestions = cards.sumOf { it.questionCount }
        val sub = Ui.text(
            ctx,
            "共 ${cards.size} 本 · $totalQuestions 题 · 累计作答 ${overall.count} 次",
            12f, C.text3(ctx)
        )
        sub.gravity = Gravity.CENTER
        sub.setPadding(0, ctx.dp(12f), 0, 0)
        body.addView(sub)

        return root
    }

    /** 每日一句：点一下换一句，长按可自定义 */
    private fun quoteCard(ctx: Context): View {
        val card = Ui.card(ctx, 14)
        card.setCardBackgroundColor(C.primarySoft(ctx))
        card.strokeWidth = 0
        val body = card.getChildAt(0) as LinearLayout
        val quote = Ui.text(ctx, com.quizhub.app.data.Motivation.today(), 13.5f, C.primary(ctx), true, 1.5f)
        quote.tag = com.quizhub.app.data.Motivation.today()
        body.addView(quote)
        card.setOnClickListener {
            val next = com.quizhub.app.data.Motivation.random(quote.text.toString())
            if (next.isNotEmpty()) quote.text = next
        }
        card.setOnLongClickListener {
            editQuotes(ctx) { nav.refresh() }
            true
        }
        return card
    }

    private fun editQuotes(ctx: Context, onDone: () -> Unit) {
        val current = com.quizhub.app.data.Motivation.custom()
            .ifEmpty { com.quizhub.app.data.Motivation.builtin }
            .joinToString("\n")
        Ui.input(ctx, "每日激励语", "每行一句，留空用内置句子", current, multiline = true) { text ->
            com.quizhub.app.data.Motivation.setCustom(text.split("\n"))
            Ui.toast(ctx, "已保存")
            onDone()
        }
    }

    private fun todayCard(ctx: Context, count: Int, accuracy: Double): View {
        val card = Ui.card(ctx, 18)
        val body = card.getChildAt(0) as LinearLayout

        val title = Ui.text(ctx, "今天", 13f, C.text2(ctx), true)
        body.addView(title)
        body.addView(
            Ui.text(
                ctx,
                if (count == 0) "还没开练，先来一组？" else "已做 $count 题 · 正确率 ${Stats.percent(accuracy)}",
                17f, C.text(ctx), true
            ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        )

        val row = Ui.row(ctx)
        row.setPadding(0, ctx.dp(14f), 0, 0)
        row.addView(statCell(ctx, "${Model.wrongCount()}", "错题待巩固"))
        row.addView(statCell(ctx, "${Model.listBooks().size}", "本题库"))
        row.addView(statCell(ctx, "${Model.allAttempts().count { it.correct }}", "累计答对"))
        body.addView(row)
        return card
    }

    private fun statCell(ctx: Context, value: String, label: String): View {
        val col = Ui.column(ctx)
        val v = Ui.text(ctx, value, 20f, C.text(ctx), true)
        v.gravity = Gravity.CENTER
        val l = Ui.text(ctx, label, 11f, C.text3(ctx))
        l.gravity = Gravity.CENTER
        l.setPadding(0, ctx.dp(4f), 0, 0)
        col.addView(v)
        col.addView(l)
        col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        return col
    }

    private fun examCard(ctx: Context, count: Int): View {
        val card = Ui.card(ctx, 16) { nav.push(ExamScreen(nav)) }
        val body = card.getChildAt(0) as LinearLayout
        val row = Ui.row(ctx)
        row.addView(Ui.text(ctx, "考试专栏", 16f, C.text(ctx), true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.badge(ctx, if (count > 0) "$count 套" else "去导入", C.primary(ctx), C.primarySoft(ctx)))
        body.addView(row)
        body.addView(
            Ui.text(
                ctx,
                if (count > 0) "限时模考 · 自选倒计时" else "导入考试题库后，可以在这里限时模考",
                12f, C.text2(ctx)
            ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        )
        return card
    }

    private fun continueCard(ctx: Context, session: com.quizhub.app.data.Session): View {
        val card = Ui.card(ctx, 16) { nav.push(QuizScreen(nav, session.id)) }
        card.setCardBackgroundColor(C.primarySoft(ctx))
        card.strokeWidth = 0
        val body = card.getChildAt(0) as LinearLayout

        val row = Ui.row(ctx)
        val left = Ui.column(ctx)
        val book = Model.bookTitle(session.bookId)
        val groups = if (session.groupId > 0) Model.getGroup(session.groupId)?.name ?: "" else "整本练习"
        left.addView(Ui.text(ctx, "继续上次练习", 12f, C.primary(ctx), true))
        left.addView(
            Ui.text(ctx, book, 16.5f, C.text(ctx), true).apply { setPadding(0, ctx.dp(4f), 0, 0) }
        )
        left.addView(
            Ui.text(ctx, groups, 12f, C.text2(ctx)).apply { setPadding(0, ctx.dp(4f), 0, 0) }
        )
        row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val count = Model.questionsOfSession(session).size
        val answered = Model.sessionAttempts(session.id).size
        val right = Ui.column(ctx)
        right.gravity = Gravity.END
        right.addView(Ui.text(ctx, "已答 $answered/$count", 13f, C.primary(ctx), true))
        val go = Ui.text(ctx, "继续 ›", 12f, C.text2(ctx))
        go.setPadding(0, ctx.dp(6f), 0, 0)
        go.gravity = Gravity.END
        right.addView(go)
        row.addView(right)
        body.addView(row)
        return card
    }

    private fun categoryChips(ctx: Context): View {
        val wrap = Ui.column(ctx)
        val row = Ui.row(ctx)
        row.addView(Ui.chip(ctx, "全部", categoryId == 0L) {
            categoryId = 0L
            nav.refresh()
        })
        for (c in com.quizhub.app.data.Model.listTopCategories()) {
            row.addView(Ui.chip(ctx, c.name, categoryId == c.id) {
                categoryId = c.id
                nav.refresh()
            })
        }
        row.addView(Ui.chip(ctx, "＋ 分类", false) {
            com.quizhub.app.ui.CategoryPicker.create(ctx) { nav.refresh() }
        })
        val scroll = HorizontalScrollView(ctx)
        scroll.isHorizontalScrollBarEnabled = false
        scroll.addView(row)
        wrap.addView(scroll)
        return wrap
    }

    private fun categoryChipsLegacy(ctx: Context): View {
        val cats = Model.listCategories()
        val scroll = HorizontalScrollView(ctx)
        scroll.isHorizontalScrollBarEnabled = false
        val row = Ui.row(ctx)
        row.setPadding(0, ctx.dp(2f), 0, ctx.dp(2f))
        row.addView(Ui.chip(ctx, "全部", categoryId == 0L) {
            categoryId = 0L
            nav.refresh()
        })
        for (c in cats) {
            row.addView(Ui.chip(ctx, c.name, categoryId == c.id) {
                categoryId = c.id
                nav.refresh()
            })
        }
        scroll.addView(row)
        return scroll
    }

    private fun bookCard(ctx: Context, card: com.quizhub.app.data.BookCard): View {
        val book = card.book
        val wrap = Ui.card(ctx, 16) { nav.push(GroupsScreen(nav, book.id)) }
        val body = wrap.getChildAt(0) as LinearLayout

        val top = Ui.row(ctx)
        top.addView(
            Ui.text(ctx, book.title, 16f, C.text(ctx), true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (card.answered > 0) {
            top.addView(Ui.badge(ctx, Stats.percent(card.accuracy), C.primary(ctx), C.primarySoft(ctx)))
        }
        body.addView(top)

        val meta = "${card.groupCount} 组 · ${card.questionCount} 题"
        body.addView(
            Ui.text(ctx, meta, 12f, C.text2(ctx)).apply { setPadding(0, ctx.dp(5f), 0, 0) }
        )

        if (card.questionCount > 0 && card.answered > 0) {
            val progress = LinearProgressIndicator(ctx)
            progress.max = card.questionCount
            progress.setProgressCompat(card.answered, false)
            progress.trackColor = C.border(ctx)
            progress.setIndicatorColor(C.primary(ctx))
            progress.trackCornerRadius = ctx.dp(3f)
            progress.indicatorTrackGapSize = 0
            progress.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(6f)
            ).apply { topMargin = ctx.dp(12f) }
            body.addView(progress)
        }

        wrap.setOnLongClickListener {
            bookActions(ctx, book.id)
            true
        }
        return wrap
    }

    private fun bookActions(ctx: Context, bookId: Long) {
        val book = Model.getBook(bookId) ?: return
        Ui.sheetActions(
            ctx, book.title,
            listOf(
                "开始练习" to { nav.push(GroupsScreen(nav, book.id)) },
                "重命名" to {
                    Ui.input(ctx, "重命名题库", "题库名称", book.title) { name ->
                        if (name.isNotBlank()) {
                            Model.updateBook(book.id, title = name)
                            nav.refresh()
                        }
                    }
                },
                "移动分类" to { moveCategory(ctx, book.id) },
                "删除题库" to {
                    Ui.confirm(ctx, "删除题库", "「${book.title}」及其题目、作答记录都会删除，且无法恢复。", danger = true) {
                        Model.deleteBook(book.id)
                        Ui.toast(ctx, "已删除")
                        nav.refresh()
                    }
                }
            )
        )
    }

    private fun moveCategory(ctx: Context, bookId: Long) {
        val cats = Model.listCategories()
        val names = ArrayList<String>()
        names.add("不分类")
        cats.forEach { names.add(it.name) }
        names.add("＋ 新建分类")
        Ui.choose(ctx, "移动到分类", names) { which ->
            if (which == names.size - 1) {
                Ui.input(ctx, "新建分类", "分类名称") { name ->
                    if (name.isNotBlank()) {
                        val id = Model.addCategory(name)
                        Model.updateBook(bookId, categoryId = id)
                        nav.refresh()
                    }
                }
            } else {
                val id = if (which == 0) 0L else cats[which - 1].id
                Model.updateBook(bookId, categoryId = id)
                nav.refresh()
            }
        }
    }

    private fun isToday(ts: Long): Boolean {
        val a = Calendar.getInstance().apply { timeInMillis = ts }
        val b = Calendar.getInstance()
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }
}
