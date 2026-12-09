package com.quizhub.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 题库文件（JSON）解析与生成。
 *
 * 支持的输入形态：
 * 1. { title, sourcePages, groups: [{ name, questions: [...] }] }   ← 成品题库
 * 2. { title, questions: [...] }                                   ← 单组题库
 * 3. [ {...}, {...} ]                                              ← 裸题目数组
 */
object BankJson {

    fun parse(text: String): ParsedBook {
        val trimmed = text.trim().removePrefix("\uFEFF")
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            val questions = ArrayList<ParsedQuestion>()
            for (i in 0 until arr.length()) questions.add(parseQuestion(arr.getJSONObject(i)))
            return ParsedBook(title = "导入题库", groups = listOf(ParsedGroup("未分组", questions)))
        }

        val root = JSONObject(trimmed)
        val title = root.optString("title").ifBlank { "导入题库" }
        val pages = root.optInt("sourcePages", 0)

        if (root.has("groups")) {
            val groupsArr = root.getJSONArray("groups")
            val groups = ArrayList<ParsedGroup>()
            for (i in 0 until groupsArr.length()) {
                val g = groupsArr.getJSONObject(i)
                val name = g.optString("name").ifBlank { "第 ${i + 1} 组" }
                val qs = g.optJSONArray("questions") ?: JSONArray()
                val list = ArrayList<ParsedQuestion>()
                for (j in 0 until qs.length()) list.add(parseQuestion(qs.getJSONObject(j)))
                groups.add(ParsedGroup(name, list))
            }
            return ParsedBook(title, pages, groups)
        }

        val qs = root.optJSONArray("questions") ?: JSONArray()
        val list = ArrayList<ParsedQuestion>()
        for (j in 0 until qs.length()) list.add(parseQuestion(qs.getJSONObject(j)))
        return ParsedBook(title, pages, listOf(ParsedGroup("未分组", list)))
    }

    private fun parseQuestion(o: JSONObject): ParsedQuestion {
        val options = ArrayList<String>()
        val arr = o.optJSONArray("options")
        if (arr != null) {
            for (i in 0 until arr.length()) options.add(arr.optString(i, ""))
        }
        var answer = o.optInt("answer", -1)
        if (answer < 0) {
            // 兼容只给字母的题库
            val letter = o.optString("answerLetter", "").trim()
            if (letter.isNotEmpty() && letter[0] in 'A'..'H') answer = letter[0] - 'A'
        }
        val status = o.optString("status").ifBlank {
            if (options.size >= 2 && answer >= 0) Question.STATUS_NORMAL else Question.STATUS_NEEDS_FIX
        }
        val optImgs = ArrayList<String>()
        o.optJSONArray("optionImages")?.let { a ->
            for (i in 0 until a.length()) optImgs.add(a.optString(i, ""))
        }
        return ParsedQuestion(
            stem = o.optString("stem").trim(),
            options = options,
            answer = answer,
            analysis = o.optString("analysis", ""),
            status = status,
            optionsIncomplete = o.optBoolean("optionsIncomplete", false),
            imagePath = o.optString("imagePath").ifBlank {
                // 兼容材料图字段
                o.optString("sharedImagePath")
            },
            optionImages = optImgs,
            material = o.optString("material")
        )
    }

    /** 生成与成品题库相同的结构（用于备份/分享）。 */
    fun build(book: Book, groups: List<Pair<Group, List<Question>>>): JSONObject {
        val root = JSONObject()
        root.put("title", book.title)
        root.put("sourcePages", book.sourcePages)
        val groupsArr = JSONArray()
        for ((group, questions) in groups) {
            val g = JSONObject()
            g.put("name", group.name)
            val arr = JSONArray()
            for (q in questions) {
                val o = JSONObject()
                o.put("stem", q.stem)
                o.put("options", JSONArray(q.options))
                o.put("answer", q.answer)
                o.put("answerLetter", Rules.letter(q.answer))
                o.put("analysis", q.analysis)
                if (q.material.isNotBlank()) o.put("material", q.material)
                o.put("status", q.status)
                o.put("optionsIncomplete", q.optionsIncomplete)
                // 本地图片内联进 JSON，导出的文件换设备也能看图
                val img = com.quizhub.app.ui.Images.toDataUri(q.imagePath)
                if (img != null) o.put("imagePath", img)
                val optImgs = JSONArray()
                var hasOptImg = false
                for (p in q.optionImages) {
                    val d = com.quizhub.app.ui.Images.toDataUri(p)
                    optImgs.put(d ?: "")
                    if (d != null) hasOptImg = true
                }
                if (hasOptImg) o.put("optionImages", optImgs)
                arr.put(o)
            }
            g.put("questions", arr)
            groupsArr.put(g)
        }
        root.put("groups", groupsArr)
        return root
    }
}
