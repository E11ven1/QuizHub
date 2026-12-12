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
    private var filterYear = 0
    private var filterMonth = 0
    private var calYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    private var calMonth = java.util.Calendar.getInstance().get(java.util.Calendar.MONTH)
    private var selectedDay = ""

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

        val allAttempts = Model.allAttempts()
        val attempts = allAttempts.filter { a ->
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = a.at }
            val y = cal.get(java.util.Calendar.YEAR)
            val m = cal.get(java.util.Calendar.MONTH) + 1
            (filterYear == 0 || y == filterYear) && (filterMonth == 0 || m == filterMonth)
        }
        // 时间筛选
        val filterRow = Ui.row(ctx)
        val years = allAttempts.map {
            java.util.Calendar.getInstance().apply { timeInMillis = it.at }.get(java.util.Calendar.YEAR)
        }.distinct().sortedDescending()
        filterRow.addView(Ui.chip(ctx, if (filterYear == 0) "全部年份" else "${filterYear} 年", filterYear != 0) {
            val items = listOf("全部年份") + years.map { "${it} 年" }
            Ui.choose(ctx, "选择年份", items) { i ->
                filterYear = if (i == 0) 0 else years[i - 1]
                filterMonth = 0
                nav.refresh()
            }
        })
        filterRow.addView(Ui.chip(ctx, if (filterMonth == 0) "全部月份" else "${filterMonth} 月", filterMonth != 0) {
            val items = listOf("全部月份") + (1..12).map { "${it} 月" }
            Ui.choose(ctx, "选择月份", items) { i ->
                filterMonth = if (i == 0) 0 else i
                nav.refresh()
            }
        })
        body.addView(filterRow)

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

        // 按分类（自己建的所有层级分类，显示完整路径）
        val allCats = Model.listCategories()
        val catRows = allCats.mapNotNull { cat ->
            val ids = Model.categoryIds(cat.id).toSet()
            val list = books.filter { it.categoryId in ids }.flatMap { Model.attemptsOfBook(it.id) }
            if (list.isEmpty()) null else cat to list
        }
        // 薄弱环节：有分类按分类（言语理解/数量关系/判断推理…），没分类就先按题库
        val weakSource: List<Pair<String, List<Attempt>>> = if (catRows.isNotEmpty()) {
            catRows.map { catPath(it.first) to it.second }
        } else {
            bookRows.map { it.first.title to it.second }
        }
        // 按分类列表
        if (catRows.isNotEmpty()) {
            body.addView(Ui.sectionHeader(ctx, "按分类", "含二级/三级"))
            for ((cat, list) in catRows.sortedByDescending { it.second.size }) {
                val s = Stats.summarize(list, exam)
                val item = Ui.card(ctx, 14) { nav.push(BankScreen(nav)) }
                val ib = item.getChildAt(0) as LinearLayout
                val r = Ui.row(ctx)
                r.addView(
                    Ui.text(ctx, catPath(cat), 14.5f, C.text(ctx), true).apply { maxLines = 1 },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                r.addView(Ui.text(ctx, Stats.percent(s.accuracy), 15f, C.primary(ctx), true))
                ib.addView(r)
                ib.addView(
                    accuracyBar(ctx, s.accuracy.toFloat(), toneOf(ctx, s.accuracy)),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(6f)).apply {
                        topMargin = ctx.dp(8f)
                    }
                )
                ib.addView(Ui.text(ctx, "${s.count} 次作答 · 答对 ${s.correct}", 11.5f, C.text2(ctx)).apply {
                    setPadding(0, ctx.dp(6f), 0, 0)
                })
                body.addView(item)
            }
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

        // 打卡日历（GitHub 风格：颜色越深做得越多，点某天看正确率）
        body.addView(Ui.sectionHeader(ctx, "打卡日历", "%d-%02d".format(calYear, calMonth + 1)))
        body.addView(calendarCard(ctx, attempts))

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

    /** 打卡日历：7 列网格，颜色深浅表示当天题量；点某天显示当天正确率。 */
    private fun calendarCard(ctx: Context, attempts: List<Attempt>): View {
        val card = Ui.card(ctx, 14)
        val body = card.getChildAt(0) as LinearLayout

        val head = Ui.row(ctx)
        head.addView(Ui.textButton(ctx, "‹ 上月", C.text2(ctx)) {
            calMonth--
            if (calMonth < 0) { calMonth = 11; calYear-- }
            nav.refresh()
        })
        head.addView(Ui.text(ctx, "%d 年 %d 月".format(calYear, calMonth + 1), 14f, C.text(ctx), true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { gravity = Gravity.CENTER })
        head.addView(Ui.textButton(ctx, "下月 ›", C.text2(ctx)) {
            calMonth++
            if (calMonth > 11) { calMonth = 0; calYear++ }
            nav.refresh()
        })
        body.addView(head)

        // 每天聚合
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
        val byDay = HashMap<String, IntArray>()
        for (a in attempts) {
            val k = fmt.format(java.util.Date(a.at))
            val row = byDay.getOrPut(k) { IntArray(2) }
            row[0]++
            if (a.correct) row[1]++
        }

        val cal = java.util.Calendar.getInstance()
        cal.set(calYear, calMonth, 1)
        val daysInMonth = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
        val firstDow = cal.get(java.util.Calendar.DAY_OF_WEEK) - 1 // 周日=0

        val week = Ui.row(ctx)
        for (w in listOf("日", "一", "二", "三", "四", "五", "六")) {
            val tv = Ui.text(ctx, w, 10.5f, C.text3(ctx))
            tv.gravity = Gravity.CENTER
            week.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        body.addView(week)

        val grid = LinearLayout(ctx)
        grid.orientation = LinearLayout.VERTICAL
        var rowView = Ui.row(ctx)
        repeat(firstDow) {
            rowView.addView(View(ctx), LinearLayout.LayoutParams(0, ctx.dp(34f), 1f))
        }
        var col = firstDow
        for (d in 1..daysInMonth) {
            val key = "%04d-%02d-%02d".format(calYear, calMonth + 1, d)
            val row = byDay[key]
            val n = row?.get(0) ?: 0
            val tone = when {
                n == 0 -> C.surface2(ctx)
                n <= 2 -> blend(C.primarySoft(ctx), C.primary(ctx), 0.25f)
                n <= 5 -> blend(C.primarySoft(ctx), C.primary(ctx), 0.5f)
                n <= 10 -> blend(C.primarySoft(ctx), C.primary(ctx), 0.75f)
                else -> C.primary(ctx)
            }
            val box = Ui.text(ctx, "$d", 11f, if (n == 0) C.text3(ctx) else android.graphics.Color.WHITE)
            box.gravity = Gravity.CENTER
            box.background = GradientDrawable().apply {
                cornerRadius = ctx.dp(6f).toFloat()
                setColor(tone)
            }
            box.setOnClickListener {
                selectedDay = if (n == 0) "$key：这天没有做题" else {
                    val acc = row?.get(1)!!.toDouble() / n
                    "$key：做了 $n 题，正确率 ${Stats.percent(acc)}"
                }
                nav.refresh()
            }
            rowView.addView(box, LinearLayout.LayoutParams(0, ctx.dp(34f), 1f).apply {
                setMargins(ctx.dp(1.5f), ctx.dp(1.5f), ctx.dp(1.5f), ctx.dp(1.5f))
            })
            col++
            if (col == 7) {
                grid.addView(rowView)
                rowView = Ui.row(ctx)
                col = 0
            }
        }
        if (col > 0) {
            while (col < 7) {
                rowView.addView(View(ctx), LinearLayout.LayoutParams(0, ctx.dp(34f), 1f))
                col++
            }
            grid.addView(rowView)
        }
        body.addView(grid)

        val detail = Ui.text(
            ctx,
            selectedDay.ifEmpty {
                val total = byDay.filterKeys { it.startsWith("%04d-%02d".format(calYear, calMonth + 1)) }.values.sumOf { it[0] }
                "本月共 $total 题 · 点日期看当天正确率"
            },
            12f, C.text2(ctx)
        ).apply { setPadding(0, ctx.dp(8f), 0, 0) }
        body.addView(detail)
        return card
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val r = (android.graphics.Color.red(a) * (1 - t) + android.graphics.Color.red(b) * t).toInt()
        val g = (android.graphics.Color.green(a) * (1 - t) + android.graphics.Color.green(b) * t).toInt()
        val bl = (android.graphics.Color.blue(a) * (1 - t) + android.graphics.Color.blue(b) * t).toInt()
        return android.graphics.Color.rgb(r, g, bl)
    }

    /** 分类完整路径：一级 / 二级 / 三级 */
    private fun catPath(cat: com.quizhub.app.data.Category): String {
        val parts = ArrayList<String>()
        var cur: com.quizhub.app.data.Category? = cat
        var guard = 0
        while (cur != null && guard < 5) {
            parts.add(0, cur.name)
            cur = if (cur.parentId == 0L) null else Model.listCategories().firstOrNull { it.id == cur.parentId }
            guard++
        }
        return parts.joinToString(" / ")
    }

    private fun toneOf(ctx: Context, acc: Double): Int = when {
        acc < 0.6 -> C.error(ctx)
        acc < 0.8 -> C.warn(ctx)
        else -> C.success(ctx)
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
