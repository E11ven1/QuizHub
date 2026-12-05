package com.quizhub.app.ui.screens

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.quizhub.app.R
import com.quizhub.app.data.Group
import com.quizhub.app.data.Model
import com.quizhub.app.data.Rules
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/** 选组页：选分组 + 选看答案时机（含每 N 题输入）。 */
class GroupsScreen(nav: Nav, private val bookId: Long) : Screen(nav) {

    private var mode: String = Model.answerMode
    private var batchN: Int = Model.nPerBatch

    override fun createView(ctx: Context): View {
        val book = Model.getBook(bookId)
        val root = Ui.page(ctx)
        root.addView(Ui.toolbar(ctx, book?.title ?: "题库", { nav.pop() }))

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        body.addView(modeCard(ctx))
        body.addView(Ui.vspace(ctx, 6))

        val groups = Model.listGroups(bookId)
        val total = Model.questionCount(bookId)
        val all = Ui.primaryButton(ctx, "整本练习 · 共 $total 题") { start(0L) }
        body.addView(all)

        body.addView(Ui.sectionHeader(ctx, "选择分组", "${groups.size} 组"))
        if (groups.isEmpty()) {
            body.addView(Ui.emptyState(ctx, R.drawable.ic_bank, "还没有分组", "去导入题库，或先在题目列表里看看"))
        }
        for (g in groups) {
            body.addView(groupCard(ctx, g))
        }
        return root
    }

    private fun modeCard(ctx: Context): View {
        val card = Ui.card(ctx, 16)
        val body = card.getChildAt(0) as LinearLayout
        body.addView(Ui.text(ctx, "看答案时机", 14f, C.text(ctx), true))

        val modes = listOf(Rules.MODE_MANUAL, Rules.MODE_EVERY_N, Rules.MODE_GROUP)
        val labels = listOf("手动查看", "每 N 题", "整组做完")
        val current = modes.indexOf(mode).coerceAtLeast(0)
        body.addView(
            Ui.segmented(ctx, labels, current) { i ->
                mode = modes[i]
                Model.putSetting(Model.KEY_MODE, mode)
                nav.refresh()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ctx.dp(12f) }
            }
        )

        if (mode == Rules.MODE_EVERY_N) {
            val row = Ui.row(ctx)
            row.setPadding(0, ctx.dp(12f), 0, 0)
            row.addView(Ui.text(ctx, "每", 14f, C.text2(ctx)))
            val e = Ui.editText(ctx, "10", batchN.toString(), numeric = true)
            e.setText(batchN.toString())
            e.layoutParams = LinearLayout.LayoutParams(ctx.dp(64f), ctx.dp(44f)).apply {
                leftMargin = ctx.dp(8f)
                rightMargin = ctx.dp(8f)
            }
            e.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    val v = s?.toString()?.toIntOrNull() ?: return
                    if (v in 1..200) {
                        batchN = v
                        Model.putSetting(Model.KEY_N, v.toString())
                    }
                }
            })
            row.addView(e)
            row.addView(Ui.text(ctx, "题显示一次答案", 14f, C.text2(ctx)))
            body.addView(row)
        }
        return card
    }

    private fun groupCard(ctx: Context, group: Group): View {
        val count = Model.groupQuestionCount(group.id)
        val card = Ui.card(ctx, 14) { start(group.id) }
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
                    "开始分组练习" to { start(group.id) },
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

    private fun start(groupId: Long) {
        Model.putSetting(Model.KEY_MODE, mode)
        Model.putSetting(Model.KEY_N, batchN.toString())
        val sid = Model.createSession(bookId, groupId, mode, batchN)
        nav.push(QuizScreen(nav, sid))
    }
}
