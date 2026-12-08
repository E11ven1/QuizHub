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

        fun flushQuestion() {
            if (!started) return
            val stemText = stem.joinToString("\n").trim()
            if (stemText.isNotBlank() || qImage.isNotBlank()) {
                // 选项只有图没有文字时，补一句占位，否则导入后会被当成“没有选项”
                val opts = options.mapIndexed { i, s ->
                    val txt = s.trim()
                    if (txt.isBlank()) {
                        val img = optionImages.getOrNull(i)
                        if (img.isNullOrBlank()) "（选项缺失）" else "（见图）"
                    } else txt
                }
                val imgs = optionImages.take(opts.size).map { it ?: "" }
                quests.add(
                    ParsedQuestion(
                        stem = stemText,
                        options = opts,
                        answer = -1,
                        status = if (opts.size >= 2) Question.STATUS_NEEDS_FIX else Question.STATUS_NEEDS_FIX,
                        optionsIncomplete = opts.size < 4,
                        imagePath = qImage,
                        optionImages = imgs,
                        number = 0
                    )
                )
            }
            stem = ArrayList()
            options = ArrayList()
            qImage = ""
            optionImages = arrayOfNulls(8)
            started = false
        }

        fun flushGroup() {
            flushQuestion()
            if (quests.isNotEmpty()) {
                groups.add(ParsedGroup(groupName.ifBlank { "未分组" }, quests))
            }
            quests = ArrayList()
        }

        for (raw in lines) {
            val line = raw.replace("\uFEFF", "").trim()
            if (line.isEmpty()) continue
            if (line.startsWith("# ") && !line.startsWith("## ")) {
                // 书籍标题，忽略（用文件名当题库名）
                continue
            }
            if (line.startsWith("## ")) {
                val name = SEC.find(line)?.groupValues?.get(1)?.trim().orEmpty()
                if (name == "目录") {
                    inToc = true
                    continue
                }
                inToc = false
                if (name.isNotBlank()) {
                    flushGroup()
                    groupName = name
                }
                continue
            }
            if (inToc) {
                if (line.startsWith("- ") || line.startsWith("* ")) continue
                inToc = false
            }

            // 独占一行的图片
            IMG_LINE.find(line)?.let { m ->
                val src = m.groupValues[2]
                if (options.isNotEmpty()) {
                    val idx = options.size - 1
                    if (idx < optionImages.size) optionImages[idx] = src
                } else if (started) {
                    if (qImage.isBlank()) qImage = src else qImage = qImage + "|" + src
                }
                return@let
            }
            if (IMG_LINE.matches(line)) continue

            val qm = Q_MD.find(line) ?: Q_PLAIN.find(line)
            if (qm != null) {
                flushQuestion()
                started = true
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

        val clean = groups.filter { it.questions.isNotEmpty() }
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
