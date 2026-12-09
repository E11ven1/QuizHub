package com.quizhub.app.ui.screens

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.BookCard
import com.quizhub.app.data.Category
import com.quizhub.app.data.Model
import com.quizhub.app.data.Stats
import com.quizhub.app.ui.C
import com.quizhub.app.ui.CategoryPicker
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/** 题库页：两级分类、书本列表、导入入口。 */
class BankScreen(nav: Nav) : Screen(nav) {

    override val showsBottomBar: Boolean = true

    private var topId: Long = 0L
    private var subId: Long = 0L
    private var thirdId: Long = 0L

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(
            Ui.toolbar(
                ctx, "题库", null,
                listOf(Ui.icon(ctx, R.drawable.ic_import, C.text2(ctx), 22) {
                    nav.push(ImportScreen(nav))
                })
            )
        )

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val cards = Model.bookCards()
        val questionTotal = cards.sumOf { it.questionCount }
        val needsFix = cards.sumOf { Model.needsFixCount(it.book.id) }
        body.addView(summary(ctx, cards.size, questionTotal, needsFix))

        body.addView(Ui.sectionHeader(ctx, "分类"))
        body.addView(categorySection(ctx))
        Ui.vspace(ctx, 10).let { body.addView(it) }

        val visibleIds: List<Long>? = when {
            thirdId > 0 -> listOf(thirdId)
        subId > 0 -> Model.categoryIds(subId)
            topId > 0 -> Model.categoryIds(topId)
            else -> null
        }
        val filtered = if (visibleIds == null) cards
        else cards.filter { it.book.categoryId in visibleIds }

        if (cards.isEmpty()) {
            body.addView(
                Ui.emptyState(
                    ctx, R.drawable.ic_bank, "题库还是空的",
                    "支持 PDF（含目录/末尾答案）、粘贴文本、图片题目、JSON 题库",
                    "导入题库"
                ) { nav.push(ImportScreen(nav)) }
            )
        } else if (filtered.isEmpty()) {
            body.addView(Ui.emptyState(ctx, R.drawable.ic_bank, "这个分类下没有题库", "换个分类看看"))
        }

        for (card in filtered) {
            body.addView(bookRow(ctx, card))
        }

