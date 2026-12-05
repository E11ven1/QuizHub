package com.quizhub.app.data

import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File

/**
 * 整本 PDF → 题库。
 *
 * 分组优先级：
 * 1. 章节标题（第X部分 / 专项刷题N / 黑白块 / 思维导图…）→ 一级·二级 命名
 * 2. PDF 书签（outline）
 * 3. 题号重新从 1 开始 → 自动切下一组
 *
 * 答案：
 * - 有「专项/章节」标题的答案表 → 按章节标题与题目组一一对应回填
 * - 否则按题号映射 / 全局顺序兜底
 */
object PdfBook {

    data class Result(
        val book: ParsedBook,
        val usedOutline: Boolean,
        val answerTableFound: Boolean,
        val answersApplied: Int,
        val missingAnswers: Int
    )

    data class Section(val level: Int, val title: String, val startPage: Int)

    private val L1 = Regex("""^第[一二三四五六七八九十百\d]+部[分都]""")
    // 专项标题的 OCR 坑：`专項刷題二`（繁体）、`专项刷题逻辑判断`（编号丢了）、`专项刷题 定义判斯`（编号+错字）
    private val L2 = Regex(
        """^(专[项項]刷[题題]\s*[一二三四五六七八九十百\d]*\s*.*|黑白块专[项項].*|高频模型.*|3\+3.*思维导图.*""" +
            """|[“"「]?黑白块[”"」]?\s*思维导图.*|刘义恒图推.*|.*思维导图.*串讲.*)$"""
    )
    private val KEY = Regex("""专[项項]刷[题題]\s*[一二三四五六七八九十百\d]+""")

    fun parse(file: File): Result {
        PDDocument.load(file).use { doc ->
            if (doc.numberOfPages <= 0) throw PdfText.NoTextLayerException(0)
            val pages = PdfText.pageTexts(doc)
            val outline = PdfText.outlineOf(doc)
            return build(pages, outline)
        }
    }

    fun build(
        pages: List<String>,
        outline: List<OutlineEntry>,
        padOptions: Boolean = false
    ): Result {
        val clean = pages.map { TextCleaner.clean(it) }
        val answerStart = findAnswerStart(clean)

        val tocEnd = tocEndPage(clean, answerStart)
        // 1) PDF 书签最准（电脑端内置题库就是按它分的：场 → 组）
        var groups = groupsFromOutline(clean, outline, answerStart)
        val usedOutline = groups.size >= 2
        var usedSections = false
        // 2) 没有书签才看正文里的章节标题（第X部分 / 专项刷题N）
        if (!usedOutline) {
            val sections = detectSections(clean, tocEnd, answerStart)
            groups = if (sections.size >= 2) groupsFromSections(clean, sections, answerStart) else emptyList()
            usedSections = groups.isNotEmpty()
            if (!usedSections) groups = fallbackGroups(clean, answerStart)
        }
        if (groups.isEmpty()) throw IllegalStateException("没有从 PDF 里切出题目")
        // 自动编号的「第 N 组」用页面页眉里的场次名替换（资料分析高分训练第一场…）
        groups = nameGroupsFromPages(groups, pages, tocEnd)
        // 有些书只切出两三个巨大的组（标题被误认/漏认）：组内题号反复从 1 重启，
        // 就按题号重启点再拆一次，避免「一个组 100 多题」。
        groups = splitOversizedGroups(groups)
        // 页眉没认到场次的（整本就剩「未分组·N」），用目录名按顺序兜底命名
        groups = nameGroupsFromToc(groups, parseTocTitles(pages, tocEnd))

        // 只有「真的有答案区」才回填：书里出现过「答案」字样，或答案区位于全书后 40%。
        // 否则解析正文里零散的 A/B/C/D 会被误当答案，宁可留空让用户补。
        val hasAnswerAnchor = pages.any { it.contains("答案") }
        val answerBlockAtTail = answerStart < clean.size && answerStart >= (clean.size * 0.6).toInt()
        // 还要看答案是否「成表」：带题号区间的答案能覆盖一半以上题目才算数，
        // 否则正文里零散的字母会被当成答案（讲义类书籍最容易中招）。
        val probe = if (hasAnswerAnchor || answerBlockAtTail) detectAnswerSections(clean, answerStart) else emptyList()
        val totalQuestions = groups.sumOf { g -> g.questions.size }
        val lettersSeen = probe.sumOf { it.second.size }
        val numbered = if (hasAnswerAnchor || answerBlockAtTail) extractAnswers(clean, answerStart) else emptyMap()
        val structured = lettersSeen >= (totalQuestions * 0.9).toInt() ||
            numbered.size >= (totalQuestions * 0.5).toInt()
        val trustedAnswer = hasAnswerAnchor || structured
        val answerSections = if (trustedAnswer) probe else emptyList()
        val filled = if (answerSections.isEmpty()) groups else fillAnswers(groups, answerSections, clean, answerStart)
        val applied = filled.sumOf { g -> g.questions.count { it.answer >= 0 && it.answer < it.options.size } }
        val missing = filled.sumOf { g -> g.questions.count { it.answer < 0 } }

        val normalized = if (!padOptions) filled else filled.map { g ->
            g.copy(questions = g.questions.map { q ->
                if (q.options.size >= 2) q
                else {
                    val placeholders = listOf("A", "B", "C", "D")
                    q.copy(
                        options = placeholders,
                        status = if (q.answer in placeholders.indices) Question.STATUS_NORMAL
                        else Question.STATUS_NEEDS_FIX,
                        optionsIncomplete = true
                    )
                }
            })
        }

        val statusFixed = normalized.map { g ->
            g.copy(questions = g.questions.map { q ->
                var opts = q.options
                var incomplete = q.optionsIncomplete
                // 答案下标超过选项数（OCR 只认出 A/B）→ 补占位选项
                if (q.answer in 0..7 && q.answer >= opts.size) {
                    opts = (0..q.answer).map { ('A' + it).toString() }
                    incomplete = true
                }
                if (opts.size >= 2 && q.answer in opts.indices) {
                    q.copy(options = opts, optionsIncomplete = incomplete, status = Question.STATUS_NORMAL)
                } else {
                    q.copy(options = opts, optionsIncomplete = incomplete, status = Question.STATUS_NEEDS_FIX)
                }
            })
        }

        return Result(
            book = ParsedBook("PDF 题库", pages.size, statusFixed),
            usedOutline = usedOutline,
            answerTableFound = answerSections.isNotEmpty(),
            answersApplied = applied,
            missingAnswers = missing
        )
    }

