package com.quizhub.app.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray

/** 业务数据访问层。UI 只调用这里，不直接写 SQL。 */
object Model {

    // ---------------- 设置 ----------------

    const val KEY_MODE = "show_answer_mode"
    const val KEY_N = "n_per_batch"
    const val KEY_EXIT_N = "wrong_exit_n"
    const val KEY_THEME = "theme"
    const val KEY_TIMEOUT_MIN = "avg_timeout_min"
    /** 图形题：是否把「一张图含四个选项」自动拆成 A/B/C/D 四张图（默认关闭，只显示字母） */
    const val KEY_SPLIT_OPTIONS = "split_option_images"

    fun setting(key: String, def: String): String {
        Db.db.rawQuery("SELECT value FROM setting WHERE key=?", arrayOf(key)).use { c ->
            return if (c.moveToFirst()) c.getString(0) else def
        }
    }

    fun settingInt(key: String, def: Int): Int = setting(key, def.toString()).toIntOrNull() ?: def

    fun putSetting(key: String, value: String) {
        val values = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        Db.db.insertWithOnConflict("setting", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun allSettings(): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        Db.db.rawQuery("SELECT key, value FROM setting", null).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = c.getString(1)
        }
        return map
    }

    val nPerBatch: Int get() = settingInt(KEY_N, 10).coerceIn(1, 200)
    val exitN: Int get() = settingInt(KEY_EXIT_N, 0).coerceAtLeast(0)
    val answerMode: String get() = setting(KEY_MODE, Rules.MODE_GROUP)
    val splitOptionImages: Boolean get() = settingInt(KEY_SPLIT_OPTIONS, 0) == 1
    val theme: String get() = setting(KEY_THEME, "system")

    /** 练习时是否乱序出题 */
    val shufflePractice: Boolean get() = settingInt("shuffle_practice", 0) == 1

    fun setShufflePractice(v: Boolean) = putSetting("shuffle_practice", if (v) "1" else "0")

    /** 开始练习：统一入口，按设置决定乱序 / 只刷错题。 */
    fun startPractice(
        bookId: Long,
        groupId: Long,
        mode: String,
        batchN: Int,
        onlyWrong: Boolean = false
    ): Long {
        val ids: List<Long> = when {
            onlyWrong -> listWrong(bookId).map { it.question.id }
            shufflePractice -> (if (groupId > 0) listQuestions(groupId) else listQuestionsByBook(bookId))
                .map { it.id }.shuffled()
            else -> emptyList()
        }
        return createSession(bookId, groupId, mode, batchN, if (onlyWrong) ids.shuffled() else ids)
    }

    /** 题目字号缩放（85~130，默认 100） */
    val questionScale: Float get() = settingInt("q_scale_pct", 100).coerceIn(85, 130) / 100f

    fun setQuestionScale(pct: Int) = putSetting("q_scale_pct", pct.coerceIn(85, 130).toString())

    /** 平均用时阈值（毫秒），0 表示不限制。 */
    val avgThresholdMs: Long get() = settingInt(KEY_TIMEOUT_MIN, 5).coerceAtLeast(0) * 60_000L

    // ---------------- 分类 ----------------

    fun listCategories(): List<Category> {
        val list = ArrayList<Category>()
        Db.db.rawQuery("SELECT id, name, parentId FROM category ORDER BY sort ASC, id ASC", null).use { c ->
            while (c.moveToNext()) {
                list.add(Category(c.getLong(0), c.getString(1), c.getLong(2)))
            }
        }
        return list
    }

    fun listTopCategories(): List<Category> = listCategories().filter { it.isTop }

    fun listSubCategories(parentId: Long): List<Category> =
        listCategories().filter { it.parentId == parentId }

    /** 某分类自身 + 全部子分类的 id，用于筛选书本。 */
    fun categoryIds(id: Long): List<Long> =
        listOf(id) + listSubCategories(id).map { it.id }

    fun addCategory(name: String, parentId: Long = 0L): Long {
        val n = name.trim()
        require(n.isNotEmpty()) { "分类名不能为空" }
        val values = ContentValues().apply {
            put("name", n)
            put("parentId", if (parentId > 0) parentId else 0L)
            put("sort", System.currentTimeMillis())
        }
        return Db.db.insert("category", null, values)
    }

