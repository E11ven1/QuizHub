package com.quizhub.app.data

/**
 * Markdown 题库解析（原生 md 兼容）。
 *
 * 支持的结构（与桌面 md2bank.ps1 一致）：
 * ```
 * # 书名
 * ## 目录
 * - 条目 …… 3            ← 忽略
 * ## **逻辑填空高分必刷难题（一）**   ← 新分组
 * **1.**                  ← 新题目
 * 　题干文字……
 * 　A. 选项一
 * 　B. 选项二
 * ![图](https://…)        ← 图片：出现在选项前挂题干，出现在选项后挂该选项
 * ```
 * 图片先保留远程地址/相对路径，由导入流程负责下载或复制。
 */
object MarkdownBank {

    private val SEC = Regex("""^##\s+\*{0,2}(.+?)\*{0,2}\s*$""")
    private val Q_MD = Regex("""^\*\*\s*(\d{1,3})\s*[.．、]?\s*\*\*\s*(.*)$""")
    private val Q_PLAIN = Regex("""^(\d{1,3})\s*[.．、]\s*(?![0-9])(.*)$""")
    private val OPT = Regex("""^\s*([A-Da-d])\s*[.．、]\s*(.*)$""")
    private val IMG_LINE = Regex("""^\s*!\[([^\]]*)\]\(([^)\s]+)\)\s*$""")
    /** 材料标记：材料 / 材料： / 【材料】 / 材料一 */
    private val MATERIAL = Regex("""^\s*【?材料[一二三四五六七八九十\d]{0,3}】?\s*[:：]?\s*$""")
    private val IMG_INLINE = Regex("""!\[([^\]]*)\]\(([^)\s]+)\)""")

