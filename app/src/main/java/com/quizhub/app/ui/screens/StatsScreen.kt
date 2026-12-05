package com.quizhub.app.ui.screens

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.Attempt
import com.quizhub.app.data.Model
import com.quizhub.app.data.Stats
import com.quizhub.app.ui.BarChartView
import com.quizhub.app.ui.C
import com.quizhub.app.ui.LineChartView
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.PieChartView
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/** 统计：双口径、近 7 天题量/正确率、答题构成饼图、按题库、最慢的题。 */
class StatsScreen(nav: Nav) : Screen(nav) {

    override val showsBottomBar: Boolean = true

    private var exam = false
    /** 统计天数（近 N 天），可在页面上切换 */
    private var rangeDays = 7

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(
            Ui.toolbar(
                ctx, "统计", null,
                listOf(Ui.icon(ctx, R.drawable.ic_settings, C.text2(ctx), 22) { nav.push(SettingsScreen(nav)) })
            )
        )

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        body.addView(
            Ui.segmented(ctx, listOf("刷题口径（含重复）", "考试口径（看首答）"), if (exam) 1 else 0) { i ->
                exam = i == 1
                nav.refresh()
            }
        )

        val attempts = Model.allAttempts()
        val summary = Stats.summarize(attempts, exam)
        val avg = Stats.avgMs(attempts, Model.avgThresholdMs)
        val daily = Stats.daily(attempts, rangeDays)