    // ---------------- 章节 ----------------

    private val OUTLINE_LEVEL1 = Regex("""第[一二三四五六七八九十百\d]{1,3}(场|部分|单元|篇|章|讲)""")
    private val OUTLINE_LEVEL2 = Regex("""第[一二三四五六七八九十百\d]{1,3}组""")

    /**
     * 按 PDF 书签分组：书签是作者自己排的目录，比 OCR 猜标题准得多。
     *
     * 一层是场次（`中心理解高分训练第一场`），二层是组（`第一组`），
     * 组名拼成 `场·组`，跟电脑端内置题库一致。每个书签的正文范围到下一个书签为止。
     */
    private fun groupsFromOutline(
        pages: List<String>,
        outline: List<OutlineEntry>,
        answerStart: Int
    ): List<ParsedGroup> {
        if (outline.size < 2) return emptyList()
        val limit = minOf(answerStart, pages.size)
        val entries = outline
            .filter { it.pageIndex in 0 until limit && it.title.isNotBlank() }
            .sortedBy { it.pageIndex }
        if (entries.size < 2) return emptyList()

        val out = ArrayList<ParsedGroup>()
        var parent = ""
        val seen = HashSet<String>()
        for ((i, e) in entries.withIndex()) {
            val title = e.title.trim().replace(Regex("""\s+"""), " ")
            val isGroup = OUTLINE_LEVEL2.containsMatchIn(title) && !OUTLINE_LEVEL1.containsMatchIn(title)
            if (!isGroup) parent = title
            val from = e.pageIndex
            val to = minOf(entries.getOrNull(i + 1)?.pageIndex ?: limit, limit)
            if (to <= from) continue
            val text = pages.subList(from, to).joinToString("\n")
            val questions = Parser.parse(text).groups.flatMap { it.questions }.filter { q ->
                // 书签页范围偶尔重叠，同一道题只留一次
                seen.add(q.stem.take(24).replace(Regex("""\s"""), "") + "#" + q.number)
            }
            if (questions.isEmpty()) continue
            val name = if (isGroup && parent.isNotBlank()) "$parent·$title" else title
            out.add(ParsedGroup(name, questions))
        }
        return out
    }