    /** 解析结果：题目里的 imagePath/optionImages 暂存 URL 或相对路径，导入时再落地。 */
    fun parse(text: String): ParsedBook {
        val lines = text.replace("\r\n", "\n").split("\n")
        val groups = ArrayList<ParsedGroup>()
        var quests = ArrayList<ParsedQuestion>()
        var groupName = ""
        var stem = ArrayList<String>()
        var options = ArrayList<String>()
        var qImage = ""
        var optionImages = arrayOfNulls<String>(8)
        var inToc = false
        var started = false
        // 答案区：题干里的「答案：C」或文末「## 参考答案」里的 1—5 ABCDE
        var pendingAnswer = -1
        val answerBySection = LinkedHashMap<String, MutableMap<Int, Char>>()
        val globalAnswers = LinkedHashMap<Int, Char>()
        var answerSection: MutableMap<Int, Char>? = null
        // 文末「# 第二部分 参考答案」：按 ## 标题分块，标题与题目分组同名，一一对应
        var answerMode = false
        // 材料：`材料`/`【材料】` 开头的一段，后续所有题共用，直到下一个材料或下一组
        var materialText = ""
        var materialImages = ArrayList<String>()
        var pendingMaterial = ArrayList<String>()   // 紧挨在题目前面的图片 = 这题的材料图
        var inMaterial = false

        fun recordAnswers(line: String, target: MutableMap<Int, Char>) {
            var hit = false
            Regex("""(\d{1,3})\s*[—\-~至一]\s*(\d{1,3})\s*[:：]?\s*([A-Ha-h]{1,20})""").findAll(line).forEach { m ->
                val from = m.groupValues[1].toIntOrNull() ?: return@forEach
                val to = m.groupValues[2].toIntOrNull() ?: return@forEach
                val letters = m.groupValues[3].uppercase()
                for ((k, ch) in letters.withIndex()) {
                    val num = from + k
                    if (num > to) break
                    target[num] = ch
                }
                hit = true
            }
            Regex("""(?:^|[\s，,；;])(\d{1,3})\s*[.、：:]\s*([A-Ha-h])(?![A-Za-z])""").findAll(line).forEach { m ->
                val num = m.groupValues[1].toIntOrNull() ?: return@forEach
                target[num] = m.groupValues[2].uppercase()[0]
                hit = true
            }
        }

        fun flushQuestion() {
            if (!started) return
            var stemText = stem.joinToString("\n").trim()
            if (stemText.isNotBlank() || qImage.isNotBlank()) {
                // 「答案：C」可能落在题干末尾，也可能被拼进最后一个选项，两处都找
                val ansRe = Regex("""(?:【答案】|正确答案|参考答案|答案)\s*[:：]?\s*([A-Ha-h])(?![A-Za-z])""")
                ansRe.find(stemText)?.let { m ->
                    pendingAnswer = m.groupValues[1].uppercase()[0] - 'A'
                    stemText = stemText.replace(m.value, "").trim()
                }
                for (i in options.indices) {
                    val m = ansRe.find(options[i]) ?: continue
                    pendingAnswer = m.groupValues[1].uppercase()[0] - 'A'
                    options[i] = options[i].replace(m.value, "").trim()
                }
                // 选项只有图没有文字时，补一句占位，否则导入后会被当成“没有选项”
                val opts = options.mapIndexed { i, s ->
                    val txt = s.trim()
                    if (txt.isBlank()) {
                        val img = optionImages.getOrNull(i)
                        if (img.isNullOrBlank()) "（选项缺失）" else "（见图）"
                    } else txt
                }
                val imgs = optionImages.take(opts.size).map { it ?: "" }
                val hasAnswer = pendingAnswer in opts.indices
                quests.add(
                    ParsedQuestion(
                        stem = stemText,
                        options = opts,
                        answer = if (hasAnswer) pendingAnswer else -1,
                        status = if (hasAnswer && opts.size >= 2) Question.STATUS_NORMAL else Question.STATUS_NEEDS_FIX,
                        optionsIncomplete = opts.size < 4,
                        imagePath = qImage,
                        optionImages = imgs,
                        sharedImages = materialImages.toList(),
                        material = materialText,
                        number = 0
                    )
                )
            }
            stem = ArrayList()
            options = ArrayList()
            qImage = ""
            optionImages = arrayOfNulls(8)
            started = false
            pendingAnswer = -1
        }

        fun flushGroup() {
            flushQuestion()
            if (quests.isNotEmpty()) {
                groups.add(ParsedGroup(groupName.ifBlank { "未分组" }, quests))
            }
            quests = ArrayList()
        }

        for (li in lines.indices) {
            val raw = lines[li]
            val line = raw.replace("\uFEFF", "").trim()
            if (line.isEmpty()) continue
            if (line.startsWith("# ") && !line.startsWith("## ")) {
                // 书籍标题忽略；「参考答案」开始进入答案区
                if (line.contains("答案")) {
                    flushGroup()
                    answerMode = true
                    answerSection = null
                }
                continue
            }
            if (line.startsWith("## ")) {
                val name = SEC.find(line)?.groupValues?.get(1)?.trim().orEmpty()
                if (name == "目录") {
                    inToc = true
                    continue
                }
                inToc = false
                if (answerMode) {
                    flushGroup()
                    val map = LinkedHashMap<Int, Char>()
                    answerBySection[name] = map
                    answerSection = map
                    continue
                }
                if (name.contains("答案")) {
                    // 答案区开始：后面按 1—5 ABCDE / 1.A 2.B 解析，不再当题目
                    flushGroup()
                    val map = LinkedHashMap<Int, Char>()
                    answerBySection[name] = map
                    answerSection = map
                    continue
                }
                if (name.isNotBlank()) {
                    flushGroup()
                    groupName = name
                    answerSection = null
                }
                continue
            }
            if (inToc) {
                if (line.startsWith("- ") || line.startsWith("* ")) continue
                inToc = false
            }
            if (answerSection != null) {
                recordAnswers(line, answerSection!!)
                continue
            }

            // 独占一行的图片：看下一行是不是新题，是 → 这是下一题的材料图（资料分析常见）
            val imgOnly = IMG_LINE.find(line)
            if (imgOnly != null) {
                val src = imgOnly.groupValues[2]
                var next = ""
                var k = li + 1
                while (k < lines.size) {
                    val nx = lines[k].trim()
                    if (nx.isNotEmpty()) { next = nx; break }
                    k++
                }
                val nextIsQuestion = Q_MD.find(next) != null || Q_PLAIN.find(next) != null
                if (nextIsQuestion) {
                    pendingMaterial.add(src)
                } else if (options.isNotEmpty()) {
                    val idx = options.size - 1
                    if (idx < optionImages.size) optionImages[idx] = src
                } else if (started) {
                    if (qImage.isBlank()) qImage = src else qImage = qImage + "|" + src
                }
                continue
            }

            // 材料标记：短行且以「材料」开头，开始收集材料正文，直到下一题/下一组
            if (!inMaterial && MATERIAL.find(line) != null) {
                inMaterial = true
                materialText = ""
                materialImages = ArrayList()
                flushQuestion()
                continue
            }
            if (inMaterial) {
                // 遇到题号就结束材料段，把这一行交给下面的题目处理
                if (Q_MD.find(line) != null || Q_PLAIN.find(line) != null) {
                    inMaterial = false
                } else {
                // 材料里的图片单独存，附给后面的每道题
                val imgOnly = IMG_LINE.find(line)
                if (imgOnly != null) {
                    materialImages.add(imgOnly.groupValues[2])
                    continue
                }
                IMG_INLINE.findAll(line).forEach { materialImages.add(it.groupValues[2]) }
                val plain = stripImages(line)
                if (plain.isNotBlank()) materialText = if (materialText.isEmpty()) plain else materialText + "\n" + plain
                continue
                }
            }

            val qm = Q_MD.find(line) ?: Q_PLAIN.find(line)
            if (qm != null) {
                flushQuestion()
                started = true
                materialImages = ArrayList(pendingMaterial)
                pendingMaterial = ArrayList()
                val rest = qm.groupValues[2].trim()
                if (rest.isNotEmpty()) stem.add(stripImages(rest))
                continue
            }
            if (!started) continue

            val om = OPT.find(line)
            if (om != null) {
                options.add(stripImages(om.groupValues[2]).trim())
                continue
            }
            // 正文：行内图片抽出来挂题干，文字留下
            val inline = IMG_INLINE.findAll(line).toList()
            if (inline.isNotEmpty()) {
                for (m in inline) {
                    val src = m.groupValues[2]
                    if (options.isNotEmpty()) {
                        val idx = options.size - 1
                        if (idx < optionImages.size) optionImages[idx] = src
                    } else if (qImage.isBlank()) qImage = src else qImage = qImage + "|" + src
                }
            }
            val plain = stripImages(line)
            if (plain.isBlank()) continue
            if (options.isNotEmpty()) {
                val i = options.size - 1
                options[i] = options[i] + plain
            } else {
                stem.add(plain)
            }
        }
        flushGroup()

        var clean = groups.filter { it.questions.isNotEmpty() }

        // 应用答案：先按分组名匹配答案区，再按顺序填
        if (answerBySection.isNotEmpty()) {
            fun norm(s: String) = s.replace(Regex("""[\s\*（()）【】\[\]]"""), "")
                .replace("高分必刷难题", "").replace("答案", "")

            val used = HashSet<String>()
            clean = clean.map { g ->
                val key = norm(g.name)
                val sec = answerBySection.entries.firstOrNull { used.contains(it.key).not() && norm(it.key) == key }
                if (sec == null) return@map g
                used.add(sec.key)
                g.copy(questions = g.questions.mapIndexed { i, q ->
                    if (q.answer >= 0) return@mapIndexed q
                    val ch = sec.value[i + 1]
                    if (ch != null) {
                        val idx = ch - 'A'
                        if (idx in q.options.indices) q.copy(answer = idx, status = Question.STATUS_NORMAL) else q
                    } else q
                })
            }
            // 只有一个答案区、又没匹配上任何分组时，按全书顺序填
            val leftover = answerBySection.entries.filter { used.contains(it.key).not() }
            val seq = if (used.isEmpty() && answerBySection.size == 1) answerBySection.values.first() else leftover.firstOrNull()?.value
            if (seq != null && seq.isNotEmpty()) {
                var n = 0
                clean = clean.map { g ->
                    g.copy(questions = g.questions.map { q ->
                        n++
                        if (q.answer >= 0) return@map q
                        val ch = seq[n]
                        if (ch != null) {
                            val idx = ch - 'A'
                            if (idx in q.options.indices) q.copy(answer = idx, status = Question.STATUS_NORMAL) else q
                        } else q
                    })
                }
            }
        }

        return ParsedBook("Markdown 题库", 0, clean)
    }

    private fun stripImages(s: String): String =
        s.replace(IMG_INLINE, "").replace(Regex("""\s{2,}"""), " ").trim()

    /** 收集一本书里所有图片地址，便于导入前统一下载。 */
    fun imageSources(book: ParsedBook): List<String> {
        val out = LinkedHashSet<String>()
        for (g in book.groups) for (q in g.questions) {
            if (q.imagePath.isNotBlank()) q.imagePath.split("|").forEach { if (it.isNotBlank()) out.add(it) }
            q.optionImages.forEach { if (it.isNotBlank()) out.add(it) }
        }
        return out.toList()
    }

    /** 用「源地址 → 本地文件」的映射替换题目里的图片地址。 */
    fun applyLocalImages(book: ParsedBook, map: Map<String, String>): ParsedBook = book.copy(
        groups = book.groups.map { g ->
            g.copy(questions = g.questions.map { q ->
                val img = q.imagePath.split("|").filter { it.isNotBlank() }
                    .mapNotNull { map[it] }.firstOrNull().orEmpty()
                q.copy(
                    imagePath = img,
                    optionImages = q.optionImages.map { map[it] ?: "" }
                )
            })
        }
    )
}