        if (cards.isNotEmpty()) {
            body.addView(Ui.primaryButton(ctx, "＋ 导入题库") { nav.push(ImportScreen(nav)) })
        }
        return root
    }

    private fun summary(ctx: Context, books: Int, questions: Int, needsFix: Int): View {
        val card = Ui.card(ctx, 16)
        val body = card.getChildAt(0) as LinearLayout
        val row = Ui.row(ctx)
        row.addView(cell(ctx, "$books", "本题库"))
        row.addView(cell(ctx, "$questions", "道题"))
        row.addView(cell(ctx, "$needsFix", "待修正"))
        body.addView(row)
        return card
    }

    private fun cell(ctx: Context, value: String, label: String): View {
        val col = Ui.column(ctx)
        val v = Ui.text(ctx, value, 22f, C.text(ctx), true)
        v.gravity = Gravity.CENTER
        val l = Ui.text(ctx, label, 11.5f, C.text3(ctx))
        l.gravity = Gravity.CENTER
        l.setPadding(0, ctx.dp(4f), 0, 0)
        col.addView(v)
        col.addView(l)
        col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        return col
    }

    // ---------------- 两级分类 ----------------

    private fun categorySection(ctx: Context): View {
        val wrap = Ui.column(ctx)
        val tops = Model.listTopCategories()

        // 第一行只放「全部 / ＋ 一级」，分类放到下一行，避免分类挤在「全部」右边
        val row1 = Ui.row(ctx)
        row1.addView(Ui.chip(ctx, "全部", topId == 0L) {
            topId = 0L
            subId = 0L
            nav.refresh()
        })
        row1.addView(Ui.chip(ctx, "＋ 一级", false) { newCategory(ctx, 0L) })
        // 没选一级时也能直接建二级：先选归属的一级，再输入名字
        row1.addView(Ui.chip(ctx, "＋ 分类", false) { CategoryPicker.create(ctx) { nav.refresh() } })
        wrap.addView(row1)

        if (tops.isNotEmpty()) {
            val rowTops = Ui.row(ctx)
            for (t in tops) {
                val chip = Ui.chip(ctx, t.name, topId == t.id) {
                    topId = t.id
                    subId = 0L
                    nav.refresh()
                }
                chip.setOnLongClickListener {
                    categoryActions(ctx, t)
                    true
                }
                rowTops.addView(chip)
            }
            val s1 = HorizontalScrollView(ctx)
            s1.isHorizontalScrollBarEnabled = false
            s1.addView(rowTops)
            s1.setPadding(0, ctx.dp(8f), 0, 0)
            wrap.addView(s1)
        }

        if (topId > 0) {
            val subs = Model.listSubCategories(topId)
            val row2 = Ui.row(ctx)
            row2.addView(Ui.chip(ctx, "本级全部", subId == 0L) {
                subId = 0L
                nav.refresh()
            })
            for (s in subs) {
                val chip = Ui.chip(ctx, s.name, subId == s.id) {
                    subId = s.id
                    thirdId = 0L
                    nav.refresh()
                }
                chip.setOnLongClickListener {
                    categoryActions(ctx, s)
                    true
                }
                row2.addView(chip)
            }
            row2.addView(Ui.chip(ctx, "＋ 二级", false) { newCategory(ctx, topId) })
            val s2 = HorizontalScrollView(ctx)
            s2.isHorizontalScrollBarEnabled = false
            s2.addView(row2)
            s2.setPadding(0, ctx.dp(8f), 0, 0)
            wrap.addView(s2)
        }

        // 三级分类（选了二级才出现）
        if (subId > 0) {
            val thirds = Model.listSubCategories(subId)
            val row3 = Ui.row(ctx)
            row3.addView(Ui.chip(ctx, "本级全部", thirdId == 0L) {
                thirdId = 0L
                nav.refresh()
            })
            for (x in thirds) {
                val chip = Ui.chip(ctx, x.name, thirdId == x.id) {
                    thirdId = x.id
                    nav.refresh()
                }
                chip.setOnLongClickListener {
                    categoryActions(ctx, x)
                    true
                }
                row3.addView(chip)
            }
            row3.addView(Ui.chip(ctx, "＋ 三级", false) { newCategory(ctx, subId) })
            val s3 = HorizontalScrollView(ctx)
            s3.isHorizontalScrollBarEnabled = false
            s3.addView(row3)
            s3.setPadding(0, ctx.dp(8f), 0, 0)
            wrap.addView(s3)
        }
        return wrap
    }

    private fun categoryActions(ctx: Context, category: Category) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("重命名" to {
            Ui.input(ctx, "重命名分类", "分类名称", category.name) { name ->
                if (name.isNotBlank()) {
                    Model.renameCategory(category.id, name)
                    nav.refresh()
                }
            }
        })
        if (category.isTop) {
            items.add("新建二级分类" to { newCategory(ctx, category.id) })
        }
        items.add("删除分类" to {
            Ui.confirm(
                ctx, "删除分类",
                "「${category.name}」下的题库会变成「不分类」，分类本身会被删除。",
                danger = true
            ) {
                Model.deleteCategory(category.id)
                if (topId == category.id || subId == category.id) {
                    topId = 0L
                    subId = 0L
                }
                nav.refresh()
            }
        })
        Ui.sheetActions(ctx, category.name, items)
    }

    /** 全部状态下新建二级：先选一级，再输名字。 */
    private fun newSubUnderAll(ctx: Context, tops: List<com.quizhub.app.data.Category>) {
        Ui.sheetActions(
            ctx, "选择二级分类的上级",
            tops.map { c -> c.name to { askSubName(ctx, c.id) } }
        )
    }

    private fun askSubName(ctx: Context, parentId: Long) {
        Ui.input(ctx, "新建二级分类", "分类名称") { name ->
            if (name.isNotBlank()) {
                Model.addCategory(name, parentId)
                nav.refresh()
            }
        }
    }

    private fun newCategory(ctx: Context, parentId: Long) {
        val title = if (parentId == 0L) "新建一级分类" else "新建二级分类"
        Ui.input(ctx, title, "分类名称") { name ->
            if (name.isNotBlank()) {
                Model.addCategory(name, parentId)
                nav.refresh()
            }
        }
    }

    // ---------------- 书本 ----------------

    private fun bookRow(ctx: Context, card: BookCard): View {
        val book = card.book
        val wrap = Ui.card(ctx, 16) { nav.push(BookScreen(nav, book.id)) }
        val body = wrap.getChildAt(0) as LinearLayout

        val top = Ui.row(ctx)
        top.addView(
            Ui.text(ctx, book.title, 16f, C.text(ctx), true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val fix = Model.needsFixCount(book.id)
        if (fix > 0) top.addView(Ui.badge(ctx, "待修正 $fix", C.warn(ctx), C.warnSoft(ctx)))
        body.addView(top)

        val cat = if (book.categoryId > 0) Model.categoryName(book.categoryId) else ""
        val meta = buildString {
            append("${card.groupCount} 组 · ${card.questionCount} 题")
            if (cat.isNotBlank()) append(" · $cat")
            if (card.answered > 0) append(" · 已做 ${card.answered} 题 · 正确率 ${Stats.percent(card.accuracy)}")
        }
        body.addView(
            Ui.text(ctx, meta, 12f, C.text2(ctx)).apply {
                setPadding(0, ctx.dp(6f), 0, 0)
                maxLines = 2
            }
        )
        wrap.setOnLongClickListener {
            BookOps.menu(ctx, nav, book.id) { nav.refresh() }
            true
        }
        return wrap
    }
}
