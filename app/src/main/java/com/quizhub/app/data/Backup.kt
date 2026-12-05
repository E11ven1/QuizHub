package com.quizhub.app.data

import android.content.ContentValues
import org.json.JSONArray
import org.json.JSONObject

/**
 * 备份导出 / 恢复：整库 JSON 快照。
 *
 * 导入是「覆盖式恢复」：先清空所有表，再按原 id 写回，保证外键关系不变。
 */
object Backup {

    private const val SCHEMA_VERSION = 1

    fun exportJson(): String {
        val root = JSONObject()
        root.put("app", "QuizHub")
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        root.put("categories", categories())
        root.put("books", books())
        root.put("groups", groups())
        root.put("questions", questions())
        root.put("sessions", sessions())
        root.put("attempts", attempts())
        root.put("wrongs", wrongs())

        val settings = JSONObject()
        for ((k, v) in Model.allSettings()) settings.put(k, v)
        root.put("settings", settings)

        return root.toString()
    }

    /** @return 恢复的书本数量 */
    fun importJson(text: String): Int {
        val root = JSONObject(text.trim().removePrefix("\uFEFF"))
        val booksArr = root.optJSONArray("books") ?: JSONArray()
        Db.tx { db ->
            db.delete("category", null, null)
            db.delete("book", null, null)
            db.delete("qgroup", null, null)
            db.delete("question", null, null)
            db.delete("session", null, null)
            db.delete("attempt", null, null)
            db.delete("wrong", null, null)
            db.delete("setting", null, null)

            insertAll(db, "category", root.optJSONArray("categories"), listOf("id", "name", "sort"))
            insertAll(
                db, "book", root.optJSONArray("books"),
                listOf("id", "title", "author", "categoryId", "color", "createdAt", "sourcePages")
            )
            insertAll(db, "qgroup", root.optJSONArray("groups"), listOf("id", "bookId", "name", "ord"))
            insertAll(
                db, "question", root.optJSONArray("questions"),
                listOf(
                    "id", "groupId", "bookId", "stem", "options", "answer",
                    "analysis", "status", "optionsIncomplete", "ord"
                )
            )
            insertAll(
                db, "session", root.optJSONArray("sessions"),
                listOf("id", "bookId", "groupId", "mode", "batchN", "startedAt", "finishedAt", "questionIds")
            )
            insertAll(
                db, "attempt", root.optJSONArray("attempts"),
                listOf("id", "sessionId", "questionId", "bookId", "groupId", "sel", "correct", "ms", "at")
            )
            insertAll(
                db, "wrong", root.optJSONArray("wrongs"),
                listOf(
                    "id", "bookId", "questionId", "times", "lastWrongAt",
                    "lastAttemptAt", "note", "streak", "state"
                )
            )
            root.optJSONObject("settings")?.let { settings ->
                val keys = settings.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    db.insert("setting", null, ContentValues().apply {
                        put("key", k)
                        put("value", settings.optString(k))
                    })
                }
            }
        }
        return booksArr.length()
    }

    private fun insertAll(
        db: android.database.sqlite.SQLiteDatabase,
        table: String,
        arr: JSONArray?,
        columns: List<String>
    ) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val values = ContentValues()
            for (col in columns) {
                if (!o.has(col)) continue
                when (val v = o.get(col)) {
                    is Int -> values.put(col, v)
                    is Long -> values.put(col, v)
                    is Boolean -> values.put(col, if (v) 1 else 0)
                    else -> values.put(col, v.toString())
                }
            }
            db.insert(table, null, values)
        }
    }

    private fun categories(): JSONArray {
        val arr = JSONArray()
        for (c in Model.listCategories()) {
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("name", c.name)
                put("sort", c.id)
            })
        }
        return arr
    }

    private fun books(): JSONArray {
        val arr = JSONArray()
        for (b in Model.listBooks()) {
            arr.put(JSONObject().apply {
                put("id", b.id)
                put("title", b.title)
                put("author", b.author)
                put("categoryId", b.categoryId)
                put("color", b.color)
                put("createdAt", b.createdAt)
                put("sourcePages", b.sourcePages)
            })
        }
        return arr
    }

    private fun groups(): JSONArray {
        val arr = JSONArray()
        for (b in Model.listBooks()) {
            for (g in Model.listGroups(b.id)) {
                arr.put(JSONObject().apply {
                    put("id", g.id)
                    put("bookId", g.bookId)
                    put("name", g.name)
                    put("ord", g.ord)
                })
            }
        }
        return arr
    }

    private fun questions(): JSONArray {
        val arr = JSONArray()
        for (b in Model.listBooks()) {
            for (q in Model.listQuestionsByBook(b.id)) {
                arr.put(JSONObject().apply {
                    put("id", q.id)
                    put("groupId", q.groupId)
                    put("bookId", q.bookId)
                    put("stem", q.stem)
                    put("options", JSONArray(q.options))
                    put("answer", q.answer)
                    put("analysis", q.analysis)
                    put("status", q.status)
                    put("optionsIncomplete", if (q.optionsIncomplete) 1 else 0)
                    put("ord", q.ord)
                })
            }
        }
        return arr
    }

    private fun sessions(): JSONArray {
        val arr = JSONArray()
        Db.db.rawQuery("SELECT * FROM session ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                arr.put(JSONObject().apply {
                    put("id", c.getLong(c.getColumnIndexOrThrow("id")))
                    put("bookId", c.getLong(c.getColumnIndexOrThrow("bookId")))
                    put("groupId", c.getLong(c.getColumnIndexOrThrow("groupId")))
                    put("mode", c.getString(c.getColumnIndexOrThrow("mode")))
                    put("batchN", c.getInt(c.getColumnIndexOrThrow("batchN")))
                    put("startedAt", c.getLong(c.getColumnIndexOrThrow("startedAt")))
                    put("finishedAt", c.getLong(c.getColumnIndexOrThrow("finishedAt")))
                    put("questionIds", c.getString(c.getColumnIndexOrThrow("questionIds")) ?: "")
                })
            }
        }
        return arr
    }

    private fun attempts(): JSONArray {
        val arr = JSONArray()
        Db.db.rawQuery("SELECT * FROM attempt ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                arr.put(JSONObject().apply {
                    put("id", c.getLong(c.getColumnIndexOrThrow("id")))
                    put("sessionId", c.getLong(c.getColumnIndexOrThrow("sessionId")))
                    put("questionId", c.getLong(c.getColumnIndexOrThrow("questionId")))
                    put("bookId", c.getLong(c.getColumnIndexOrThrow("bookId")))
                    put("groupId", c.getLong(c.getColumnIndexOrThrow("groupId")))
                    put("sel", c.getInt(c.getColumnIndexOrThrow("sel")))
                    put("correct", c.getInt(c.getColumnIndexOrThrow("correct")))
                    put("ms", c.getLong(c.getColumnIndexOrThrow("ms")))
                    put("at", c.getLong(c.getColumnIndexOrThrow("at")))
                })
            }
        }
        return arr
    }

    private fun wrongs(): JSONArray {
        val arr = JSONArray()
        Db.db.rawQuery("SELECT * FROM wrong ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                arr.put(JSONObject().apply {
                    put("id", c.getLong(c.getColumnIndexOrThrow("id")))
                    put("bookId", c.getLong(c.getColumnIndexOrThrow("bookId")))
                    put("questionId", c.getLong(c.getColumnIndexOrThrow("questionId")))
                    put("times", c.getInt(c.getColumnIndexOrThrow("times")))
                    put("lastWrongAt", c.getLong(c.getColumnIndexOrThrow("lastWrongAt")))
                    put("lastAttemptAt", c.getLong(c.getColumnIndexOrThrow("lastAttemptAt")))
                    put("note", c.getString(c.getColumnIndexOrThrow("note")) ?: "")
                    put("streak", c.getInt(c.getColumnIndexOrThrow("streak")))
                    put("state", c.getString(c.getColumnIndexOrThrow("state")))
                })
            }
        }
        return arr
    }
}
