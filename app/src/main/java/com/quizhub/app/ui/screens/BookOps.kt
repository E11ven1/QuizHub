package com.quizhub.app.ui.screens

import android.content.Context
import com.quizhub.app.data.BankJson
import com.quizhub.app.data.Diagnostic
import com.quizhub.app.data.Model
import com.quizhub.app.ui.CategoryPicker
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Ui

/** 题库相关的公共操作：重命名、移动分类、导出、删除。 */
object BookOps {

    fun menu(ctx: Context, nav: Nav, bookId: Long, onChanged: () -> Unit) {
        val book = Model.getBook(bookId) ?: return
        Ui.sheetActions(
            ctx, book.title,
            listOf(
                "打开" to { nav.push(BookScreen(nav, book.id)) },
                "开始练习" to { nav.push(GroupsScreen(nav, book.id)) },
                "重命名" to {
                    Ui.input(ctx, "重命名题库", "题库名称", book.title) { name ->
                        if (name.isNotBlank()) {
                            Model.updateBook(book.id, title = name)
                            onChanged()
                        }
                    }
                },
                "移动分类" to { moveCategory(ctx, nav, book.id, onChanged) },
                "补答案（缺答案的题）" to { nav.push(AnswerFillerScreen(nav, book.id)) },
                "导出为题库文件" to { export(ctx, nav, book.id) },
                "导出诊断报告" to { exportDiagnostic(ctx, nav, book.id) },
                "删除题库" to {
                    Ui.confirm(
                        ctx, "删除题库",
                        "「${book.title}」的题目、作答与错题记录都会删除，且无法恢复。",
                        danger = true
                    ) {
                        Model.deleteBook(book.id)
                        Ui.toast(ctx, "已删除")
                        onChanged()
                    }
                }
            )
        )
    }

    /** 导出「导入诊断」：把这本书导入后的真实结构、缺项分布、问题清单写成 JSON。 */
    fun exportDiagnostic(ctx: Context, nav: Nav, bookId: Long) {
        val book = Model.getBook(bookId) ?: return
        val json = Diagnostic.build(ctx, bookId)
        val safeName = book.title.replace(Regex("""[\\/:*?"<>|]"""), "_")
        nav.host.createDocument("$safeName-诊断.json") { uri ->
            if (uri == null) return@createDocument
            try {
                nav.host.contentResolver.openOutputStream(uri)?.use {
                    it.write(json.toByteArray(Charsets.UTF_8))
                }
                Ui.toast(ctx, "诊断报告已导出")
            } catch (e: Exception) {
                Ui.toast(ctx, "导出失败：${e.message}")
            }
        }
    }

    fun moveCategory(ctx: Context, nav: Nav, bookId: Long, onChanged: () -> Unit) {
        val book = Model.getBook(bookId) ?: return
        CategoryPicker.pick(ctx, book.categoryId) { id ->
            Model.updateBook(bookId, categoryId = id)
            onChanged()
        }
    }

    fun export(ctx: Context, nav: Nav, bookId: Long) {
        val book = Model.getBook(bookId) ?: return
        val groups = Model.listGroups(bookId).map { g -> g to Model.listQuestions(g.id) }
        val json = BankJson.build(book, groups).toString(2)
        val safeName = book.title.replace(Regex("""[\\/:*?"<>|]"""), "_")
        nav.host.createDocument("$safeName.json") { uri ->
            if (uri == null) return@createDocument
            try {
                nav.host.contentResolver.openOutputStream(uri)?.use {
                    it.write(json.toByteArray(Charsets.UTF_8))
                }
                Ui.toast(ctx, "已导出题库文件")
            } catch (e: Exception) {
                Ui.toast(ctx, "导出失败：${e.message}")
            }
        }
    }
}
