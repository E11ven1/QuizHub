package com.quizhub.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * SQLite 封装：8 张表 + 事务助手。
 *
 * v2 新增：
 * - category.parentId      二级分类
 * - question.imagePath     题干配图（图形推理）
 * - question.optionImages  选项配图（JSON 数组）
 * - session.lastIndex      上次停留的题号
 * - session.revealed       已揭示答案的题 id（逗号分隔）
 */
object Db {

    const val NAME = "quiz.db"
    private const val VERSION = 6

    private var helper: Helper? = null

    fun init(context: Context) {
        if (helper == null) helper = Helper(context.applicationContext)
    }

    val db: SQLiteDatabase
        get() = requireNotNull(helper) { "Db.init 未调用" }.writableDatabase

    /** 单事务执行；异常会回滚。 */
    fun <T> tx(block: (SQLiteDatabase) -> T): T {
        val d = db
        d.beginTransaction()
        try {
            val result = block(d)
            d.setTransactionSuccessful()
            return result
        } finally {
            d.endTransaction()
        }
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE category (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    parentId INTEGER NOT NULL DEFAULT 0,
                    sort INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE book (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    title TEXT NOT NULL,
                    author TEXT NOT NULL DEFAULT '',
                    categoryId INTEGER NOT NULL DEFAULT 0,
                    color TEXT NOT NULL DEFAULT '#6D4AFF',
                    createdAt INTEGER NOT NULL DEFAULT 0,
                    sourcePages INTEGER NOT NULL DEFAULT 0,
                    kind TEXT NOT NULL DEFAULT 'practice'
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE qgroup (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    bookId INTEGER NOT NULL,
                    name TEXT NOT NULL,
                    ord INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE question (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    groupId INTEGER NOT NULL,
                    bookId INTEGER NOT NULL,
                    stem TEXT NOT NULL,
                    options TEXT NOT NULL,
                    answer INTEGER NOT NULL DEFAULT -1,
                    analysis TEXT NOT NULL DEFAULT '',
                    status TEXT NOT NULL DEFAULT 'normal',
                    optionsIncomplete INTEGER NOT NULL DEFAULT 0,
                    ord INTEGER NOT NULL DEFAULT 0,
                    imagePath TEXT NOT NULL DEFAULT '',
                    sharedImagePath TEXT NOT NULL DEFAULT '',
                    sharedImages TEXT NOT NULL DEFAULT '',
                    optionImages TEXT NOT NULL DEFAULT '',
                    material TEXT NOT NULL DEFAULT ''
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE session (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    bookId INTEGER NOT NULL,
                    groupId INTEGER NOT NULL DEFAULT 0,
                    mode TEXT NOT NULL DEFAULT 'instant',
                    batchN INTEGER NOT NULL DEFAULT 10,
                    startedAt INTEGER NOT NULL,
                    finishedAt INTEGER NOT NULL DEFAULT 0,
                    questionIds TEXT NOT NULL DEFAULT '',
                    lastIndex INTEGER NOT NULL DEFAULT 0,
                    revealed TEXT NOT NULL DEFAULT '',
                    durationMin INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE attempt (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    sessionId INTEGER NOT NULL,
                    questionId INTEGER NOT NULL,
                    bookId INTEGER NOT NULL,
                    groupId INTEGER NOT NULL DEFAULT 0,
                    sel INTEGER NOT NULL DEFAULT -1,
                    correct INTEGER NOT NULL DEFAULT 0,
                    ms INTEGER NOT NULL DEFAULT 0,
                    at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE wrong (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    bookId INTEGER NOT NULL,
                    questionId INTEGER NOT NULL UNIQUE,
                    times INTEGER NOT NULL DEFAULT 1,
                    lastWrongAt INTEGER NOT NULL DEFAULT 0,
                    lastAttemptAt INTEGER NOT NULL DEFAULT 0,
                    note TEXT NOT NULL DEFAULT '',
                    streak INTEGER NOT NULL DEFAULT 0,
                    state TEXT NOT NULL DEFAULT 'open'
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE setting (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX idx_group_book ON qgroup(bookId)")
            db.execSQL("CREATE INDEX idx_question_group ON question(groupId)")
            db.execSQL("CREATE INDEX idx_question_book ON question(bookId)")
            db.execSQL("CREATE INDEX idx_session_book ON session(bookId)")
            db.execSQL("CREATE INDEX idx_attempt_session ON attempt(sessionId)")
            db.execSQL("CREATE INDEX idx_attempt_question ON attempt(questionId)")
            db.execSQL("CREATE INDEX idx_attempt_at ON attempt(at)")
            db.execSQL("CREATE INDEX idx_wrong_book ON wrong(bookId)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE category ADD COLUMN parentId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE question ADD COLUMN imagePath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE question ADD COLUMN optionImages TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE session ADD COLUMN lastIndex INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE session ADD COLUMN revealed TEXT NOT NULL DEFAULT ''")
            }
            if (oldVersion < 4) {
                db.execSQL("ALTER TABLE question ADD COLUMN sharedImagePath TEXT NOT NULL DEFAULT ''")
            }
            if (oldVersion < 6) {
                // v6：材料题单独存正文，答题页可以「材料 / 题目」分栏独立滑动
                db.execSQL("ALTER TABLE question ADD COLUMN material TEXT NOT NULL DEFAULT ''")
            }
            if (oldVersion < 5) {
                // 一张材料图 → 一个材料可能有多张图（跨页 / 多图表），用 JSON 数组保存
                db.execSQL("ALTER TABLE question ADD COLUMN sharedImages TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE question SET sharedImages = '[\"' || sharedImagePath || '\"]' WHERE sharedImagePath != ''")
            }
            if (oldVersion < 3) {
                db.execSQL("ALTER TABLE book ADD COLUMN kind TEXT NOT NULL DEFAULT 'practice'")
                db.execSQL("ALTER TABLE session ADD COLUMN durationMin INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