    private fun shorten(line: String): String =
        line.replace(Regex("""[.·…]{2,}.*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(40)

    private fun isSectionHeading(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty() || t.length > 40) return false
        if (t.contains("。") || t.contains("，")) return false

        return L1.containsMatchIn(t) || L2.matches(t)
    }

    /** 目录页范围（含「目录」的那页 + 后续 2 页），这些页面不参与章节检测。 */
    fun tocEndPage(pages: List<String>, limit: Int): Int {
        val end = minOf(limit, pages.size, 24)
        var start = -1
        for (i in 0 until end) {
            val head = pages[i].take(400)
            if (head.contains("目录") || head.contains("目 录")) {
                start = i
                break
            }
        }
        if (start < 0) return 0
        var last = start
        for (i in start until minOf(start + 4, end)) {
            val lines = pages[i].split("\n")
            val numbered = lines.count { Regex("""\d{2,3}\s*$""").containsMatchIn(it.trim()) }
            if (i == start || numbered >= 3) last = i
        }
        return last + 1
    }

    fun detectSections(pages: List<String>, from: Int, to: Int): List<Section> {
        val out = ArrayList<Section>()
        for (i in from until minOf(to, pages.size)) {
            // 章节标题都在页首：一页里最多认两个（「第一部分」和紧跟的「专项刷题一」会挤在同一页）
            var scanned = 0
            var found = 0
            for (line in pages[i].split("\n")) {
                val t = line.trim()
                if (t.isEmpty()) continue
                scanned++
                if (isSectionHeading(t)) {
                    val level = if (L1.containsMatchIn(t)) 1 else 2
                    out.add(Section(level, shorten(t), i))
                    found++
                }
                if (scanned >= 4 || found >= 2) break
            }
        }
        return out.distinctBy { it.title to it.startPage }
    }

    private fun groupsFromSections(
        pages: List<String>,
        sections: List<Section>,
        answerStart: Int
    ): List<ParsedGroup> {
        val out = ArrayList<ParsedGroup>()
        var currentL1 = ""
        var specialNo = 0
        for ((idx, sec) in sections.withIndex()) {
            if (sec.level == 1) currentL1 = sec.title
            // 「思维导图串讲」是讲义页，没有题目，跳过
            if (sec.title.contains("串讲")) continue
            val end = sections.getOrNull(idx + 1)?.startPage ?: answerStart
            if (end <= sec.startPage) continue
            val text = pages.subList(sec.startPage, minOf(end, answerStart)).joinToString("\n")
            val parsed = Parser.parse(text)
            val questions = parsed.groups.flatMap { it.questions }
            if (questions.isEmpty()) continue
            val isSpecial = SPECIAL_HEAD.containsMatchIn(sec.title)
            if (isSpecial) specialNo++
            val secTitle = if (isSpecial) numberSpecial(tidyTitle(sec.title), specialNo) else tidyTitle(sec.title)
            val shortL1 = tidyTitle(L1.find(currentL1)?.value ?: currentL1)
            val name = when {
                sec.level == 1 -> tidyTitle(L1.find(sec.title)?.value ?: sec.title)
                shortL1.isNotBlank() -> "$shortL1 · $secTitle"
                else -> secTitle
            }
            out.add(ParsedGroup(name, questions))
        }
        return out
    }

    /** 「专项刷题N」这类标题：OCR 常把编号认丢，按出现顺序补上。 */
    private val SPECIAL_HEAD = Regex("""^专[项項]刷[题題]""")
    private val SPECIAL_NUM = Regex("""^专[项項]刷[题題]\s*([一二三四五六七八九十百\d]+)?""")

    private fun numberSpecial(title: String, n: Int): String {
        val m = SPECIAL_NUM.find(title) ?: return title
        if (!m.groupValues[1].isNullOrEmpty()) return title
        val head = "专项刷题"
        val rest = title.substring(m.range.last + 1).trim()
        return if (rest.isEmpty()) head + chineseNum(n) else head + chineseNum(n) + " " + rest
    }

    /** 章节名清洗：繁体「項/題」拉回简体。 */
    private fun tidyTitle(title: String): String =
        title.replace('項', '项').replace('題', '题')
            .replace(Regex("""\s{2,}"""), " ")
            .trim()

    /** 没有章节标题：优先用 Parser 自带的分组；只有一个组时按题号重置再切。 */
    /**
     * 从目录页抽取章节名（通用）：目录里带「第X场 / 第X部分 / 第X章 / 第X单元 / 专项刷题N」的行。
     * 页眉识别失败时用它按顺序给组命名，避免整本书都叫「未分组·N」。
     */
    private fun parseTocTitles(pages: List<String>, tocEnd: Int): List<String> {
        if (tocEnd <= 0) return emptyList()
        val title = Regex("""^.{0,16}第[一二三四五六七八九十百\d]{1,3}(场|部分|章|单元|节|篇)|^.{0,16}专[项項]刷[题題]""")
        val out = ArrayList<String>()
        for (i in 0 until minOf(tocEnd, pages.size)) {
            for (raw in pages[i].split("\n")) {
                val line = TextCleaner.stripLeadingJunk(raw).trim()
                if (line.length !in 3..30) continue
                if (!title.containsMatchIn(line)) continue
                // 去掉行尾的点线与页码
                val name = line.replace(Regex("""[.．·…\s]+\d{1,3}\s*$"""), "")
                    .replace(Regex("""^[^\u4e00-\u9fffA-Za-z0-9]+"""), "")
                    .trim()
                if (name.length !in 3..18) continue
                if (name.contains(Regex("""[，。；：、,;:！？]"""))) continue
                out.add(name)
            }
        }
        // 去重保序
        val seen = HashSet<String>()
        return out.filter { seen.add(TextCleaner.normalizeTitle(it)) }
    }

    /**
     * 通用兜底：还没有名字的组（未分组·N / 第 N 组），按目录顺序命名。
     * - 目录条目数 == 组数：一对一
     * - 组数是目录条目的整数倍：每段轮流用「目录名·第K组」
     * - 其它情况：按比例分配
     */
    private fun nameGroupsFromToc(groups: List<ParsedGroup>, tocTitles: List<String>): List<ParsedGroup> {
        if (tocTitles.isEmpty() || groups.size < 2) return groups
        val auto = Regex("""^(未分组|第 \d+ 组)(·\d+)?$""")
        val need = groups.count { auto.matches(it.name) }
        if (need == 0) return groups

        val perSection = if (groups.size % tocTitles.size == 0) groups.size / tocTitles.size else 0
        val counters = HashMap<String, Int>()
        return groups.mapIndexed { gi, g ->
            if (!auto.matches(g.name)) return@mapIndexed g
            val title = when {
                perSection > 0 -> tocTitles[gi / perSection]
                else -> tocTitles[(gi.toLong() * tocTitles.size / groups.size).toInt().coerceIn(0, tocTitles.size - 1)]
            }
            val n = counters.merge(title, 1, Int::plus) ?: 1
            val tooMany = perSection > 6 || (perSection == 0 && groups.size / tocTitles.size > 6)
            if (tooMany) return@mapIndexed g.copy(name = "第 " + gi + " 组")
            val suffix = if (perSection > 1 || groups.size != tocTitles.size) "·第" + chineseNum(n) + "组" else ""
            val clean = title.trimEnd('·', ' ', ',', '，', '、', ';', '；')
            g.copy(name = clean + suffix)
        }
    }

    /** 组内题号反复从 1 重启时，按重启点把大组拆开。 */
    private fun splitOversizedGroups(groups: List<ParsedGroup>): List<ParsedGroup> {
        val out = ArrayList<ParsedGroup>()
        for (g in groups) {
            if (g.questions.size <= 30) {
                out.add(g)
                continue
            }
            val parts = ArrayList<MutableList<ParsedQuestion>>()
            var cur = ArrayList<ParsedQuestion>()
            var prev = Int.MAX_VALUE
            var restarts = 0
            for (q in g.questions) {
                val restart = q.number == 1 && prev >= 2
                if (restart) restarts++
                if (restart && cur.isNotEmpty()) {
                    parts.add(cur)
                    cur = ArrayList()
                }
                cur.add(q)
                if (q.number > 0) prev = q.number
            }
            if (cur.isNotEmpty()) parts.add(cur)
            val avg = if (parts.isEmpty()) 0 else g.questions.size / parts.size
            if (restarts < 2 || parts.size < 2 || avg < 5) {
                // 组内没有题号重启，但题目太多（一章塞了 100+ 题）：按每 20 题切一块，便于练习
                if (g.questions.size > 40) {
                    var from = 0
                    var k = 1
                    while (from < g.questions.size) {
                        val to = minOf(from + 20, g.questions.size)
                        out.add(ParsedGroup(g.name.trimEnd('·', ' ') + "·" + k, g.questions.subList(from, to)))
                        from = to
                        k++
                    }
                } else {
                    out.add(g)
                }
            } else {
                parts.forEachIndexed { i, list ->
                    out.add(ParsedGroup(g.name.trimEnd('·', ' ') + "·" + (i + 1), list))
                }
            }
        }
        return out
    }

    private fun fallbackGroups(pages: List<String>, answerStart: Int): List<ParsedGroup> {
        val text = pages.subList(0, minOf(answerStart, pages.size)).joinToString("\n")
        val parsed = Parser.parse(text)
        if (parsed.groups.size > 1) return parsed.groups

        val flat = parsed.groups.flatMap { it.questions }
        if (flat.isEmpty()) return emptyList()
        val out = ArrayList<ParsedGroup>()
        var current = ArrayList<ParsedQuestion>()
        var prev = Int.MAX_VALUE
        for (q in flat) {
            // 规则：题号从 1 开始算一组；再遇到 1（或题号变小）就是下一组。
            // 两道题号之间的内容都算前一道题（页眉页脚已在 TextCleaner 里去掉）。
            val restart = q.number == 1 && prev >= 2
            if (restart && current.isNotEmpty()) {
                out.add(ParsedGroup("第 ${out.size + 1} 组", current))
                current = ArrayList()
            }
            current.add(q)
            if (q.number > 0) prev = q.number
        }
        if (current.isNotEmpty()) out.add(ParsedGroup("第 ${out.size + 1} 组", current))
        return out
    }

    /**
     * 自动编号的「第 N 组」不好认，用人眼能认的场次名替换：
     * 取该组第一题所在页的页眉（`资料分析高分训练第一场` 这类），同一场次下有多组时补「· 一 / · 二」。
     */
    private fun nameGroupsFromPages(
        groups: List<ParsedGroup>,
        pages: List<String>,
        tocEnd: Int = 0
    ): List<ParsedGroup> {
        val autoName = Regex("""^第 \d+ 组$""")
        // splitOversizedGroups 拆出来的组名（未分组·3 / 第 2 组·3）也要按页眉重新命名
        val autoSplit = Regex("""^(未分组|第 \d+ 组)·\d+$""")
        // 书里真的印了「第一组 / 第二组」小标题时，组名直接用它，前面补场次
        val realGroup = Regex("""^第[一二三四五六七八九十百\d]{1,3}组$""")
        val runHead = Regex("""第([一二三四五六七八九十百\d]{1,3})([场组])""")
        // 每页的页眉候选（去掉行首 `|`、`L` 这类 OCR 噪点）。
        // 优先认「第X场」，否则「第一组」这种组标题会被当成页眉，场次名就丢了。
        val fieldHead = Regex("""第[一二三四五六七八九十百\d]{1,3}场""")
        val pageHead = pages.map { p ->
            val lines = p.split("\n").map { TextCleaner.stripLeadingJunk(it) }
                .filter { it.length in 4..26 }
            lines.firstOrNull { fieldHead.containsMatchIn(it) }
                ?: lines.firstOrNull { runHead.containsMatchIn(it) }
        }
        // 每个场次用正文页眉投票选出最干净的写法（TOC 页不参与投票，免得把「…， 17」算进去）。
        // 注意：不同系列会共用同一个编号（`中心理解第二场` / `逻辑填空第二场`），
        // 所以 key 用「场次编号 + 前缀前两个字」。
        fun sectionKey(header: String): String? {
            val m = runHead.find(header) ?: return null
            val prefix = header.substring(0, m.range.first).replace(Regex("""[\s|｜]"""), "")
            return prefix.take(2) + "#" + m.groupValues[1]
        }
        // 目录页里的场次名（排版最大、识别最准）
        val tocName = HashMap<String, String>()
        for (i in 0 until minOf(tocEnd, pages.size)) {
            for (raw in pages[i].split("\n")) {
                val line = TextCleaner.stripLeadingJunk(raw)
                val m = runHead.find(line) ?: continue
                val name = line.substring(0, m.range.last + 1)
                    .replace(Regex("""^[^\u4e00-\u9fffA-Za-z0-9]+"""), "")
                    .trim()
                if (name.length in 4..30) tocName.putIfAbsent(sectionKey(name) ?: continue, name)
            }
        }
        val bestName = HashMap<String, String>()
        run {
            val votes = HashMap<String, HashMap<String, Int>>()
            for (i in pageHead.indices) {
                if (i < tocEnd) continue
                val h = pageHead[i] ?: continue
                val key = sectionKey(h) ?: continue
                votes.getOrPut(key) { HashMap() }.merge(h, 1, Int::plus)
            }
            // 目录名也算一票，避免正文页眉全是错字时没有干净写法可选
            for ((key, name) in tocName) {
                votes.getOrPut(key) { HashMap() }.merge(name, 1, Int::plus)
            }
            // 全书字符频率：OCR 错字（觸/慎）在整本书里都很少见，用它把近似写法里的错字挑出来
            val freq = HashMap<Char, Int>()
            for (p in pages) for (c in p) if (c.isLetterOrDigit()) freq[c] = (freq[c] ?: 0) + 1
            val lenVotes = HashMap<Int, Int>()
            votes.values.forEach { m -> m.forEach { (h, c) -> lenVotes[h.length] = (lenVotes[h.length] ?: 0) + c } }
            val bookLen = lenVotes.maxByOrNull { it.value }?.key ?: 0
            for ((key, map) in votes) {
                bestName[key] = mergeVariants(map, freq, bookLen)
            }
        }
        // 统一全角/半角再比对：题干里的「（2026国考）」归一成 "(2026国考)"，才能在原页文本里找到
        val plain = pages.map { Parser.toHalf(it).replace(Regex("""\s"""), "") }
        val headers = arrayOfNulls<String>(groups.size)
        val explicit = BooleanArray(groups.size)
        // 题目按顺序排，页码只会往后走：从上一组的页码开始找，避免同文不同页时匹配错
        var cursor = 0
        for ((gi, g) in groups.withIndex()) {
            val isRealGroup = realGroup.matches(g.name) && !autoSplit.matches(g.name)
            if (!autoName.matches(g.name) && !isRealGroup && !autoSplit.matches(g.name)) continue
            val first = g.questions.firstOrNull() ?: continue
            val probe = Parser.toHalf(first.stem).replace(Regex("""\s"""), "").take(10)
            if (probe.length < 6) continue
            val from = cursor
            val startPage = (from until pages.size).firstOrNull { plain[it].contains(probe) }
                ?: (0 until from).firstOrNull { plain[it].contains(probe) }
                ?: continue
            cursor = startPage
            // 这一组跨的几页都看一眼页眉，取出现最多的那个（单页 OCR 偶尔会把「分析」认错）
            val lastQ = Parser.toHalf(g.questions.last().stem).replace(Regex("""\s"""), "").take(10)
            val endPage = if (lastQ.length >= 6) {
                (startPage until pages.size).firstOrNull { plain[it].contains(lastQ) } ?: startPage
            } else startPage
            val heads = (startPage..endPage).mapNotNull { pageHead[it] }
            val head = pageHead[startPage]
                ?: heads.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
                ?: (startPage..minOf(pages.size - 1, endPage + 3)).mapNotNull { pageHead[it] }.firstOrNull()
                ?: (maxOf(0, startPage - 3) until startPage).mapNotNull { pageHead[it] }.lastOrNull()
                ?: continue
            val m = runHead.find(head) ?: continue
            val num = m.groupValues[1]
            val key = sectionKey(head)
            headers[gi] = (key?.let { bestName[it] ?: tocName[it] })
                ?: ("第" + num + m.groupValues[2])
            explicit[gi] = isRealGroup
        }
        // 场次必须单调递增；边界页的页眉容易被上一场/下一场带偏，多出来的那组还给前一场
        val order = headers.filterNotNull().distinct()
        if (order.size >= 2) {
            val idxOf = order.withIndex().associate { it.value to it.index }
            val counts = IntArray(order.size)
            headers.forEach { h -> if (h != null) counts[idxOf.getValue(h)]++ }
            val expected = (headers.size + order.size - 1) / order.size
            for (i in 0 until order.size - 1) {
                if (counts[i] < expected && counts[i + 1] > expected) {
                    val gi = headers.indexOfFirst { it == order[i + 1] }
                    if (gi >= 0) {
                        headers[gi] = order[i]
                        counts[i]++
                        counts[i + 1]--
                    }
                }
            }
        }
        // 同一场次下有多组时补 一 / 二；书里本来就印了「第X组」的，直接用「场·组」
        val seen = HashMap<String, Int>()
        val total = headers.filterNotNull().groupingBy { it }.eachCount()
        return groups.mapIndexed { gi, g ->
            val base = headers[gi] ?: return@mapIndexed g
            if (explicit[gi]) return@mapIndexed g.copy(name = base + "·" + g.name)
            val n = total.getValue(base)
            if (n <= 1) return@mapIndexed g.copy(name = base)
            val idx = (seen[base] ?: 0) + 1
            seen[base] = idx
            g.copy(name = base + "·第" + chineseNum(idx) + "组")
        }
    }

    /**
     * 同一个场次在正文页眉里会有多种 OCR 写法（`中心理解` / `中心理觸解` / `逻辑填空` / `逻辑慎空`）。
     * 先按「长度」投票选出主流长度，再把同长度的候选逐字投票合并，修掉个别错字。
     */
    private fun mergeVariants(votes: Map<String, Int>, freq: Map<Char, Int>, bookLen: Int): String {
        // 场次名长度全书基本一致：优先选和全书主流长度相同的写法（OCR 错字多半是多认/少认一个字）
        val cands = votes.keys.filter { it.length == bookLen }.ifEmpty { votes.keys }
        if (cands.size == 1) return cands.first()
        return cands.maxByOrNull { h ->
            val avg = h.sumOf { freq[it] ?: 0 }.toDouble() / h.length
            avg * 1000 + votes.getValue(h)
        } ?: votes.keys.first()
    }

    private fun chineseNum(n: Int): String {
        val digits = "零一二三四五六七八九"
        return when {
            n <= 0 -> n.toString()
            n < 10 -> digits[n].toString()
            n < 20 -> "十" + if (n == 10) "" else digits[n % 10].toString()
            else -> digits[n / 10].toString() + "十" + if (n % 10 == 0) "" else digits[n % 10].toString()
        }
    }

    // ---------------- 答案 ----------------

    private fun normalizeDashText(text: String): String =
        text.replace('–', '-').replace('—', '-').replace('－', '-')

    private fun countAnswerPatterns(text: String): Int {
        val t = normalizeDashText(text)
        var n = 0
        n += Regex("""\d{1,3}\s*[-~至一、，,．.]\s*\d{1,3}\s*[:：;；]?\s*[A-H]{2,30}""").findAll(t).count()
        n += Regex("""[(（]\d{1,3}[)）]\s*[A-H](?![A-Za-z])""").findAll(t).count()
        n += Regex("""(?<![\dA-Za-z])\d{1,3}\s*[.、：:]\s*[A-H](?![A-Za-z])""").findAll(t).count()
        return n
    }

    fun findAnswerStart(pages: List<String>): Int {
        var last = -1
        for (i in pages.indices.reversed()) {
            if (countAnswerPatterns(pages[i]) >= 2) {
                last = i
                break
            }
        }
        if (last < 0) return pages.size
        var first = last
        var gap = 0
        var i = last - 1
        while (i >= 0) {
            if (countAnswerPatterns(pages[i]) >= 2) {
                first = i
                gap = 0
            } else {
                gap++
                if (gap > 2) break
            }
            i--
        }
        return first
    }

    private fun lettersOf(line: String): List<Int> {
        // 单独一题的答案：`16: D`、`31 C`
        val single = Regex("""^\s*\d{1,3}\s*[:：;；]?\s*([A-H])\s*$""").find(line)
        if (single != null) return listOf(single.groupValues[1][0] - 'A')
        // 兼容没有区间符号的答案行（如 `ABCDA BCDAB`），但要求字母足够多、且不是标题
        if (!Regex("""\d{1,3}\s*[-~至一–—、，,．.]\s*\d{1,3}""").containsMatchIn(line)) {
            val letters2 = line.replace(Regex("""[\d\s\-–—~至:：;；.、,，一|｜]"""), "")
                .replace('0', 'D').replace('8', 'B')
                .filter { it in 'A'..'H' }
            val digits = line.count { it in '0'..'9' }
            return if (letters2.length >= 5 && digits >= 2) letters2.map { it - 'A' } else emptyList()
        }
        val lettersOnly = line.replace(Regex("""[\d\s\-–—~至:：;；.、,，一]"""), "")
            .replace('0', 'D')
            .replace('8', 'B')
            .filter { it in 'A'..'H' }
        return lettersOnly.map { it - 'A' }
    }

    /** 答案页 → 按章节标题切段（没有标题时返回一个空标题段）。 */
    fun detectAnswerSections(pages: List<String>, start: Int): List<Pair<String, List<Int>>> {
        if (start >= pages.size) return emptyList()
        val titles = ArrayList<String>()
        val blocks = ArrayList<MutableList<Int>>()
        var current: MutableList<Int>? = null
        for (i in start until pages.size) {
            for (line in pages[i].split("\n")) {
                val t = line.trim()
                if (t.isEmpty()) continue
                if (isSectionHeading(t)) {
                    current = ArrayList()
                    titles.add(shorten(t))
                    blocks.add(current!!)
                    continue
                }
                val letters = lettersOf(t)
                if (letters.size < 2) continue
                if (current == null) {
                    current = ArrayList()
                    titles.add("")
                    blocks.add(current!!)
                }
                current.addAll(letters)
            }
        }
        return titles.indices.map { titles[it] to blocks[it] }
    }

    private fun keyOf(title: String): String =
        KEY.find(title)?.value?.replace('題', '题') ?: TextCleaner.normalizeTitle(title)

    private fun fillAnswers(
        groups: List<ParsedGroup>,
        answerSections: List<Pair<String, List<Int>>>,
        pages: List<String>,
        answerStart: Int
    ): List<ParsedGroup> {
        val result = groups.map { it.copy(questions = it.questions.toList()) }.toMutableList()
        val used = BooleanArray(answerSections.size)

        // 1) 按章节标题逐段对应：只有「字母数 ≈ 题目数」才敢用，避免错位
        if (answerSections.size >= 2 && groups.size >= 2) {
            for ((gi, g) in result.withIndex()) {
                val gk = keyOf(g.name)
                if (gk.isBlank()) continue
                val si = answerSections.indices.firstOrNull { used[it].not() && keyOf(answerSections[it].first) == gk }
                if (si == null) continue
                val letters = answerSections[si].second
                val n = g.questions.size
                val tolerance = maxOf(3, n / 10)
                if (letters.isEmpty() || Math.abs(letters.size - n) > tolerance) continue
                used[si] = true
                var cursor = 0
                val qs = g.questions.map { q ->
                    if (q.answer < 0 && cursor < letters.size) {
                        val ans = letters[cursor++]
                        q.copy(answer = ans)
                    } else q
                }
                result[gi] = g.copy(questions = qs)
            }
        }

        // 2) 剩余题目按全局字母顺序兜底
        val remainingLetters = ArrayList<Int>()
        for (i in answerSections.indices) {
            if (!used[i]) remainingLetters.addAll(answerSections[i].second)
        }
        var cursor = 0
        for ((gi, g) in result.withIndex()) {
            val qs = g.questions.map { q ->
                if (q.answer < 0 && cursor < remainingLetters.size) {
                    val ans = remainingLetters[cursor++]
                    q.copy(answer = ans)
                } else q
            }
            result[gi] = g.copy(questions = qs)
        }

        // 2.5) 全局顺序策略：整本书答案本来就是按题目顺序排的，
        // 若它覆盖的题数更多，就采用它（比逐段对齐更容易全量命中）
        val globalLetters = ArrayList<Int>()
        for ((_, letters) in answerSections) globalLetters.addAll(letters)
        if (globalLetters.size >= result.sumOf { g -> g.questions.count { it.answer >= 0 } }) {
            val alt = ArrayList<ParsedGroup>()
            var c2 = 0
            for (g in groups) {
                val qs = g.questions.map { q ->
                    if (c2 < globalLetters.size) {
                        val ans = globalLetters[c2++]
                        q.copy(answer = ans)
                    } else q
                }
                alt.add(g.copy(questions = qs))
            }
            val altCount = alt.sumOf { g -> g.questions.count { it.answer >= 0 } }
            val curCount = result.sumOf { g -> g.questions.count { it.answer >= 0 } }
            if (altCount > curCount) {
                for (i in alt.indices) result[i] = alt[i]
            }
        }

        // 2.6) 页内答案行（讲义 / 夸夸刷这类书）：答案不集中在最后，而是每组末尾一行
        //     `答案·1一5：DACAB`，或 `答案 BDDAB` + 下一行 `：1一5：`。按出现顺序兜底。
        val inline = collectInlineAnswers(pages)
        if (inline.size >= 2) {
            val alt = ArrayList<ParsedGroup>()
            var c3 = 0
            for (g in groups) {
                val qs = g.questions.map { q ->
                    if (c3 < inline.size) q.copy(answer = inline[c3++]) else q
                }
                alt.add(g.copy(questions = qs))
            }
            val altCount = alt.sumOf { g -> g.questions.count { it.answer >= 0 } }
            val curCount = result.sumOf { g -> g.questions.count { it.answer >= 0 } }
            if (altCount > curCount) {
                for (i in alt.indices) result[i] = alt[i]
            }
        }

        // 2.7) 按「答案块」逐组对齐：答案区里通常每组/每章一段（`第X组`、`专项刷题二`、`实战演练一`）。
        //     每组只用自己的那段，缺几道就缺几道，不会把别组的答案挪过来。
        val blocks = collectAnswerBlocks(pages, answerStart)
        if (blocks.size >= result.size && result.size >= 2) {
            val close = result.indices.count { gi ->
                val n = result[gi].questions.size
                Math.abs(blocks[gi].size - n) <= maxOf(3, n / 4)
            }
            if (close >= (result.size * 3) / 4) {
                val alt = result.toMutableList()
                for (gi in result.indices) {
                    val letters = blocks[gi]
                    val n = result[gi].questions.size
                    if (Math.abs(letters.size - n) > maxOf(3, n / 4)) continue
                    var c = 0
                    alt[gi] = result[gi].copy(questions = result[gi].questions.map { q ->
                        if (q.answer < 0 && c < letters.size) q.copy(answer = letters[c++]) else q
                    })
                }
                val altCount = alt.sumOf { g -> g.questions.count { it.answer >= 0 } }
                val curCount = result.sumOf { g -> g.questions.count { it.answer >= 0 } }
                if (altCount > curCount) {
                    for (i in alt.indices) result[i] = alt[i]
                }
            }
        }

        // 3) 题号映射兜底（个别文字版 PDF）
        if (result.sumOf { g -> g.questions.count { it.answer >= 0 } } == 0) {
            val map = extractAnswers(pages, answerStart)
            if (map.isNotEmpty()) {
                var seq = 0
                for ((gi, g) in result.withIndex()) {
                    val qs = g.questions.map { q ->
                        seq++
                        val ans = map[seq]
                        if (q.answer < 0 && ans != null) q.copy(answer = ans) else q
                    }
                    result[gi] = g.copy(questions = qs)
                }
            }
        }
        return result
    }

    /**
     * 答案块：把答案区按「组 / 章」切成多段。
     * 块头形如 `第X组`、`第X部分`、`专项刷题二`、`实战演练一`、`答案对照表`。
     */
    private fun collectAnswerBlocks(pages: List<String>, start: Int): List<List<Int>> {
        if (start >= pages.size) return emptyList()
        val blocks = ArrayList<MutableList<Int>>()
        var cur: MutableList<Int>? = null
        val head = Regex("""^(第[一二三四五六七八九十百\d]{1,3}[组部分]|专项|实战演练|练习[一二三四五六七八九十\d]|[一二三四五六七八九十]{1,3}、)""")
        for (i in start until pages.size) {
            for (raw in pages[i].split("\n")) {
                val t = raw.trim()
                if (t.isEmpty() || t.length > 60) continue
                if (head.containsMatchIn(t) || t.contains("答案对照表")) {
                    cur = ArrayList()
                    blocks.add(cur!!)
                }
                val letters = lettersOf(t)
                if (letters.size >= 2) {
                    if (cur == null) {
                        cur = ArrayList()
                        blocks.add(cur!!)
                    }
                    cur.addAll(letters)
                }
            }
        }
        return blocks
    }

    /**
     * 页内答案行：讲义/夸夸刷这类书每组末尾给一行答案（`答案·1一5：DACAB 6一8：AAC`），
     * 或不带区间（`答案 BDDAB` + 下一行 `：1一5：`）。按出现顺序收字母做兜底。
     */
    private fun collectInlineAnswers(pages: List<String>): List<Int> {
        val out = ArrayList<Int>()
        for (page in pages) {
            val lines = page.split("\n")
            for (idx in lines.indices) {
                val t = lines[idx].trim()
                if (t.length !in 2..60 || !t.contains("答案")) continue
                // 题目正文里也会出现「答案」，这类句子排除
                if (t.contains("答案是") || t.contains("答案为") || t.contains("答案的是")) continue
                // 从「答案」这一行往后连续取答案数据行（最多 8 行）
                var j = idx
                var taken = 0
                while (j < lines.size && taken < 8) {
                    val line = lines[j].trim()
                    if (line.isEmpty()) {
                        j++
                        continue
                    }
                    val letters = lettersOf(line)
                    if (letters.size >= 2) {
                        out.addAll(letters)
                        taken++
                        j++
                    } else if (j == idx) {
                        // 标题行本身没有字母（`答案对照表`），继续看下一行
                        j++
                    } else {
                        break
                    }
                }
            }
        }
        return out
    }

    /** 按题号解析答案（文字版 PDF 的 `1.A 2.B` 之类）。 */
    fun extractAnswers(pages: List<String>, start: Int): Map<Int, Int> {
        if (start >= pages.size) return emptyMap()
        val text = normalizeDashText(pages.subList(start, pages.size).joinToString("\n"))
        val map = HashMap<Int, Int>()

        Regex("""(\d{1,3})\s*[-~至一、，,．.]\s*(\d{1,3})\s*[:：;；]?\s*([A-H][A-H\s]{1,40})""")
            .findAll(text).forEach { m ->
                val from = m.groupValues[1].toIntOrNull() ?: return@forEach
                val to = m.groupValues[2].toIntOrNull() ?: return@forEach
                val letters = m.groupValues[3].replace(Regex("""\s"""), "")
                for ((k, ch) in letters.withIndex()) {
                    val num = from + k
                    if (num in from..to && ch in 'A'..'H') map[num] = ch - 'A'
                }
            }
        Regex("""[(（](\d{1,3})[)）]\s*([A-H])(?![A-Za-z])""").findAll(text).forEach { m ->
            val num = m.groupValues[1].toIntOrNull() ?: return@forEach
            val ch = m.groupValues[2].firstOrNull() ?: return@forEach
            if (map[num] == null) map[num] = ch - 'A'
        }
        Regex("""(?<![\dA-Za-z])(\d{1,3})\s*[.、：:]\s*([A-H])(?![A-Za-z])""").findAll(text).forEach { m ->
            val num = m.groupValues[1].toIntOrNull() ?: return@forEach
            val ch = m.groupValues[2].firstOrNull() ?: return@forEach
            if (map[num] == null) map[num] = ch - 'A'
        }
        return map
    }
}
