package com.quizhub.app.data

import android.content.Context

/** 内置示例题库（assets/seed_bank.json，言语理解与表达 600 题）。 */
object Seed {

    const val ASSET = "seed_bank.json"

    fun load(ctx: Context): ParsedBook {
        val text = ctx.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return BankJson.parse(text)
    }

    /** 内置题库是否已经导入过（按书名判断）。 */
    fun alreadyImported(): Boolean = Model.listBooks().any { it.title.contains("言语理解与表达") }
}
