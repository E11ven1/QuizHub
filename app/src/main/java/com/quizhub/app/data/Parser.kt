package com.quizhub.app.data

/**
 * 文本 → 结构化题目。纯函数，对齐网页版 app/js/parser.js。
 *
 * 关键点（不要改坏）：
 * - toHalf 只规范数字/字母/括号与全角空格，绝不碰中文标点
 * - 题号识别、选项识别、答案行、解析行都要容错
 * - 无题号时整段视为一道题
 */
object Parser {

    /**
     * 题号头：数字 + 分隔符 + 正文。**不加 `(?!\d)`**——粉笔/华图的 OCR 常把题号紧贴正文年份
     * 写成 `1.2023年…`，加了前瞻会把第 1、2 题整段丢掉。改由 [isQuestionHead] 用「小数点后
     * 紧跟 1~3 位数字」这类特征排除真正的数字行。
     */
    private val Q_HEAD = Regex("""(\d{1,4})\s*([.、．:：,，・·)）])\s*(\S.*)$""")
    private val HEADING = Regex("""^(第[一二三四五六七八九十百\d]+(?:单元|[章部节篇组场]))""")
    private val OPT = Regex("""^([A-Ha-h])\s*[.、．:：)）]\s*""")
    private val ANSWER_LINE_1 = Regex("""^(【?答案】?|正确答案)\s*[:：]?\s*([A-H])\s*[。；]?$""")
    private val ANSWER_LINE_2 = Regex("""^答案\s*([A-H])\s*$""")
    private val ANALYSIS_HEAD = Regex("""^(【?解析】?|答案解析)""")

    data class ParseStats(
        val total: Int,
        val missingAnswer: Int,
        val missingOptions: Int,
        val groups: Int
    )

    data class Result(val groups: List<ParsedGroup>, val stats: ParseStats)

