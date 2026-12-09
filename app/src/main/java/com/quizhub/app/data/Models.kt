package com.quizhub.app.data

/** 分类（用户自建）。 */
data class Category(val id: Long, val name: String, val parentId: Long = 0L) {
    val isTop: Boolean get() = parentId == 0L
}

/** 一本书（一套题库）。 */
data class Book(
    val id: Long,
    val title: String,
    val author: String = "",
    val categoryId: Long = 0L,
    val color: String = "#6D4AFF",
    val createdAt: Long = 0L,
    val sourcePages: Int = 0,
    /** practice = 练习题库；exam = 考试题库（考试专栏里选） */
    val kind: String = KIND_PRACTICE
) {
    val isExam: Boolean get() = kind == KIND_EXAM

    companion object {
        const val KIND_PRACTICE = "practice"
        const val KIND_EXAM = "exam"
    }
}

/** 组：一本书内的分组。 */
data class Group(val id: Long, val bookId: Long, val name: String, val ord: Int = 0)

/** 题目。answer 为选项下标，-1 表示缺失。 */
data class Question(
    val id: Long,
    val groupId: Long,
    val bookId: Long,
    val stem: String,
    val options: List<String>,
    val answer: Int,
    val analysis: String = "",
    val status: String = STATUS_NORMAL,
    val optionsIncomplete: Boolean = false,
    val ord: Int = 0,
    /** 题干配图（图形推理），空串表示没有。 */
    val imagePath: String = "",
    /** 每个选项的配图，与 options 一一对应，空串表示该选项没有图。 */
    val optionImages: List<String> = emptyList(),
    /**
     * 材料题共用图（一张表/图对应多道题）。跨页材料或一页里有多张图表时会有多张，
     * 答题页按顺序横向滑动查看。
     */
    val sharedImages: List<String> = emptyList(),
    /** 材料正文（资料分析这类一材料多题），空串表示没有。 */
    val material: String = ""
) {
    val hasImage: Boolean get() = imagePath.isNotBlank() || optionImages.any { it.isNotBlank() }

    /** 可判分：选项 >= 2 且答案在范围内。 */
    val answerable: Boolean get() = options.size >= 2 && answer >= 0 && answer < options.size

    val needsFix: Boolean get() = status != STATUS_NORMAL || !answerable

    companion object {
        const val STATUS_NORMAL = "normal"
        const val STATUS_NEEDS_FIX = "needs_fix"
    }
}

/** 一次练习。mode: instant / everyN / group。 */
data class Session(
    val id: Long,
    val bookId: Long,
    val groupId: Long,
    val mode: String,
    val batchN: Int,
    val startedAt: Long,
    val finishedAt: Long,
    /** 非空表示这是一次「指定题目」的练习（错题重做等）。 */
    val questionIds: List<Long> = emptyList(),
    /** 上次停留到第几题（0 起），用于退出后接着做。 */
    val lastIndex: Int = 0,
    /** 已经揭示过答案的题目 id。 */
    val revealed: List<Long> = emptyList(),
    /** 考试模式的倒计时（分钟），0 表示不限时。 */
    val durationMin: Int = 0
) {
    val finished: Boolean get() = finishedAt > 0
}

/** 一次作答。 */
data class Attempt(
    val id: Long,
    val sessionId: Long,
    val questionId: Long,
    val bookId: Long,
    val groupId: Long,
    val sel: Int,
    val correct: Boolean,
    val ms: Long,
    val at: Long
)

/** 错题记录。state: open / fixed / removed。 */
data class Wrong(
    val id: Long,
    val bookId: Long,
    val questionId: Long,
    val times: Int,
    val lastWrongAt: Long,
    val lastAttemptAt: Long,
    val note: String = "",
    val streak: Int = 0,
    val state: String = STATE_OPEN
) {
    val removed: Boolean get() = state == STATE_REMOVED
    val fixed: Boolean get() = state == STATE_FIXED

    companion object {
        const val STATE_OPEN = "open"
        const val STATE_FIXED = "fixed"
        const val STATE_REMOVED = "removed"
    }
}

/** 书卡片需要的汇总。 */
data class BookCard(
    val book: Book,
    val groupCount: Int,
    val questionCount: Int,
    val answered: Int,
    val accuracy: Double
)

/** 导入时使用的中间结构。 */
data class ParsedQuestion(
    val stem: String,
    val options: List<String>,
    val answer: Int,
    val analysis: String = "",
    val status: String = Question.STATUS_NORMAL,
    val optionsIncomplete: Boolean = false,
    val imagePath: String = "",
    val optionImages: List<String> = emptyList(),
    val sharedImages: List<String> = emptyList(),
    /** 原文里的题号（解析用，导入后不再保留） */
    val number: Int = 0,
    /**
     * 材料正文（表格、「根据下列资料完成以下各题」这些）。导入时决定：
     * 这一组裁到了材料图就丢掉文本（避免和图重复），没裁到就拼回题干。
     */
    val material: String = ""
)

data class ParsedGroup(val name: String, val questions: List<ParsedQuestion>)

data class ParsedBook(
    val title: String,
    val sourcePages: Int = 0,
    val groups: List<ParsedGroup>
) {
    val questionCount: Int get() = groups.sumOf { it.questions.size }
    val needsFixCount: Int get() = groups.sumOf { g -> g.questions.count { it.status != Question.STATUS_NORMAL } }
}

data class ImportResult(
    val bookId: Long,
    val total: Int,
    val groupCount: Int,
    val needsFix: Int
)

/** PDF 书签条目（从 PdfText 里解耦：桌面工具只依赖这个类型，不需要 pdfbox）。 */
data class OutlineEntry(val title: String, val pageIndex: Int)
