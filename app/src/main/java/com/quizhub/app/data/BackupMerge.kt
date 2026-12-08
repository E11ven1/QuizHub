package com.quizhub.app.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/**
 * 合并导入：保留当前数据，把备份里的内容按「同名/同题」去重后并进来。
 *
 * 去重规则：
 * - 分类：同名 + 同一上级 → 复用
 * - 题库：同名 → 复用（题目并进去）
 * - 分组：同一题库下同名 → 复用
 * - 题目：同一分组下题干相同 → 跳过
 * - 会话：总是新增（题目 id 重新映射）
 * - 作答：同一场次 + 同题 + 同一时间 → 跳过
 * - 错题：同题已存在 → 取次数较大者，保留原笔记
 * - 设置：只补缺失的键
 */
object BackupMerge {

    class Result(val newBooks: Int, val newQuestions: Int, val newAttempts: Int, val newWrongs: Int) {
        override fun toString(): String = "新增 $newBooks 本题库 / $newQuestions 题 / $newAttempts 条作答 / $newWrongs 道错题"
    }

    fun import(tableObj: JSONObject): Result {
        var newBooks = 0
        var newQuestions = 0
        var newAttempts = 0
        var newWrongs = 0

        Db.tx { db ->
            val catMap = HashMap<Long, Long>()
            val bookMap = HashMap<Long, Long>()
            val groupMap = HashMap<Long, Long>()
            val questionMap = HashMap<Long, Long>()
            val sessionMap = HashMap<Long, Long>()

            // ---- 分类 ----
            rows(tableObj, "category").forEach { o ->
                val old = o.optLong("id")
                val name = o.optString("name")
                val parentOld = o.optLong("parentId", 0L)
                val parent = parentOld.takeIf { it > 0 }?.let { catMap[it] ?: it } ?: 0L
                val existing = queryLong(
                    db, "SELECT id FROM category WHERE name=? AND parentId=?", arrayOf(name, parent.toString())
                )
                if (existing != null) catMap[old] = existing
                else {
                    val id = db.insert("category", null, ContentValues().apply {
                        put("name", name)
                        put("parentId", parent)
                        put("sort", o.optLong("sort", 0L))
                    })
                    catMap[old] = id
                }
            }

            // ---- 题库 ----
            rows(tableObj, "book").forEach { o ->
                val old = o.optLong("id")
                val title = o.optString("title")
                val existing = queryLong(db, "SELECT id FROM book WHERE title=?", arrayOf(title))
                if (existing != null) bookMap[old] = existing
                else {
                    val catOld = o.optLong("categoryId", 0L)
                    val cat = catOld.takeIf { it > 0 }?.let { catMap[it] ?: it } ?: 0L
                    val id = db.insert("book", null, ContentValues().apply {
                        put("title", title)
                        put("author", o.optString("author"))
                        put("categoryId", cat)
                        put("color", o.optString("color", "#6D4AFF"))
                        put("createdAt", o.optLong("createdAt", System.currentTimeMillis()))
                        put("sourcePages", o.optLong("sourcePages", 0L))
                        put("kind", o.optString("kind", "practice"))
                    })
                    bookMap[old] = id
                    newBooks++
                }
            }

            // ---- 分组 ----
            rows(tableObj, "qgroup").forEach { o ->
                val old = o.optLong("id")
                val bookOld = o.optLong("bookId")
                val book = bookMap[bookOld] ?: return@forEach
                val name = o.optString("name")
                val existing = queryLong(db, "SELECT id FROM qgroup WHERE bookId=? AND name=?", arrayOf(book.toString(), name))
                if (existing != null) groupMap[old] = existing
                else {
                    val id = db.insert("qgroup", null, ContentValues().apply {
                        put("bookId", book)
                        put("name", name)
                        put("ord", o.optLong("ord", 0L))
                    })
                    groupMap[old] = id
                }
            }

            // ---- 题目 ----
            rows(tableObj, "question").forEach { o ->
                val old = o.optLong("id")
                val groupOld = o.optLong("groupId")
                val group = groupMap[groupOld] ?: return@forEach
                val book = bookMap[o.optLong("bookId")] ?: return@forEach
                val stem = o.optString("stem")
                val existing = queryLong(
                    db, "SELECT id FROM question WHERE groupId=? AND stem=?", arrayOf(group.toString(), stem)
                )
                if (existing != null) questionMap[old] = existing
                else {
                    val id = db.insert("question", null, ContentValues().apply {
                        put("groupId", group)
                        put("bookId", book)
                        put("stem", stem)
                        put("options", o.optString("options", "[]"))
                        put("answer", o.optLong("answer", -1L))
                        put("analysis", o.optString("analysis"))
                        put("status", o.optString("status", "normal"))
                        put("optionsIncomplete", o.optLong("optionsIncomplete", 0L))
                        put("ord", o.optLong("ord", 0L))
                        put("imagePath", o.optString("imagePath"))
                        put("sharedImagePath", o.optString("sharedImagePath"))
                        put("sharedImages", o.optString("sharedImages"))
                        put("optionImages", o.optString("optionImages"))
                    })
                    questionMap[old] = id
                    newQuestions++
                }
            }

            // ---- 会话 ----
            rows(tableObj, "session").forEach { o ->
                val old = o.optLong("id")
                val book = bookMap[o.optLong("bookId")] ?: return@forEach
                val group = groupMap[o.optLong("groupId")] ?: 0L
                val ids = o.optString("questionIds")
                    .split(",").filter { it.isNotBlank() }
                    .mapNotNull { questionMap[it.trim().toLong()] }
                    .joinToString(",")
                val id = db.insert("session", null, ContentValues().apply {
                    put("bookId", book)
                    put("groupId", group)
                    put("mode", o.optString("mode", "instant"))
                    put("batchN", o.optLong("batchN", 10L))
                    put("startedAt", o.optLong("startedAt", System.currentTimeMillis()))
                    put("finishedAt", o.optLong("finishedAt", 0L))
                    put("questionIds", ids)
                    put("lastIndex", o.optLong("lastIndex", 0L))
                    put("revealed", o.optString("revealed"))
                    put("durationMin", o.optLong("durationMin", 0L))
                })
                sessionMap[old] = id
            }

            // ---- 作答 ----
            rows(tableObj, "attempt").forEach { o ->
                val session = sessionMap[o.optLong("sessionId")] ?: return@forEach
                val q = questionMap[o.optLong("questionId")] ?: return@forEach
                val at = o.optLong("at", 0L)
                if (queryLong(db, "SELECT id FROM attempt WHERE sessionId=? AND questionId=? AND at=?", arrayOf(session.toString(), q.toString(), at.toString())) != null) return@forEach
                val book = bookMap[o.optLong("bookId")] ?: 0L
                val group = groupMap[o.optLong("groupId")] ?: 0L
                db.insert("attempt", null, ContentValues().apply {
                    put("sessionId", session)
                    put("questionId", q)
                    put("bookId", book)
                    put("groupId", group)
                    put("sel", o.optLong("sel", -1L))
                    put("correct", o.optLong("correct", 0L))
                    put("ms", o.optLong("ms", 0L))
                    put("at", at)
                })
                newAttempts++
            }

            // ---- 错题 ----
            rows(tableObj, "wrong").forEach { o ->
                val q = questionMap[o.optLong("questionId")] ?: return@forEach
                val book = bookMap[o.optLong("bookId")] ?: 0L
                val existing = queryLong(db, "SELECT id FROM wrong WHERE questionId=?", arrayOf(q.toString()))
                if (existing != null) {
                    val times = o.optLong("times", 0L)
                    db.execSQL("UPDATE wrong SET times=MAX(times, ?) WHERE id=?", arrayOf<Any>(times, existing))
                } else {
                    db.insert("wrong", null, ContentValues().apply {
                        put("bookId", book)
                        put("questionId", q)
                        put("times", o.optLong("times", 1L))
                        put("lastWrongAt", o.optLong("lastWrongAt", 0L))
                        put("lastAttemptAt", o.optLong("lastAttemptAt", 0L))
                        put("note", o.optString("note"))
                        put("streak", o.optLong("streak", 0L))
                        put("state", o.optString("state", "active"))
                    })
                    newWrongs++
                }
            }

            // ---- 设置：只补缺失 ----
            rows(tableObj, "setting").forEach { o ->
                val k = o.optString("key")
                if (k.isBlank()) return@forEach
                if (queryLong(db, "SELECT rowid FROM setting WHERE key=?", arrayOf(k)) == null) {
                    db.insert("setting", null, ContentValues().apply {
                        put("key", k)
                        put("value", o.optString("value"))
                    })
                }
            }
        }
        return Result(newBooks, newQuestions, newAttempts, newWrongs)
    }

    private fun rows(obj: JSONObject, table: String): List<JSONObject> {
        val arr: JSONArray = obj.optJSONArray(table) ?: return emptyList()
        val out = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
        return out
    }

    private fun queryLong(db: SQLiteDatabase, sql: String, args: Array<String>): Long? {
        db.rawQuery(sql, args).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else null
        }
    }
}
