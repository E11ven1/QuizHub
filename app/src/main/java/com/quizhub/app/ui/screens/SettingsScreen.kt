package com.quizhub.app.ui.screens

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.quizhub.app.R
import com.quizhub.app.QuizHubApp
import com.quizhub.app.data.Backup
import com.quizhub.app.data.Db
import com.quizhub.app.data.Model
import com.quizhub.app.data.Rules
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 设置：深色模式、默认时机、N、错题阈值、备份导出/恢复。 */
class SettingsScreen(nav: Nav) : Screen(nav) {

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        root.addView(Ui.toolbar(ctx, "设置", { nav.pop() }))

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        body.addView(Ui.sectionHeader(ctx, "外观"))
        val themeCard = Ui.card(ctx, 14)
        val tb = themeCard.getChildAt(0) as LinearLayout
        tb.addView(Ui.text(ctx, "深色模式", 14f, C.text(ctx)))
        val themes = listOf("system", "light", "dark")
        tb.addView(
            Ui.segmented(ctx, listOf("跟随系统", "浅色", "深色"), themes.indexOf(Model.theme).coerceAtLeast(0)) { i ->
                Model.putSetting(Model.KEY_THEME, themes[i])
                QuizHubApp.applyTheme(themes[i])
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ctx.dp(10f) }
            }
        )
        body.addView(themeCard)

        // 题目字号：答题页题干/选项按这里的比例缩放
        val fontCard = Ui.card(ctx, 14)
        val fb = fontCard.getChildAt(0) as LinearLayout
        fb.addView(Ui.text(ctx, "题目字号", 14f, C.text(ctx)))
        val scales = listOf(90, 100, 110, 125)
        val curPct = (Model.questionScale * 100).toInt()
        fb.addView(
            Ui.segmented(ctx, listOf("小", "标准", "大", "特大"), scales.indexOfFirst { it >= curPct }.coerceAtLeast(0)) { i ->
                Model.setQuestionScale(scales[i])
                Ui.toast(ctx, "题目字号已设为「${listOf("小", "标准", "大", "特大")[i]}」")
                nav.refresh()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ctx.dp(10f) }
            }
        )
        body.addView(fontCard)

        // 乱序出题
        val shuffleCard = Ui.card(ctx, 14)
        val sb = shuffleCard.getChildAt(0) as LinearLayout
        sb.addView(Ui.text(ctx, "乱序出题", 14f, C.text(ctx)))
        sb.addView(
            Ui.text(ctx, "开启后整本/整组练习的题目顺序会打乱；错题重练始终乱序", 11.5f, C.text2(ctx))
                .apply { setPadding(0, ctx.dp(4f), 0, 0) }
        )
        sb.addView(
            Ui.segmented(ctx, listOf("关", "开"), if (Model.shufflePractice) 1 else 0) { i ->
                Model.setShufflePractice(i == 1)
                nav.refresh()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ctx.dp(10f) }
            }
        )
        body.addView(shuffleCard)

        body.addView(Ui.sectionHeader(ctx, "练习"))
        val practiceCard = Ui.card(ctx, 14)
        val pb = practiceCard.getChildAt(0) as LinearLayout
        pb.addView(Ui.text(ctx, "默认看答案时机", 14f, C.text(ctx)))
        val modes = listOf(Rules.MODE_MANUAL, Rules.MODE_EVERY_N, Rules.MODE_GROUP)
        pb.addView(
            Ui.segmented(ctx, listOf("手动查看", "每 N 题", "整组做完"), modes.indexOf(Model.answerMode).coerceAtLeast(0)) { i ->
                Model.putSetting(Model.KEY_MODE, modes[i])
                nav.refresh()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ctx.dp(10f) }
            }
        )
        pb.addView(Ui.divider(ctx))
        pb.addView(settingRow(ctx, "每 N 题", "默认 ${Model.nPerBatch} 题") {
            numberDialog(ctx, "每 N 题显示答案", "1 ~ 200", Model.nPerBatch, 1, 200) { v ->
                Model.putSetting(Model.KEY_N, v.toString())
                nav.refresh()
            }
        })
        pb.addView(settingRow(ctx, "错题移出阈值", if (Model.exitN == 0) "不自动移出" else "连续答对 ${Model.exitN} 次移出") {
            numberDialog(ctx, "连续答对几次移出错题本", "0 表示不自动移出", Model.exitN, 0, 20) { v ->
                Model.putSetting(Model.KEY_EXIT_N, v.toString())
                nav.refresh()
            }
        })
        pb.addView(settingRow(ctx, "平均用时上限", if (Model.avgThresholdMs <= 0) "不限制" else "${Model.avgThresholdMs / 60000} 分钟") {
            numberDialog(ctx, "平均用时上限（分钟）", "0 表示不限制", (Model.avgThresholdMs / 60000).toInt(), 0, 120) { v ->
                Model.putSetting(Model.KEY_TIMEOUT_MIN, v.toString())
                nav.refresh()
            }
        })
        body.addView(practiceCard)

        // 复习/显示选项
        body.addView(Ui.sectionHeader(ctx, "题目显示"))
        val displayCard = Ui.card(ctx, 14)
        val dc = displayCard.getChildAt(0) as LinearLayout
        dc.addView(settingRow(
            ctx, "自动拆分图形选项",
            if (com.quizhub.app.data.Model.splitOptionImages) "已开启：一张图含四个选项时切成 A/B/C/D 四张小图"
            else "关闭（推荐）：选项只显示 A/B/C/D 字母，图形看题干大图"
        ) {
            com.quizhub.app.data.Model.putSetting(
                com.quizhub.app.data.Model.KEY_SPLIT_OPTIONS,
                if (com.quizhub.app.data.Model.splitOptionImages) "0" else "1"
            )
            nav.refresh()
        })
        body.addView(displayCard)

        body.addView(Ui.sectionHeader(ctx, "数据"))
        val dataCard = Ui.card(ctx, 14)
        val db = dataCard.getChildAt(0) as LinearLayout
        db.addView(settingRow(ctx, "导出全部数据", "题库 + 分组 + 题目（含图片）+ 作答记录 + 错题本 + 分类 + 设置") { export(ctx) })
        db.addView(Ui.divider(ctx))
        db.addView(settingRow(ctx, "导入数据（覆盖）", "选一个备份 JSON，覆盖当前全部数据") { restore(ctx) })
        db.addView(Ui.divider(ctx))
        db.addView(settingRow(ctx, "清空所有数据", "删除全部题库、作答与错题", danger = true) {
            Ui.confirm(ctx, "清空所有数据", "所有题库、作答记录、错题本都会被删除，且无法恢复。建议先导出备份。", danger = true) {
                Db.tx { d ->
                    for (t in listOf("attempt", "wrong", "session", "question", "qgroup", "book", "category")) {
                        d.delete(t, null, null)
                    }
                }
                Ui.toast(ctx, "已清空")
                nav.switchTab(0)
            }
        })
        body.addView(dataCard)

        body.addView(Ui.sectionHeader(ctx, "关于"))
        val aboutCard = Ui.card(ctx, 14)
        val ab = aboutCard.getChildAt(0) as LinearLayout
        ab.addView(Ui.text(ctx, "QuizHub 刷题", 15f, C.text(ctx), true))
        ab.addView(
            Ui.text(
                ctx,
                "版本 0.2.0 · 完全离线，不联网、无账号、无权限。\n数据保存在本机，卸载应用会一并删除，记得导出备份。",
                12.5f, C.text2(ctx), false, 1.5f
            ).apply { setPadding(0, ctx.dp(8f), 0, 0) }
        )
        body.addView(aboutCard)

        return root
    }

    private fun settingRow(
        ctx: Context,
        title: String,
        value: String,
        danger: Boolean = false,
        onClick: () -> Unit
    ): View {
        val row = Ui.row(ctx)
        row.setPadding(0, ctx.dp(12f), 0, ctx.dp(12f))
        row.addView(
            Ui.text(ctx, title, 14f, if (danger) C.error(ctx) else C.text(ctx)),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(Ui.text(ctx, value, 12.5f, C.text3(ctx)))
        row.addView(Ui.icon(ctx, R.drawable.ic_right, C.text3(ctx), 18))
        row.setOnClickListener { onClick() }
        return row
    }

    private fun numberDialog(
        ctx: Context,
        title: String,
        hint: String,
        current: Int,
        min: Int,
        max: Int,
        onOk: (Int) -> Unit
    ) {
        Ui.input(ctx, title, hint, current.toString()) { text ->
            val v = text.trim().toIntOrNull()
            if (v == null || v < min || v > max) {
                Ui.toast(ctx, "请输入 $min ~ $max 之间的数字")
                return@input
            }
            onOk(v)
        }
    }

    private fun export(ctx: Context) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date())
        nav.host.createDocument("quizhub-backup-$stamp.json") { uri ->
            if (uri == null) return@createDocument
            try {
                val json = Backup.exportJson()
                nav.host.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
                Ui.toast(ctx, "备份已导出")
            } catch (e: Exception) {
                Ui.toast(ctx, "导出失败：${e.message}")
            }
        }
    }

    private fun restore(ctx: Context) {
        nav.host.pickDocument(arrayOf("application/json", "text/plain", "*/*")) { uri ->
            if (uri == null) return@pickDocument
            val text = try {
                nav.host.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            } catch (e: Exception) {
                Ui.toast(ctx, "读取失败：${e.message}")
                return@pickDocument
            }
            Ui.sheetActions(
                ctx, "选择导入方式",
                listOf(
                    "覆盖导入（清空现有数据）" to {
                        Ui.confirm(ctx, "覆盖导入", "当前所有数据会被备份文件覆盖，确定继续？", danger = true) {
                            try {
                                val r = Backup.importJson(text)
                                Ui.toast(ctx, "导入完成：$r")
                                nav.switchTab(0)
                            } catch (e: Exception) {
                                Ui.toast(ctx, "导入失败：${e.message}")
                            }
                        }
                    },
                    "合并导入（保留现有，按题库/题目去重）" to {
                        try {
                            val r = Backup.mergeJson(text)
                            Ui.toast(ctx, "合并完成：$r")
                            nav.switchTab(0)
                        } catch (e: Exception) {
                            Ui.toast(ctx, "合并失败：${e.message}")
                        }
                    }
                )
            )
        }
    }
}