    /** 只归一化数字/字母/括号与全角空格。 */
    fun toHalf(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when {
                ch in '\uFF10'..'\uFF19' -> sb.append(ch - 0xFEE0)
                ch in '\uFF21'..'\uFF3A' -> sb.append(ch - 0xFEE0)
                ch in '\uFF41'..'\uFF5A' -> sb.append(ch - 0xFEE0)
                ch == '\uFF08' -> sb.append('(')
                ch == '\uFF09' -> sb.append(')')
                ch == '\u3000' || ch == '\u00A0' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun normalize(text: String?): String {
        var t = toHalf(text)
            .replace(Regex("""\r\n?"""), "\n")
            .replace(Regex("""[ \t]+\n"""), "\n")
            .replace(Regex("""\n{3,}"""), "\n\n")

        // 标题内联：“…第二组 数量关系…” → 换行
        t = Regex("""[ \t]+(第[一二三四五六七八九十百\d]{1,4}(?:单元|[章部节篇组场]))""")
            .replace(t) { m -> "\n" + m.groupValues[1] }
        // 题号内联：“… 2. 依次填入…” → 换行。
        // 行首只有一小段水印残字（`回微迴 3. 2023年…`）时不拆，交给 questionHead 连前缀一起认。
        t = Regex("""(^|\n)([^\n]{1,80}?)[ \t]+(\d{1,4})[.、．,，・](?!\d)[ \t]*""")
            .replace(t) { m ->
                val lead = m.groupValues[1]
                val before = m.groupValues[2]
                val no = m.groupValues[3]
                if (before.trim().length <= 6) "$lead$before $no. " else "$lead$before\n$no. "
            }
        // 选项内联：“ A. 通过这次…” → 换行
        t = Regex("""[ \t]+([A-H])[.、．][ \t]*""")
            .replace(t) { m -> "\n" + m.groupValues[1] + ". " }
        // 答案内联
        t = Regex("""[ \t]*(【?答案】?|正确答案)[ \t]*[:：][ \t]*([A-H])""")
            .replace(t) { m -> "\n答案：" + m.groupValues[2] }
        // 解析内联
        t = Regex("""[ \t]*(【?解析】?|答案解析)[ \t]*[:：][ \t]*""")
            .replace(t, "\n解析：")
        return t
    }

    private class Block {
        val stem = ArrayList<String>()
        val options = ArrayList<String>()
        var answer = -1
        var analysis = ""
    }

    private class Head(val number: Int, val rest: String)

    /** 并排出现的独立数字（表格行特征），如 `308.32 -8.8 308.32`。 */
    private val SPACED_NUMBER = Regex("""\s-?\d+(?:[.,]\d+)?%?(?=\s|$)""")

    /** 没有分隔符的题号行：OCR 把 `6.` 认成 `6 `，只在题号正好接上序列时才认。 */
    private val BARE_HEAD = Regex("""^(\d{1,3})\s+(\S.*)$""")

    private val CJK = Regex("""[\u4e00-\u9fff]""")

    /**
     * 判断一行是不是「新题的开头」，是则返回题号与去掉题号后的正文。
     *
     * 行首 10 个字符内出现 `数字 + 分隔符 + 正文` 即按新题处理：
     * - 题号前允许水印残字（`回微迴 3.`、`|回3口 6.`）
     * - 分隔符除 `.、．:：` 外还认 OCR 误识的 `,，・·` 与括号
     * - 排除小数（`2.3%`、`57.7 亿美元`）和表格数字行
     * - OCR 吞掉分隔符的 `6 2020年…`，只有在题号正好接上 [expected] 时才认
     */
    private fun questionHead(line: String, expected: Int): Head? {
        val m = Q_HEAD.find(line)
        if (m != null && m.range.first <= 10) {
            // `(1)`、`（2）` 是材料里的条件编号，不是新题
            val at = m.range.first
            val inParen = at > 0 && (line[at - 1] == '(' || line[at - 1] == '（')
            if (!inParen) {
                val head = validate(m.groupValues[1].toIntOrNull(), m.groupValues[3].trim())
                if (head != null) return head
            }
        }
        // 兜底：`6 2020年1月,…`（题号后没有分隔符），要求题号正好是下一题
        val bare = BARE_HEAD.find(line) ?: return null
        val num = bare.groupValues[1].toIntOrNull() ?: return null
        if (num != expected || expected <= 0) return null
        return validate(num, bare.groupValues[2].trim())
    }

    private fun validate(num: Int?, rest: String): Head? {
        if (num == null || num <= 0 || num > 500) return null
        if (rest.length < 5) return null
        if (!CJK.containsMatchIn(rest)) return null
        if (rest[0].isDigit() && rest.takeWhile { it.isDigit() }.length < 4) {
            // `2.3%`、`6,4万家`：分隔符后面只有 1~3 位数字 → 小数/千分位，不是题号
            return null
        }
        // 表格行：正文里并排躺着两个以上独立数字
        if (SPACED_NUMBER.findAll(rest).take(2).count() >= 2) return null
        return Head(num, rest)
    }

    /**
     * 材料标题/表格开头。资料分析题的材料（表格、来源说明）夹在上一题的选项和下一题之间，
     * 不能当选项续行拼进上一题，要挂到下一题的题干前面。
     */
    private val MATERIAL_INDEX = Regex("""^[(（]\s*[一二三四五六七八九十]{1,3}\s*[)）]""")
    private val MATERIAL_SOURCE = Regex("""^[(（]\s*\d{4}\s*[\u4e00-\u9fff]{0,8}[)）]""")
    private val TABLE_CAPTION = Regex("""^(表\s*\d{1,2}\s*[:：\s]|注\s*[:：])""")

    private fun isMaterialStart(line: String): Boolean =
        MATERIAL_INDEX.containsMatchIn(line) ||
            MATERIAL_SOURCE.containsMatchIn(line) ||
            TABLE_CAPTION.containsMatchIn(line)

    /** 内联选项的切分点：字母 + 分隔符，且后面不是数字（避免把 4.5 拆开）。 */
    private val INLINE_OPT = Regex("""(?=[A-Ea-e]\s*[.、．:：)）](?![0-9]))""")

    /** OCR 常把「A.甲B.乙C.丙」粘成一行，这里按选项标记再拆开。 */
    private fun addOptionText(b: Block, content: String) {
        val parts = content.split(INLINE_OPT)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.size > 1) {
            var expected = ('A' + b.options.size)
            for (part in parts) {
                val letter = part.replaceFirst(OPT, "").firstOrNull()
                val isMarker = OPT.containsMatchIn(part) && part[0].uppercaseChar() == expected
                if (isMarker) {
                    b.options.add(part.replaceFirst(OPT, "").trim())
                    expected++
                } else {
                    if (b.options.isNotEmpty()) b.options[b.options.size - 1] += part else b.options.add(part)
                }
            }
        } else {
            b.options.add(content)
        }
    }

    private fun extractBlock(body: String, index: Int, number: Int = 0, material: String = ""): ParsedQuestion {
        val lines = body.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val b = Block()
        var analysisStart = -1
        var sawOptions = false

        for (i in lines.indices) {
            val line = lines[i]
            if (ANALYSIS_HEAD.containsMatchIn(line)) {
                analysisStart = i
                break
            }
            val answer1 = ANSWER_LINE_1.find(line)
            if (answer1 != null) {
                b.answer = answer1.groupValues[2][0] - 'A'
                continue
            }
            val answer2 = ANSWER_LINE_2.find(line)
            if (answer2 != null) {
                b.answer = answer2.groupValues[1][0] - 'A'
                continue
            }
            val opt = OPT.find(line)
            if (!sawOptions && opt != null) {
                sawOptions = true
                addOptionText(b, line.replaceFirst(OPT, "").trim())
                continue
            }
            if (sawOptions) {
                if (opt != null) {
                    addOptionText(b, line.replaceFirst(OPT, "").trim())
                } else if (b.options.isNotEmpty()) {
                    // 行里还粘着选项标记（`…南方c.四川盆地…`）：断开，前半句补上一项，后面各项各自成项
                    val parts = line.split(INLINE_OPT).map { it.trim() }.filter { it.isNotEmpty() }
                    if (parts.size > 1) {
                        b.options[b.options.size - 1] = b.options.last() + parts[0]
                        for (k in 1 until parts.size) addOptionText(b, parts[k].replaceFirst(OPT, "").trim())
                    } else {
                        // 选项换行被截断：拼回最后一个选项
                        b.options[b.options.size - 1] = b.options.last() + line
                    }
                }
                continue
            }
            // 题干里一次性粘了多个选项（`根据上文…A.甲B.乙C.丙D.丁`）：题干与选项拆开
            val inlineCount = INLINE_OPT.findAll(line).count()
            if (inlineCount >= 3) {
                val parts = line.split(INLINE_OPT).map { it.trim() }.filter { it.isNotEmpty() }
                if (parts.size >= 4) {
                    b.stem.add(parts[0])
                    sawOptions = true
                    for (k in 1 until parts.size) addOptionText(b, parts[k].replaceFirst(OPT, "").trim())
                    continue
                }
            }
            b.stem.add(line)
        }

        if (analysisStart in 0 until lines.size) {
            b.analysis = lines.subList(analysisStart, lines.size).joinToString("\n")
                .replaceFirst(Regex("""^(【?解析】?|答案解析)\s*[:：]?\s*"""), "")
                .trim()
        }

        val stemText = b.stem.joinToString("\n").trim()
        val missingAnswer = b.answer < 0
        val missingOptions = b.options.isEmpty()
        val status = if (missingAnswer || b.options.size < 2) {
            Question.STATUS_NEEDS_FIX
        } else {
            Question.STATUS_NORMAL
        }

        return ParsedQuestion(
            stem = stemText.ifEmpty { "第 ${index + 1} 题（题干缺失）" },
            options = b.options.toList(),
            answer = b.answer,
            analysis = b.analysis,
            status = status,
            optionsIncomplete = false,
            number = number,
            material = material
        )
    }

    /** 主入口：纯文本 → 分组题目。 */
    fun parse(text: String?): Result {
        val norm = normalize(text)
        val lines = norm.split("\n")
        val out = ArrayList<MutableList<ParsedQuestion>>()
        val names = ArrayList<String>()
        var currentGroup = "未分组"
        val pending = ArrayList<String>()
        var pendingNo = 0
        /** 上一题题号，用于识别被 OCR 吞掉分隔符的题号行。 */
        var lastNo = 0
        /** 材料（表格/来源说明），挂在下一题题干前，不能当上一题的选项续行。 */
        val preamble = ArrayList<String>()
        /** 当前题挂的材料正文，导入时决定拼进题干还是让材料图替代。 */
        var pendingMaterial = ""
        /** 当前块是否已经出现过选项行：材料里的 `1.…` 条件句不能因此被当成新题。 */
        var pendingHasOptions = false

        fun currentQuestions(): MutableList<ParsedQuestion> {
            if (out.isEmpty() || names.last() != currentGroup) {
                out.add(ArrayList())
                names.add(currentGroup)
            }
            return out.last()
        }

        fun flush() {
            if (pending.isEmpty()) return
            val q = extractBlock(pending.joinToString("\n"), out.sumOf { it.size }, pendingNo, pendingMaterial)
            currentQuestions().add(q)
            pending.clear()
            pendingNo = 0
            pendingMaterial = ""
            pendingHasOptions = false
        }

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) {
                if (pending.isNotEmpty()) pending.add("")
                continue
            }
            val expected = if (lastNo <= 0) 1 else lastNo + 1
            if (isMaterialStart(line)) {
                // 新材料开始：先把上一题收尾，材料正文等下一个题号
                flush()
                preamble.add(line)
                continue
            }
            val head = questionHead(line, expected)
            // 上一题已经解析出选项，就按「新题」处理；还没出选项时，题号必须接得上序列，
            // 否则多半是材料里的 `1.……` 条件句，要留在题干里。
            val startsNew = head != null && (
                pending.isEmpty() ||
                    pendingHasOptions ||
                    head.number == expected
                )
            if (startsNew && head != null) {
                flush()
                pendingNo = head.number
                lastNo = head.number
                if (preamble.isNotEmpty()) {
                    pendingMaterial = preamble.joinToString("\n").trim()
                    preamble.clear()
                }
                pending.add(head.rest)
                continue
            }
            if (HEADING.containsMatchIn(line) && line.length < 30) {
                flush()
                currentGroup = line
                lastNo = 0
                preamble.clear()
                continue
            }
            if (preamble.isNotEmpty()) {
                preamble.add(line)
            } else if (pending.isNotEmpty()) {
                pending.add(line)
                if (!pendingHasOptions && OPT.containsMatchIn(line)) pendingHasOptions = true
            }
        }
        flush()

