package com.quizhub.app.data

import java.io.File

/**
 * 电脑端：把 `ocr-pages.ps1` 生成的分页文本，用**和 App 完全同一套解析器**转成题库 JSON。
 *
 * 用法：java -jar quizhub-booktool.jar <ocr_pages.txt> <out.json> [书名]
 *
 * 输出格式与内置 seed_bank.json 一致，App 里「题库 → ＋ → 题库文件」可直接导入。
 */
fun main(args: Array<String>) {
    if (args.size < 2) {
        println("用法: java -jar quizhub-booktool.jar <ocr_pages.txt> <out.json> [书名]")
        return
    }
    val dumpFile = File(args[0])
    if (!dumpFile.exists()) {
        println("找不到输入文件: ${dumpFile.absolutePath}")
        return
    }
    val outFile = File(args[1])
    val defaultTitle = dumpFile.nameWithoutExtension.removeSuffix("_ocr")

    val pages = dumpFile.readText()
        .removePrefix("\uFEFF")
        .split("===PAGE===")
        .map { it.trim() }
        .toMutableList()
    while (pages.isNotEmpty() && pages.first().isBlank()) pages.removeAt(0)
    while (pages.isNotEmpty() && pages.last().isBlank()) pages.removeAt(pages.size - 1)
    if (pages.isEmpty()) {
        println("分页文本是空的: ${dumpFile.absolutePath}")
        return
    }

    val title = if (args.size > 2 && args[2].isNotBlank()) args[2] else defaultTitle
    val result = PdfBook.build(pages, emptyList(), padOptions = true)
    val groups = result.book.groups

    val total = groups.sumOf { it.questions.size }
    val answered = groups.sumOf { g -> g.questions.count { it.answer >= 0 } }
    val fix = groups.sumOf { g -> g.questions.count { it.status != Question.STATUS_NORMAL } }

    // 答案对齐自检：答案表字母数应等于题目数，少一个就会让后面的答案整体错位
    val clean = pages.map { TextCleaner.clean(it) }
    val answerStart = PdfBook.findAnswerStart(clean)
    val letters = PdfBook.detectAnswerSections(clean, answerStart).sumOf { it.second.size }

    val sb = StringBuilder()
    sb.append("{\n")
    sb.append("  \"title\": ").append(json(title)).append(",\n")
    sb.append("  \"sourcePages\": ").append(pages.size).append(",\n")
    sb.append("  \"groups\": [\n")
    groups.forEachIndexed { gi, g ->
        sb.append("    {\n")
        sb.append("      \"name\": ").append(json(g.name)).append(",\n")
        sb.append("      \"questions\": [\n")
        g.questions.forEachIndexed { qi, q ->
            sb.append("        {\n")
            sb.append("          \"stem\": ").append(json(q.stem)).append(",\n")
            sb.append("          \"options\": [")
            q.options.forEachIndexed { oi, opt ->
                if (oi > 0) sb.append(", ")
                sb.append(json(opt))
            }
            sb.append("],\n")
            sb.append("          \"answer\": ").append(q.answer).append(",\n")
            sb.append("          \"answerLetter\": ").append(json(if (q.answer in 0..25) ('A' + q.answer).toString() else "")).append(",\n")
            sb.append("          \"analysis\": ").append(json(q.analysis)).append(",\n")
            sb.append("          \"status\": ").append(json(q.status)).append(",\n")
            sb.append("          \"optionsIncomplete\": ").append(q.optionsIncomplete).append('\n')
            sb.append("        }").append(if (qi == g.questions.size - 1) "\n" else ",\n")
        }
        sb.append("      ]\n")
        sb.append("    }").append(if (gi == groups.size - 1) "\n" else ",\n")
    }
    sb.append("  ]\n")
    sb.append("}\n")

    outFile.writeText(sb.toString())
    println("页数: ${pages.size}  分组: ${groups.size}  题目: $total  有答案: $answered  待修正: $fix")
    println("答案表字母: $letters")
    if (letters != total) {
        println("!! 题量（$total）和答案表字母（$letters）对不上：")
        println("   多半是 OCR 漏认了题号，导致答案从漏掉那题开始整体错位。")
        println("   建议：换 -Scale 2400/2600 重跑；或导入后先抽 5 题核对答案。")
    }
    val odd = groups.filter { it.questions.size != 10 }
    if (odd.isNotEmpty() && groups.size >= 5) {
        println("!! 题数不是 10 的组：" + odd.take(5).joinToString("，") { "${it.name}=${it.questions.size}" })
    }
    println("已写入: ${outFile.absolutePath}")
}

/** 最小 JSON 字符串转义。 */
private fun json(s: String): String {
    val sb = StringBuilder(s.length + 2)
    sb.append('"')
    for (c in s) {
        when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c < ' ') sb.append("\\u").append(String.format("%04x", c.code)) else sb.append(c)
        }
    }
    sb.append('"')
    return sb.toString()
}
