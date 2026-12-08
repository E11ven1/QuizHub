package com.quizhub.app.data

import android.content.ContentValues
import android.database.Cursor
import org.json.JSONArray
import org.json.JSONObject

/**
 * 全量备份导出 / 恢复。
 *
 * 设计：**按表整体导出**（PRAGMA 列名 + 逐行取值），不再手写列清单——
 * 这样以后加字段（配图、二级分类、会话进度…）不会漏。
 *
 * 导出内容：分类、题库、分组、题目（含图片路径）、练习会话、作答记录、错题本、设置。
 * 导入是「覆盖式恢复」：先清空，再按原 id 写回，外键关系不变。
 */
object Backup {

    private const val SCHEMA_VERSION = 2

    /** 依赖顺序（导入时正序插入、倒序清空） */
    private val TABLES = listOf(
        "category", "book", "qgroup", "question", "session", "attempt", "wrong", "setting"
    )

    class Result(val books: Int, val questions: Int, val attempts: Int, val wrongs: Int) {
        override fun toString(): String = "$books 本题库 / $questions 题 / $attempts 条作答 / $wrongs 道错题"
    }

    fun exportJson(): String {
        val root = JSONObject()
        root.put("app", "QuizHub")
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        val tables = JSONObject()
        for (t in TABLES) tables.put(t, dumpTable(t))
        root.put("tables", tables)

        // 兼容旧版读取逻辑（老备份字段），同时保留一份摘要便于人看
        root.put("summary", JSONObject().apply {
            put("books", dumpTable("book").length())
            put("questions", dumpTable("question").length())
            put("attempts", dumpTable("attempt").length())
            put("wrongs", dumpTable("wrong").length())
        })
        return root.toString()
    }

    /** 合并导入：保留现有数据，按同名/同题去重后并入。 */
    fun mergeJson(text: String): BackupMerge.Result {
        val root = JSONObject(text.trim().removePrefix("\uFEFF"))
        require(root.optString("app") == "QuizHub") { "不是 QuizHub 的备份文件" }
        val tables = root.optJSONObject("tables")
            ?: throw IllegalStateException("旧版备份不支持合并导入，请用「覆盖导入」")
        return BackupMerge.import(tables)
    }

    fun importJson(text: String): Result {
        val root = JSONObject(text.trim().removePrefix("\uFEFF"))
        require(root.optString("app") == "QuizHub") { "不是 QuizHub 的备份文件" }
        val tables = root.optJSONArray("tables") == null && root.optJSONObject("tables") == null
        val tableObj = if (!tables) root.optJSONObject("tables") else null
        val legacy = tableObj == null

        var books = 0
        var questions = 0
        var attempts = 0
        var wrongs = 0

        Db.tx { db ->
            for (t in TABLES.reversed()) db.delete(t, null, null)

            if (legacy) {
                // 旧备份：字段名对应原表
                insertRows(db, "category", root.optJSONArray("categories"))
                insertRows(db, "book", root.optJSONArray("books"))
                insertRows(db, "qgroup", root.optJSONArray("groups"))
                insertRows(db, "question", root.optJSONArray("questions"))
                insertRows(db, "session", root.optJSONArray("sessions"))
                insertRows(db, "attempt", root.optJSONArray("attempts"))
                insertRows(db, "wrong", root.optJSONArray("wrongs"))
                root.optJSONObject("settings")?.let { s ->
                    val keys = s.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        db.insert("setting", null, ContentValues().apply {
                            put("key", k)
                            put("value", s.optString(k))
                        })
                    }
                }
            } else {
                for (t in TABLES) insertRows(db, t, tableObj?.optJSONArray(t))
            }

            books = count(db, "book")
            questions = count(db, "question")
            attempts = count(db, "attempt")
            wrongs = count(db, "wrong")
        }
        return Result(books, questions, attempts, wrongs)
    }

    private fun dumpTable(table: String): JSONArray {
        val arr = JSONArray()
        Db.db.rawQuery("SELECT * FROM $table", null).use { c ->
            val cols = c.columnNames
            while (c.moveToNext()) {
                val o = JSONObject()
                for ((i, col) in cols.withIndex()) {
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_INTEGER -> o.put(col, c.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> o.put(col, c.getDouble(i))
                        Cursor.FIELD_TYPE_NULL -> o.put(col, JSONObject.NULL)
                        else -> o.put(col, c.getString(i) ?: "")
                    }
                }
                arr.put(o)
            }
        }
        return arr
    }

    private fun insertRows(db: android.database.sqlite.SQLiteDatabase, table: String, arr: JSONArray?) {
        if (arr == null || arr.length() == 0) return
        val valid = tableColumns(db, table)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val values = ContentValues()
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (valid.isNotEmpty() && !valid.contains(k)) continue // 旧备份多出来的列丢掉
                when (val v = o.get(k)) {
                    is Int -> values.put(k, v)
                    is Long -> values.put(k, v)
                    is Double -> values.put(k, v)
                    is Boolean -> values.put(k, if (v) 1 else 0)
                    JSONObject.NULL -> values.putNull(k)
                    else -> values.put(k, v.toString())
                }
            }
            if (values.size() > 0) db.insertOrThrow(table, null, values)
        }
    }

    private fun tableColumns(db: android.database.sqlite.SQLiteDatabase, table: String): Set<String> {
        val set = HashSet<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            while (c.moveToNext()) set.add(c.getString(c.getColumnIndexOrThrow("name")))
        }
        return set
    }

    private fun count(db: android.database.sqlite.SQLiteDatabase, table: String): Int {
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }
}