        if (out.isEmpty() && norm.isNotBlank()) {
            out.add(arrayListOf(extractBlock(norm, 0)))
            names.add("未分组")
        }

        val groups = names.indices.map { ParsedGroup(names[it], out[it]) }
        var total = 0
        var missingAnswer = 0
        var missingOptions = 0
        for (g in groups) {
            total += g.questions.size
            for (q in g.questions) {
                if (q.answer < 0) missingAnswer++
                if (q.options.isEmpty()) missingOptions++
            }
        }
        return Result(groups, ParseStats(total, missingAnswer, missingOptions, groups.size))
    }

    /** 按固定题数重新切组。 */
    fun regroupFixed(groups: List<ParsedGroup>, perGroup: Int): List<ParsedGroup> {
        val n = if (perGroup <= 0) 30 else perGroup
        val buckets = ArrayList<MutableList<ParsedQuestion>>()
        var index = 0
        for (g in groups) {
            for (q in g.questions) {
                val gi = index / n
                if (buckets.size <= gi) buckets.add(ArrayList())
                buckets[gi].add(q)
                index++
            }
        }
        return buckets.mapIndexed { i, list -> ParsedGroup("第 ${i + 1} 组", list) }
    }

    /**
     * 按目录切、再按每组 n 题细分。
     *
     * 目录已经分好章节（场 / 专项）时，用这个把每组拆成「原名·第 N 组」：
     * 资料分析「第一场·第一组」，判断推理「专项刷题一 逻辑判断·第一组」。
     * 已经不超过 n 题的组原样保留，避免出现「第一场·第一组·第一组」。
     */
    fun chunkGroups(groups: List<ParsedGroup>, size: Int): List<ParsedGroup> {
        val n = if (size <= 0) 10 else size
        val out = ArrayList<ParsedGroup>()
        for (g in groups) {
            if (g.questions.size <= n) {
                out.add(g)
                continue
            }
            var from = 0
            var idx = 1
            while (from < g.questions.size) {
                val to = minOf(from + n, g.questions.size)
                out.add(ParsedGroup(g.name + "·第" + chineseNum(idx) + "组", g.questions.subList(from, to)))
                from = to
                idx++
            }
        }
        return out
    }

    private fun chineseNum(n: Int): String {
        val d = "零一二三四五六七八九"
        return when {
            n <= 0 -> n.toString()
            n < 10 -> d[n].toString()
            n < 20 -> "十" + if (n == 10) "" else d[n % 10].toString()
            else -> d[n / 10].toString() + "十" + if (n % 10 == 0) "" else d[n % 10].toString()
        }
    }
}