    fun renameCategory(id: Long, name: String) {
        val n = name.trim()
        require(n.isNotEmpty()) { "分类名不能为空" }
        val values = ContentValues().apply { put("name", n) }
        Db.db.update("category", values, "id=?", arrayOf(id.toString()))
    }

    fun deleteCategory(id: Long) {
        val ids = categoryIds(id)
        Db.tx { db ->
            for (cid in ids) {
                db.update(
                    "book",
                    ContentValues().apply { put("categoryId", 0) },
                    "categoryId=?",
                    arrayOf(cid.toString())
                )
                db.delete("category", "id=?", arrayOf(cid.toString()))
            }
        }
    }

    fun categoryName(id: Long): String {
        listCategories().firstOrNull { it.id == id }?.let { c ->
            if (c.parentId > 0) {
                val parent = listCategories().firstOrNull { it.id == c.parentId }
                if (parent != null) return parent.name + " / " + c.name
            }
            return c.name
        }
        return ""
    }

    // ---------------- 书 ----------------

    fun listBooks(kind: String? = null): List<Book> {
        val list = ArrayList<Book>()
        Db.db.rawQuery(
            "SELECT id, title, author, categoryId, color, createdAt, sourcePages, kind FROM book ORDER BY createdAt DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val b = readBook(c)
                if (kind == null || b.kind == kind) list.add(b)
            }
        }
        return list
    }

    fun getBook(id: Long): Book? {
        Db.db.rawQuery(
            "SELECT id, title, author, categoryId, color, createdAt, sourcePages, kind FROM book WHERE id=?",
            arrayOf(id.toString())
        ).use { c -> return if (c.moveToFirst()) readBook(c) else null }
    }

    fun addBook(
        title: String,
        categoryId: Long = 0,
        author: String = "",
        sourcePages: Int = 0,
        kind: String = "practice"
    ): Long {
        val values = ContentValues().apply {
            put("title", title.trim().ifEmpty { "未命名题库" })
            put("author", author)
            put("categoryId", categoryId)
            put("color", "#6D4AFF")
            put("createdAt", System.currentTimeMillis())
            put("sourcePages", sourcePages)
            put("kind", kind)
        }
        return Db.db.insert("book", null, values)
    }

    fun updateBook(id: Long, title: String? = null, categoryId: Long? = null) {
        val values = ContentValues()
        if (title != null) values.put("title", title.trim().ifEmpty { "未命名题库" })
        if (categoryId != null) values.put("categoryId", categoryId)
        if (values.size() > 0) Db.db.update("book", values, "id=?", arrayOf(id.toString()))
    }

    fun deleteBook(id: Long) {
        Db.tx { db ->
            val args = arrayOf(id.toString())
            db.delete("attempt", "bookId=?", args)
            db.delete("wrong", "bookId=?", args)
            db.delete("session", "bookId=?", args)
            db.delete("question", "bookId=?", args)
            db.delete("qgroup", "bookId=?", args)
            db.delete("book", "id=?", args)
        }
    }

    fun groupCount(bookId: Long): Int = scalarInt("SELECT COUNT(*) FROM qgroup WHERE bookId=?", bookId)

    fun questionCount(bookId: Long): Int = scalarInt("SELECT COUNT(*) FROM question WHERE bookId=?", bookId)

    fun groupQuestionCount(groupId: Long): Int = scalarInt("SELECT COUNT(*) FROM question WHERE groupId=?", groupId)

    fun needsFixCount(bookId: Long): Int = scalarInt(
        "SELECT COUNT(*) FROM question WHERE bookId=? AND (status<>'normal' OR answer<0)", bookId
    )

    /** 首页/题库用的书本卡片汇总。 */
    fun bookCards(): List<BookCard> {
        val stat = HashMap<Long, IntArray>() // bookId -> [attempts, correct, distinct]
        Db.db.rawQuery(
            "SELECT bookId, COUNT(*), SUM(correct), COUNT(DISTINCT questionId) FROM attempt GROUP BY bookId",
            null
        ).use { c ->
            while (c.moveToNext()) {
                stat[c.getLong(0)] = intArrayOf(c.getInt(1), c.getInt(2), c.getInt(3))
            }
        }
        val groupCounts = HashMap<Long, Int>()
        Db.db.rawQuery("SELECT bookId, COUNT(*) FROM qgroup GROUP BY bookId", null).use { c ->
            while (c.moveToNext()) groupCounts[c.getLong(0)] = c.getInt(1)
        }
        val questionCounts = HashMap<Long, Int>()
        Db.db.rawQuery("SELECT bookId, COUNT(*) FROM question GROUP BY bookId", null).use { c ->
            while (c.moveToNext()) questionCounts[c.getLong(0)] = c.getInt(1)
        }

        return listBooks().map { book ->
            val s = stat[book.id]
            val attempts = s?.get(0) ?: 0
            val correct = s?.get(1) ?: 0
            BookCard(
                book = book,
                groupCount = groupCounts[book.id] ?: 0,
                questionCount = questionCounts[book.id] ?: 0,
                answered = s?.get(2) ?: 0,
                accuracy = if (attempts == 0) 0.0 else correct.toDouble() / attempts
            )
        }
    }

    // ---------------- 组 ----------------

    fun listGroups(bookId: Long): List<Group> {
        val list = ArrayList<Group>()
        Db.db.rawQuery(
            "SELECT id, bookId, name, ord FROM qgroup WHERE bookId=? ORDER BY ord ASC, id ASC",
            arrayOf(bookId.toString())
        ).use { c ->
            while (c.moveToNext()) list.add(Group(c.getLong(0), c.getLong(1), c.getString(2), c.getInt(3)))
        }
        return list
    }

    fun getGroup(id: Long): Group? {
        Db.db.rawQuery("SELECT id, bookId, name, ord FROM qgroup WHERE id=?", arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) Group(c.getLong(0), c.getLong(1), c.getString(2), c.getInt(3)) else null
        }
    }

    fun addGroup(bookId: Long, name: String): Long {
        val n = name.trim()
        require(n.isNotEmpty()) { "组名不能为空" }
        val maxOrd = Db.db.rawQuery(
            "SELECT COALESCE(MAX(ord), -1) FROM qgroup WHERE bookId=?", arrayOf(bookId.toString())
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
        return Db.db.insert("qgroup", null, ContentValues().apply {
            put("bookId", bookId)
            put("name", n)
            put("ord", maxOrd + 1)
        })
    }

    fun renameGroup(id: Long, name: String) {        val n = name.trim()
        require(n.isNotEmpty()) { "组名不能为空" }
        Db.db.update("qgroup", ContentValues().apply { put("name", n) }, "id=?", arrayOf(id.toString()))
    }

    fun deleteGroup(id: Long) {
        Db.tx { db ->
            val args = arrayOf(id.toString())
            db.delete("attempt", "groupId=?", args)
            db.execSQL("DELETE FROM wrong WHERE questionId IN (SELECT id FROM question WHERE groupId=?)", args)
            db.delete("question", "groupId=?", args)
            db.delete("qgroup", "id=?", args)
        }
    }

    // ---------------- 题目 ----------------

    fun listQuestions(groupId: Long): List<Question> {
        val list = ArrayList<Question>()
        Db.db.rawQuery(
            "SELECT * FROM question WHERE groupId=? ORDER BY ord ASC, id ASC",
            arrayOf(groupId.toString())
        ).use { c ->
            while (c.moveToNext()) list.add(readQuestion(c))
        }
        return list
    }

    fun listQuestionsByBook(bookId: Long): List<Question> {
        val list = ArrayList<Question>()
        Db.db.rawQuery(
            "SELECT * FROM question WHERE bookId=? ORDER BY groupId ASC, ord ASC, id ASC",
            arrayOf(bookId.toString())
        ).use { c ->
            while (c.moveToNext()) list.add(readQuestion(c))
        }
        return list
    }

    fun getQuestion(id: Long): Question? {
        Db.db.rawQuery("SELECT * FROM question WHERE id=?", arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) readQuestion(c) else null
        }
    }

    fun updateQuestion(
        id: Long,
        stem: String,
        options: List<String>,
        answer: Int,
        analysis: String,
        imagePath: String = "",
        optionImages: List<String> = emptyList()
    ) {
        val opts = options.map { it.trim() }.filter { it.isNotEmpty() }
        require(stem.trim().isNotEmpty()) { "题干不能为空" }
        require(opts.size >= 2) { "选项至少 2 个" }
        require(answer in opts.indices) { "正确答案缺失或越界" }
        val values = ContentValues().apply {
            put("stem", stem.trim())
            put("options", JSONArray(opts).toString())
            put("answer", answer)
            put("analysis", analysis)
            put("status", Question.STATUS_NORMAL)
            put("optionsIncomplete", 0)
            put("imagePath", imagePath)
            put("optionImages", JSONArray(optionImages).toString())
        }
        Db.db.update("question", values, "id=?", arrayOf(id.toString()))
    }

    fun setAnalysis(questionId: Long, analysis: String) {
        Db.db.update(
            "question",
            ContentValues().apply { put("analysis", analysis) },
            "id=?",
            arrayOf(questionId.toString())
        )
    }

    fun deleteQuestion(id: Long) {        Db.tx { db ->
            val args = arrayOf(id.toString())
            db.delete("attempt", "questionId=?", args)
            db.delete("wrong", "questionId=?", args)
            db.delete("question", "id=?", args)
        }
    }

    fun listNeedsFix(bookId: Long): List<Question> = listQuestionsByBook(bookId).filter { it.needsFix }

    /** 缺答案的题（answer 越界或 -1）。 */
    fun listMissingAnswers(bookId: Long): List<Question> =
        listQuestionsByBook(bookId).filter { it.answer < 0 || it.answer >= it.options.size }

    /** 补一个答案：写回 answer 并刷新状态。 */
    fun fillAnswer(questionId: Long, answer: Int) {
        val q = getQuestion(questionId) ?: return
        writeAnswer(Db.db, q, answer)
    }

    /**
     * 写入一道题的答案。
     * 选项文本被 OCR 漏掉时（常见：只有 A/B/C），答案落在 D 上就补一个占位选项，
     * 这样题目至少能作答；选项文本之后可以在编辑页补。
     */
    private fun writeAnswer(db: android.database.sqlite.SQLiteDatabase, q: Question, ans: Int): Boolean {
        var opts = q.options
        var incomplete = q.optionsIncomplete
        if (ans in 0..7 && ans >= opts.size) {
            opts = (0..ans).map { ('A' + it).toString() }
            incomplete = true
        }
        if (opts.size < 2 || ans !in opts.indices) return false
        db.update(
            "question",
            ContentValues().apply {
                put("options", JSONArray(opts).toString())
                put("optionsIncomplete", if (incomplete) 1 else 0)
                put("answer", ans)
                put("status", Question.STATUS_NORMAL)
            },
            "id=?",
            arrayOf(q.id.toString())
        )
        return true
    }

    /** 给某题追加一张「选项截图」，用于选项文本被 OCR 漏掉的题。 */
    fun appendOptionImage(questionId: Long, path: String) {
        val q = getQuestion(questionId) ?: return
        val list = q.optionImages + path
        Db.db.update(
            "question",
            ContentValues().apply { put("optionImages", JSONArray(list).toString()) },
            "id=?",
            arrayOf(questionId.toString())
        )
    }

    /** 按顺序把一串答案写到「缺答案的题」上（从第 1 道缺答案的题开始）。 */
    fun fillAnswersSequential(bookId: Long, letters: String): Int {
        val targets = listMissingAnswers(bookId)
        val chars = letters.uppercase().filter { it in 'A'..'H' }
        var applied = 0
        Db.tx { db ->
            for ((i, ch) in chars.withIndex()) {
                val q = targets.getOrNull(i) ?: break
                if (writeAnswer(db, q, ch - 'A')) applied++
            }
        }
        return applied
    }

    /** 按「题号 → 选项」映射补答案。 */
    fun fillAnswersByNumber(bookId: Long, map: Map<Int, Int>): Int {
        val all = listQuestionsByBook(bookId)
        var applied = 0
        Db.tx { db ->
            for ((num, ans) in map) {
                val q = all.getOrNull(num - 1) ?: continue
                if (writeAnswer(db, q, ans)) applied++
            }
        }
        return applied
    }

    // ---------------- 导入 ----------------

    /** 单事务写入整本题库（600 题级别必须走这里）。 */
    fun importParsedBook(parsed: ParsedBook, categoryId: Long, kind: String = "practice"): ImportResult {
        var total = 0
        var needsFix = 0
        var groupCount = 0
        val bookId = Db.tx { db ->
            val bookValues = ContentValues().apply {
                put("title", parsed.title.trim().ifEmpty { "未命名题库" })
                put("categoryId", categoryId)
                put("createdAt", System.currentTimeMillis())
                put("sourcePages", parsed.sourcePages)
                put("kind", kind)
            }
            val bid = db.insert("book", null, bookValues)
            val now = System.currentTimeMillis()
            for ((gi, g) in parsed.groups.withIndex()) {
                val gid = db.insert("qgroup", null, ContentValues().apply {
                    put("bookId", bid)
                    put("name", g.name.ifBlank { "第 ${gi + 1} 组" })
                    put("ord", gi)
                })
                groupCount++
                for ((qi, q) in g.questions.withIndex()) {
                    val opts = q.options.map { it.trim() }.filter { it.isNotEmpty() }
                    val answer = q.answer
                    val status = if (opts.size >= 2 && answer in opts.indices) {
                        Question.STATUS_NORMAL
                    } else {
                        Question.STATUS_NEEDS_FIX
                    }
                    if (status == Question.STATUS_NEEDS_FIX) needsFix++
                    db.insert("question", null, ContentValues().apply {
                        put("groupId", gid)
                        put("bookId", bid)
                        put("stem", q.stem.trim())
                        put("options", JSONArray(opts).toString())
                        put("answer", answer)
                        put("analysis", q.analysis)
                        put("status", status)
                        put("optionsIncomplete", if (q.optionsIncomplete) 1 else 0)
                        put("ord", qi)
                        put("imagePath", q.imagePath)
                        put("sharedImagePath", q.sharedImages.firstOrNull() ?: "")
                        put("sharedImages", JSONArray(q.sharedImages).toString())
                        put("material", q.material)
                        put("optionImages", JSONArray(q.optionImages).toString())
                    })
                    total++
                }
            }
            bid
        }
        return ImportResult(bookId, total, groupCount, needsFix)
    }

    // ---------------- 练习 / 作答 ----------------

    fun createSession(
        bookId: Long,
        groupId: Long,
        mode: String,
        batchN: Int,
        questionIds: List<Long> = emptyList(),
        durationMin: Int = 0
    ): Long {
        val values = ContentValues().apply {
            put("bookId", bookId)
            put("groupId", groupId)
            put("mode", mode)
            put("batchN", batchN)
            put("startedAt", System.currentTimeMillis())
            put("finishedAt", 0)
            put("questionIds", questionIds.joinToString(","))
            put("durationMin", durationMin)
        }
        return Db.db.insert("session", null, values)
    }

    /** 按 session 还原题目列表：指定题目优先，其次组，其次整本书。 */
    fun questionsOfSession(session: Session): List<Question> = when {
        session.questionIds.isNotEmpty() -> getQuestionsByIds(session.questionIds)
        session.groupId > 0 -> listQuestions(session.groupId)
        else -> listQuestionsByBook(session.bookId)
    }

    fun getQuestionsByIds(ids: List<Long>): List<Question> {
        if (ids.isEmpty()) return emptyList()
        val marks = ids.joinToString(",") { "?" }
        val args = ids.map { it.toString() }.toTypedArray()
        val byId = HashMap<Long, Question>()
        Db.db.rawQuery("SELECT * FROM question WHERE id IN ($marks)", args).use { c ->
            while (c.moveToNext()) {
                val q = readQuestion(c)
                byId[q.id] = q
            }
        }
        // 保持传入顺序
        return ids.mapNotNull { byId[it] }
    }

    fun getSession(id: Long): Session? {
        Db.db.rawQuery("SELECT * FROM session WHERE id=?", arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) readSession(c) else null
        }
    }

    fun latestUnfinishedSession(): Session? {
        Db.db.rawQuery(
            "SELECT * FROM session WHERE finishedAt=0 ORDER BY startedAt DESC LIMIT 1", null
        ).use { c -> return if (c.moveToFirst()) readSession(c) else null }
    }

    fun finishSession(id: Long) {
        val values = ContentValues().apply { put("finishedAt", System.currentTimeMillis()) }
        Db.db.update("session", values, "id=?", arrayOf(id.toString()))
    }

    fun deleteSession(id: Long) {
        Db.tx { db ->
            val args = arrayOf(id.toString())
            db.delete("attempt", "sessionId=?", args)
            db.delete("session", "id=?", args)
        }
    }

    fun sessionAttempts(sessionId: Long): List<Attempt> {
        val list = ArrayList<Attempt>()
        Db.db.rawQuery("SELECT * FROM attempt WHERE sessionId=? ORDER BY id ASC", arrayOf(sessionId.toString())).use { c ->
            while (c.moveToNext()) list.add(readAttempt(c))
        }
        return list
    }

    fun attemptsOfQuestion(questionId: Long): List<Attempt> {
        val list = ArrayList<Attempt>()
        Db.db.rawQuery(
            "SELECT * FROM attempt WHERE questionId=? ORDER BY at DESC", arrayOf(questionId.toString())
        ).use { c ->
            while (c.moveToNext()) list.add(readAttempt(c))
        }
        return list
    }

    fun allAttempts(): List<Attempt> {
        val list = ArrayList<Attempt>()
        Db.db.rawQuery("SELECT * FROM attempt ORDER BY at ASC", null).use { c ->
            while (c.moveToNext()) list.add(readAttempt(c))
        }
        return list
    }

    fun attemptsOfBook(bookId: Long): List<Attempt> {
        val list = ArrayList<Attempt>()
        Db.db.rawQuery("SELECT * FROM attempt WHERE bookId=? ORDER BY at ASC", arrayOf(bookId.toString())).use { c ->
            while (c.moveToNext()) list.add(readAttempt(c))
        }
        return list
    }

    /**
     * 原子作答：写 attempt + 演进 wrong，必须在同一事务里。
     * @return 是否答对
     */
    fun recordAnswer(session: Session, question: Question, selected: Int, elapsedMs: Long): Boolean {
        val correct = Rules.judgeSingle(selected, question.answer)
        val now = System.currentTimeMillis()
        val exitThreshold = exitN
        Db.tx { db ->
            db.insert("attempt", null, ContentValues().apply {
                put("sessionId", session.id)
                put("questionId", question.id)
                put("bookId", session.bookId)
                put("groupId", question.groupId)
                put("sel", selected)
                put("correct", if (correct) 1 else 0)
                put("ms", elapsedMs.coerceAtLeast(0))
                put("at", now)
            })

            var existing: Wrong? = null
            db.rawQuery("SELECT * FROM wrong WHERE questionId=?", arrayOf(question.id.toString())).use { c ->
                if (c.moveToFirst()) existing = readWrong(c)
            }
            val row = existing
            if (correct && row == null) return@tx
            val evolution = Rules.resolveWrong(row?.times ?: 0, row?.streak ?: 0, correct, exitThreshold)
            if (row == null) {
                db.insert("wrong", null, ContentValues().apply {
                    put("bookId", session.bookId)
                    put("questionId", question.id)
                    put("times", evolution.times)
                    put("lastWrongAt", if (correct) 0L else now)
                    put("lastAttemptAt", now)
                    put("note", "")
                    put("streak", evolution.streak)
                    put("state", evolution.state)
                })
            } else {
                db.update("wrong", ContentValues().apply {
                    put("times", evolution.times)
                    if (!correct) put("lastWrongAt", now)
                    put("lastAttemptAt", now)
                    put("streak", evolution.streak)
                    put("state", evolution.state)
                }, "id=?", arrayOf(row.id.toString()))
            }
        }
        return correct
    }

    // ---------------- 错题 ----------------

    data class WrongItem(val wrong: Wrong, val question: Question, val bookTitle: String)

    fun listWrong(bookId: Long? = null): List<WrongItem> {
        val where = StringBuilder("w.state<>'removed'")
        val args = ArrayList<String>()
        if (bookId != null && bookId > 0) {
            where.append(" AND w.bookId=?")
            args.add(bookId.toString())
        }
        val sql = """
            SELECT w.id AS wid, w.bookId AS wbook, w.questionId AS wqid, w.times, w.lastWrongAt,
                   w.lastAttemptAt, w.note, w.streak, w.state,
                   q.id AS qid, q.groupId AS qgroup, q.stem, q.options, q.answer, q.analysis,
                   q.status, q.optionsIncomplete, q.ord, b.title AS btitle
            FROM wrong w
            JOIN question q ON q.id = w.questionId
            JOIN book b ON b.id = w.bookId
            WHERE $where
            ORDER BY w.lastAttemptAt DESC
        """.trimIndent()
        val list = ArrayList<WrongItem>()
        Db.db.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                val wrong = Wrong(
                    id = c.getLong(0),
                    bookId = c.getLong(1),
                    questionId = c.getLong(2),
                    times = c.getInt(3),
                    lastWrongAt = c.getLong(4),
                    lastAttemptAt = c.getLong(5),
                    note = c.getString(6) ?: "",
                    streak = c.getInt(7),
                    state = c.getString(8) ?: Wrong.STATE_OPEN
                )
                val question = Question(
                    id = c.getLong(9),
                    groupId = c.getLong(10),
                    bookId = c.getLong(1),
                    stem = c.getString(11),
                    options = parseOptions(c.getString(12)),
                    answer = c.getInt(13),
                    analysis = c.getString(14) ?: "",
                    status = c.getString(15) ?: Question.STATUS_NORMAL,
                    optionsIncomplete = c.getInt(16) == 1,
                    ord = c.getInt(17)
                )
                list.add(WrongItem(wrong, question, c.getString(18)))
            }
        }
        return list
    }

    fun wrongOf(questionId: Long): Wrong? {
        Db.db.rawQuery("SELECT * FROM wrong WHERE questionId=?", arrayOf(questionId.toString())).use { c ->
            return if (c.moveToFirst()) readWrong(c) else null
        }
    }

    fun wrongCount(): Int = scalarInt("SELECT COUNT(*) FROM wrong WHERE state<>'removed'", null)

    fun setWrongNote(id: Long, note: String) {
        Db.db.update("wrong", ContentValues().apply { put("note", note) }, "id=?", arrayOf(id.toString()))
    }

    fun removeWrong(id: Long) {
        Db.db.update(
            "wrong",
            ContentValues().apply { put("state", Wrong.STATE_REMOVED) },
            "id=?",
            arrayOf(id.toString())
        )
    }

    fun removeWrongOfQuestion(questionId: Long) {
        val w = wrongOf(questionId) ?: return
        removeWrong(w.id)
    }

    // ---------------- 工具 ----------------

    fun bookTitle(bookId: Long): String {
        Db.db.rawQuery("SELECT title FROM book WHERE id=?", arrayOf(bookId.toString())).use { c ->
            return if (c.moveToFirst()) c.getString(0) else "未知题库"
        }
    }

    private fun scalarInt(sql: String, arg: Long?): Int {
        val args = if (arg != null) arrayOf(arg.toString()) else null
        Db.db.rawQuery(sql, args).use { c -> return if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    private fun parseOptions(json: String?): List<String> {
        if (json.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { arr.optString(it, "") }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun readBook(c: Cursor) = Book(
        id = c.getLong(0),
        title = c.getString(1),
        author = c.getString(2) ?: "",
        categoryId = c.getLong(3),
        color = c.getString(4) ?: "#6D4AFF",
        createdAt = c.getLong(5),
        sourcePages = c.getInt(6),
        kind = c.getString(7) ?: "practice"
    )

    private fun readQuestion(c: Cursor) = Question(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        groupId = c.getLong(c.getColumnIndexOrThrow("groupId")),
        bookId = c.getLong(c.getColumnIndexOrThrow("bookId")),
        stem = c.getString(c.getColumnIndexOrThrow("stem")),
        options = parseOptions(c.getString(c.getColumnIndexOrThrow("options"))),
        answer = c.getInt(c.getColumnIndexOrThrow("answer")),
        analysis = c.getString(c.getColumnIndexOrThrow("analysis")) ?: "",
        status = c.getString(c.getColumnIndexOrThrow("status")) ?: Question.STATUS_NORMAL,
        optionsIncomplete = c.getInt(c.getColumnIndexOrThrow("optionsIncomplete")) == 1,
        ord = c.getInt(c.getColumnIndexOrThrow("ord")),
        imagePath = c.getString(c.getColumnIndexOrThrow("imagePath")) ?: "",
        sharedImages = parseOptions(c.getString(c.getColumnIndexOrThrow("sharedImages"))).ifEmpty {
            // 老库（v4）只有单张 sharedImagePath
            val legacy = c.getString(c.getColumnIndexOrThrow("sharedImagePath")) ?: ""
            if (legacy.isBlank()) emptyList() else listOf(legacy)
        },
        optionImages = parseOptions(c.getString(c.getColumnIndexOrThrow("optionImages"))),
        material = c.getString(c.getColumnIndexOrThrow("material")) ?: ""
    )

    private fun readSession(c: Cursor) = Session(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        bookId = c.getLong(c.getColumnIndexOrThrow("bookId")),
        groupId = c.getLong(c.getColumnIndexOrThrow("groupId")),
        mode = c.getString(c.getColumnIndexOrThrow("mode")),
        batchN = c.getInt(c.getColumnIndexOrThrow("batchN")),
        startedAt = c.getLong(c.getColumnIndexOrThrow("startedAt")),
        finishedAt = c.getLong(c.getColumnIndexOrThrow("finishedAt")),
        questionIds = (c.getString(c.getColumnIndexOrThrow("questionIds")) ?: "")
            .split(",")
            .mapNotNull { it.trim().toLongOrNull() },
        lastIndex = c.getInt(c.getColumnIndexOrThrow("lastIndex")),
        durationMin = c.getInt(c.getColumnIndexOrThrow("durationMin")),
        revealed = (c.getString(c.getColumnIndexOrThrow("revealed")) ?: "")
            .split(",")
            .mapNotNull { it.trim().toLongOrNull() }
    )

    /** 保存「做到哪了」：当前题号 + 已揭示答案的题。 */
    fun saveSessionProgress(sessionId: Long, lastIndex: Int, revealed: Collection<Long>) {
        Db.db.update(
            "session",
            ContentValues().apply {
                put("lastIndex", lastIndex)
                put("revealed", revealed.joinToString(","))
            },
            "id=?",
            arrayOf(sessionId.toString())
        )
    }

    private fun readAttempt(c: Cursor) = Attempt(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        sessionId = c.getLong(c.getColumnIndexOrThrow("sessionId")),
        questionId = c.getLong(c.getColumnIndexOrThrow("questionId")),
        bookId = c.getLong(c.getColumnIndexOrThrow("bookId")),
        groupId = c.getLong(c.getColumnIndexOrThrow("groupId")),
        sel = c.getInt(c.getColumnIndexOrThrow("sel")),
        correct = c.getInt(c.getColumnIndexOrThrow("correct")) == 1,
        ms = c.getLong(c.getColumnIndexOrThrow("ms")),
        at = c.getLong(c.getColumnIndexOrThrow("at"))
    )

    private fun readWrong(c: Cursor) = Wrong(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        bookId = c.getLong(c.getColumnIndexOrThrow("bookId")),
        questionId = c.getLong(c.getColumnIndexOrThrow("questionId")),
        times = c.getInt(c.getColumnIndexOrThrow("times")),
        lastWrongAt = c.getLong(c.getColumnIndexOrThrow("lastWrongAt")),
        lastAttemptAt = c.getLong(c.getColumnIndexOrThrow("lastAttemptAt")),
        note = c.getString(c.getColumnIndexOrThrow("note")) ?: "",
        streak = c.getInt(c.getColumnIndexOrThrow("streak")),
        state = c.getString(c.getColumnIndexOrThrow("state")) ?: Wrong.STATE_OPEN
    )
}