        // 总览
        val card = Ui.card(ctx, 20)
        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = ctx.dp(12f) }
        val cb = card.getChildAt(0) as LinearLayout
        val percent = Ui.text(ctx, Stats.percent(summary.accuracy), 44f, C.primary(ctx), true)
        percent.gravity = Gravity.CENTER
        cb.addView(percent)
        val label = Ui.text(ctx, "总正确率", 12f, C.text2(ctx))
        label.gravity = Gravity.CENTER
        cb.addView(label)

        val row = Ui.row(ctx)
        row.setPadding(0, ctx.dp(18f), 0, 0)
        row.addView(cell(ctx, "${summary.count}", "作答次数"))
        row.addView(cell(ctx, "${summary.correct}", "答对"))
        row.addView(cell(ctx, Stats.formatMs(avg), "平均每题"))
        cb.addView(row)
        body.addView(card)

        // 时间范围
        val ranges = listOf(7, 30, 90)
        val rangeSeg = Ui.segmented(ctx, listOf("近 7 天", "近 30 天", "近 90 天"), ranges.indexOf(rangeDays).coerceAtLeast(0)) { i ->
            rangeDays = ranges[i]
            nav.refresh()
        }
        rangeSeg.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = ctx.dp(12f) }
        body.addView(rangeSeg)

        // 近 N 天题量（柱状）
        val range = if (daily.isEmpty()) "" else "${daily.first().day} ~ ${daily.last().day}"
        body.addView(Ui.sectionHeader(ctx, "近 $rangeDays 天做题量", range))
        val barCard = Ui.card(ctx, 14)
        val bb = barCard.getChildAt(0) as LinearLayout
        val bar = BarChartView(ctx)
        bar.setData(daily.map { it.count }, daily.map { dayLabel(it.day) })
        bb.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(120f)))
        body.addView(barCard)

        // 近 7 天正确率（折线）
        body.addView(Ui.sectionHeader(ctx, "近 $rangeDays 天正确率", "共 ${daily.sumOf { it.correct }}/${daily.sumOf { it.count }} 题"))
        val lineCard = Ui.card(ctx, 14)
        val lb = lineCard.getChildAt(0) as LinearLayout
        val line = LineChartView(ctx)
        line.submit(
            daily.map { d -> if (d.count == 0) -1f else d.correct.toFloat() / d.count },
            daily.map { dayLabel(it.day) }
        )
        lb.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(150f)))
        body.addView(lineCard)

        // 答题构成（饼图）
        val rightCount = attempts.count { it.correct }
        val wrongCount = attempts.size - rightCount
        if (attempts.isNotEmpty()) {
            body.addView(Ui.sectionHeader(ctx, "答题构成", "正确 / 错误"))
            val pieCard = Ui.card(ctx, 14)
            val pb = pieCard.getChildAt(0) as LinearLayout
            pb.addView(
                legendRow(ctx, "答对", rightCount, attempts.size, C.success(ctx)),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            pb.addView(
                legendRow(ctx, "答错", wrongCount, attempts.size, C.error(ctx)),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            val pie = PieChartView(ctx)
            pie.submit(
                listOf(
                    PieChartView.Slice("答对", rightCount, C.success(ctx)),
                    PieChartView.Slice("答错", wrongCount, C.error(ctx))
                )
            )
            pb.addView(pie, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(170f)))
            body.addView(pieCard)
        }

        // 按题库
        val books = Model.listBooks()
        val bookRows = books.map { it to Model.attemptsOfBook(it.id) }.filter { it.second.isNotEmpty() }
        body.addView(Ui.sectionHeader(ctx, "按题库", "${bookRows.size} 本"))
        if (bookRows.isEmpty()) {
            body.addView(Ui.text(ctx, "还没有作答记录，去刷几题吧", 12f, C.text3(ctx)))
        }
        for ((book, list) in bookRows) {
            val s = Stats.summarize(list, exam)
            val item = Ui.card(ctx, 14)
            val ib = item.getChildAt(0) as LinearLayout
            val r = Ui.row(ctx)
            r.addView(
                Ui.text(ctx, book.title, 14.5f, C.text(ctx), true).apply { maxLines = 1 },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            r.addView(Ui.text(ctx, Stats.percent(s.accuracy), 15f, C.primary(ctx), true))
            ib.addView(r)
            val bookTone = when {
                s.accuracy < 0.6 -> C.error(ctx)
                s.accuracy < 0.8 -> C.warn(ctx)
                else -> C.success(ctx)
            }
            ib.addView(
                accuracyBar(ctx, s.accuracy.toFloat(), bookTone),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(6f)).apply {
                    topMargin = ctx.dp(8f)
                }
            )
            ib.addView(
                Ui.text(ctx, "${s.count} 次作答 · 答对 ${s.correct}", 11.5f, C.text2(ctx)).apply {
                    setPadding(0, ctx.dp(6f), 0, 0)
                }
            )
            item.setOnClickListener { nav.push(BookScreen(nav, book.id)) }
            body.addView(item)
        }

        // 按分类（一级分类，含其二级分类下的题库）
        val topCats = Model.listTopCategories()
        val catRows = topCats.map { cat ->
            val ids = Model.categoryIds(cat.id).toSet()
            val list = books.filter { it.categoryId in ids }.flatMap { Model.attemptsOfBook(it.id) }
            cat to list
        }.filter { it.second.isNotEmpty() }
        // 薄弱环节：有分类按分类（言语理解/数量关系/判断推理…），没分类就先按题库
        val weakSource: List<Pair<String, List<Attempt>>> = if (catRows.isNotEmpty()) {
            catRows.map { it.first.name to it.second }
        } else {
            bookRows.map { it.first.title to it.second }
        }
        if (weakSource.isNotEmpty()) {
            // 按正确率从低到高排：越靠上越薄弱，配进度条一眼看出差距
            val ranked = weakSource.map { it to Stats.summarize(it.second, exam) }.sortedBy { it.second.accuracy }
            body.addView(
                Ui.sectionHeader(
                    ctx, "薄弱环节",
                    if (catRows.isNotEmpty()) "按分类，越靠上越薄弱" else "按题库，越靠上越薄弱"
                )
            )
            for ((pair, s) in ranked) {
                val name = pair.first
                val list = pair.second
                val tone = when {
                    s.accuracy < 0.6 -> Triple("薄弱", C.error(ctx), C.errorSoft(ctx))
                    s.accuracy < 0.8 -> Triple("待加强", C.warn(ctx), C.warnSoft(ctx))
                    else -> Triple("稳", C.success(ctx), C.successSoft(ctx))
                }
                val item = Ui.card(ctx, 14) { nav.push(BankScreen(nav)) }
                val ib = item.getChildAt(0) as LinearLayout
                val r = Ui.row(ctx)
                r.addView(
                    Ui.text(ctx, name, 14.5f, C.text(ctx), true).apply { maxLines = 1 },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                r.addView(Ui.badge(ctx, tone.first, tone.second, tone.third))
                val pct = Ui.text(ctx, Stats.percent(s.accuracy), 15f, tone.second, true)
                pct.setPadding(ctx.dp(8f), 0, 0, 0)
                r.addView(pct)
                ib.addView(r)
                ib.addView(
                    accuracyBar(ctx, s.accuracy.toFloat(), tone.second),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(8f)).apply {
                        topMargin = ctx.dp(10f)
                    }
                )
                ib.addView(
                    Ui.text(
                        ctx,
                        "${s.count} 次作答 · 答对 ${s.correct} · 平均每题 ${Stats.formatMs(Stats.avgMs(list, Model.avgThresholdMs))}",
                        11.5f, C.text2(ctx)
                    ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
                )
                body.addView(item)
            }
        }

        // 按月汇总（日历式：年 → 月）
        val monthRows = attempts.groupBy { monthKey(it.at) }.toList().sortedByDescending { it.first }
        if (monthRows.isNotEmpty()) {
            body.addView(Ui.sectionHeader(ctx, "按月汇总", "近 ${minOf(12, monthRows.size)} 个月"))
            for ((month, list) in monthRows.take(12)) {
                val s = Stats.summarize(list, exam)
                val item = Ui.card(ctx, 14)
                val ib = item.getChildAt(0) as LinearLayout
                val r = Ui.row(ctx)
                r.addView(
                    Ui.text(ctx, month, 14f, C.text(ctx), true),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                r.addView(Ui.text(ctx, "${s.count} 题 · ${Stats.percent(s.accuracy)}", 12.5f, C.text2(ctx)))
                ib.addView(r)
                body.addView(item)
            }
        }

        // 最慢的题
        val slowest = slowestQuestions(attempts)
        if (slowest.isNotEmpty()) {
            body.addView(Ui.sectionHeader(ctx, "最慢的题", "Top ${slowest.size}"))
            for ((questionId, avgMs, count) in slowest) {
                val q = Model.getQuestion(questionId) ?: continue
                val item = Ui.card(ctx, 14) { nav.push(QStatScreen(nav, questionId)) }
                val ib = item.getChildAt(0) as LinearLayout
                val t = Ui.text(ctx, q.stem.ifBlank { "（图片题）" }, 13.5f, C.text(ctx), false, 1.4f)
                t.maxLines = 2
                t.ellipsize = android.text.TextUtils.TruncateAt.END
                ib.addView(t)
                ib.addView(
                    Ui.text(ctx, "平均 ${Stats.formatMs(avgMs)} · $count 次", 11.5f, C.text3(ctx)).apply {
                        setPadding(0, ctx.dp(6f), 0, 0)
                    }
                )
                body.addView(item)
            }
        }

        return root
    }

    /** 一条水平进度条：底轨 + 按比例的圆角填充。 */
    private fun accuracyBar(ctx: Context, ratio: Float, color: Int): View {
        val wrap = LinearLayout(ctx)
        wrap.orientation = LinearLayout.HORIZONTAL
        wrap.background = GradientDrawable().apply {
            cornerRadius = ctx.dp(4f).toFloat()
            setColor(C.surface2(ctx))
        }
        val fillWeight = (ratio * 100f).coerceIn(1f, 100f)
        val fill = View(ctx)
        fill.background = GradientDrawable().apply {
            cornerRadius = ctx.dp(4f).toFloat()
            setColor(color)
        }
        wrap.addView(fill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, fillWeight))
        wrap.addView(View(ctx), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 100f - fillWeight))
        return wrap
    }

    /** 2026-12-04 → 12/04 */
    private fun dayLabel(day: String): String {
        val parts = day.split("-")
        return if (parts.size == 3) "${parts[1].toInt()}/${parts[2].toInt()}" else day
    }

    /** 2026-12 → 2026 年 12 月 */
    private fun monthKey(at: Long): String {
        val f = java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.getDefault())
        val parts = f.format(java.util.Date(at)).split("-")
        return "${parts[0]} 年 ${parts[1].toInt()} 月"
    }

    private fun legendRow(ctx: Context, label: String, value: Int, total: Int, color: Int): View {
        val row = Ui.row(ctx)
        row.setPadding(0, ctx.dp(4f), 0, ctx.dp(4f))
        val dot = View(ctx)
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        row.addView(dot, LinearLayout.LayoutParams(ctx.dp(10f), ctx.dp(10f)).apply {
            rightMargin = ctx.dp(8f)
        })
        row.addView(
            Ui.text(ctx, label, 13f, C.text2(ctx)),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val pct = if (total == 0) "0%" else "${value * 100 / total}%"
        row.addView(Ui.text(ctx, "$value · $pct", 12.5f, C.text3(ctx)))
        return row
    }

    private fun slowestQuestions(attempts: List<Attempt>): List<Triple<Long, Long, Int>> {
        val grouped = attempts.groupBy { it.questionId }
        return grouped.map { (qid, list) ->
            Triple(qid, Stats.avgMs(list, Model.avgThresholdMs), list.size)
        }.filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(5)
    }

    private fun cell(ctx: Context, value: String, label: String): View {
        val col = Ui.column(ctx)
        val v = Ui.text(ctx, value, 17f, C.text(ctx), true)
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
