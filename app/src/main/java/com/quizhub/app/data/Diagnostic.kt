package com.quizhub.app.data

import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 导入诊断报告：把一本题库「导进来之后到底长什么样」完整导出来，供排查/对照。
 *
 * 设计原则：
 * - 自描述：format 字段 + 每个统计项都有中文 hint，谁拿到都能看懂
 * - 可对照：结构与 seed_bank / 题库 JSON 一一对应（book → groups → questions）
 * - 可定位：issues 里带题序、组名、题干前 30 字，能直接回到原书那一页
 */
object Diagnostic {

    const val FORMAT = "quizhub-diagnostic/1"

    fun build(ctx: Context, bookId: Long): String {
        val book = Model.getBook(bookId) ?: return "{}"
        val groups = Model.listGroups(bookId)
        val questions = Model.listQuestionsByBook(bookId)
        val byGroup = questions.groupBy { it.groupId }

        val missingAnswers = questions.count { it.answer < 0 }
        val outOfRange = questions.count { it.answer >= it.options.size }
        val optsLt4 = questions.count { it.options.size < 4 }
        val optsLe2 = questions.count { it.options.size <= 2 }
        val emptyStem = questions.count { it.stem.isBlank() }
        val avgOptions = if (questions.isEmpty()) 0.0 else questions.sumOf { it.options.size }.toDouble() / questions.size
        val dupStems = questions.map { it.stem.trim().take(40) }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().count { it.value > 1 }
        val withImage = questions.count { it.imagePath.isNotBlank() || it.optionImages.isNotEmpty() }
        val withShared = questions.count { it.sharedImages.isNotEmpty() }

        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("generatedAt", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date()))
        root.put("app", JSONObject().apply {
            put("versionName", versionName(ctx))
            put("versionCode", versionCode(ctx))
        })
        root.put("book", JSONObject().apply {
            put("id", book.id)
            put("title", book.title)
            put("groups", groups.size)
            put("questions", questions.size)
            put("kind", book.kind)
        })

        val total = questions.size.coerceAtLeast(1)
        root.put("stats", JSONObject().apply {
            put("answersMissing", missingAnswers)
            put("answersMissingPct", pct(missingAnswers, total))
            put("answerOutOfRange", outOfRange)
            put("optionsLt4", optsLt4)
            put("optionsLt4Pct", pct(optsLt4, total))
            put("optionsLe2", optsLe2)
            put("emptyStem", emptyStem)
            put("avgOptions", String.format(Locale.US, "%.2f", avgOptions))
            put("duplicateStemPrefix", dupStems)
            put("questionsWithImage", withImage)
            put("questionsWithMaterialImage", withShared)
            put("multiChoice", questions.count { it.answer > 3 })
        })

        val groupArr = JSONArray()
        for ((i, g) in groups.withIndex()) {
            val list = byGroup[g.id] ?: emptyList()
            groupArr.put(JSONObject().apply {
                put("index", i + 1)
                put("name", g.name)
                put("questions", list.size)
                put("answersMissing", list.count { it.answer < 0 })
                put("optionsLt4", list.count { it.options.size < 4 })
            })
        }
        root.put("groups", groupArr)

        // 问题清单：只带定位信息，不搬运全文，避免文件过大
        val missing = JSONArray()
        val incomplete = JSONArray()
        var ord = 0
        for (q in questions) {
            ord++
            val groupName = groups.firstOrNull { it.id == q.groupId }?.name ?: ""
            if (q.answer < 0) {
                missing.put(issue(ord, groupName, q, "missing_answer"))
            } else if (q.answer >= q.options.size) {
                missing.put(issue(ord, groupName, q, "answer_out_of_range"))
            }
            if (q.options.size < 4) incomplete.put(issue(ord, groupName, q, "options_incomplete"))
        }
        root.put("issues", JSONObject().apply {
            put("missingAnswer", missing)
            put("optionsIncomplete", incomplete)
        })

        // 体检结论：直接给「能不能用」的判断
        val checks = JSONArray()
        checks.put(check("答案覆盖率", "${pct(total - missingAnswers, total)}%",
            if (missingAnswers == 0) "ok" else if (missingAnswers * 2 > total) "bad" else "warn",
            "答案全的题才能自动判分"))
        checks.put(check("四选项占比", "${pct(total - optsLt4, total)}%",
            if (optsLt4 * 10 <= total) "ok" else if (optsLt4 * 2 <= total) "warn" else "bad",
            "选项不全的题做题时看不出缺什么"))
        checks.put(check("空题干", "$emptyStem 题", if (emptyStem == 0) "ok" else "bad", "空题干多半是切题时错位"))
        checks.put(check("重复题干前缀", "$dupStems 组", if (dupStems <= total / 20) "ok" else "warn", "重复可能是同一段被切了两次"))
        root.put("checks", checks)

        root.put("hints", JSONArray().apply {
            put("answersMissing 高：先看答案页是否被 OCR 认到（可用『补答案 → 从 PDF/图片识别』）")
            put("optionsLt4 高：选项被吞进题干或下一题，属于切题问题，需要看原文")
            put("answerOutOfRange：答案字母超过选项数，通常是选项漏了一行")
            put("issues 里的 ord 是全书题序（1 起），group 是组名，stem 是题干前 30 字")
        })
        return root.toString(2)
    }

    private fun issue(ord: Int, group: String, q: Question, kind: String): JSONObject = JSONObject().apply {
        put("kind", kind)
        put("ord", ord)
        put("group", group)
        put("stem", q.stem.replace("\n", " ").take(30))
        put("options", q.options.size)
        put("answer", q.answer)
        put("hasImage", q.imagePath.isNotBlank() || q.optionImages.isNotEmpty())
    }

    private fun check(name: String, value: String, level: String, hint: String): JSONObject = JSONObject().apply {
        put("name", name)
        put("value", value)
        put("level", level)
        put("hint", hint)
    }

    private fun pct(v: Int, total: Int): Int = if (total <= 0) 0 else Math.round(v * 100f / total)

    private fun versionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    private fun versionCode(ctx: Context): Long = try {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    } catch (e: Exception) {
        0L
    }
}
