package com.quizhub.app.ui.screens

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.Model
import com.quizhub.app.data.Ocr
import com.quizhub.app.data.PdfBook
import com.quizhub.app.data.PdfOcr
import com.quizhub.app.data.Rules
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 补答案：PDF 没答案表、或答案表对不齐时在这里补。
 * 四种补法：
 * - 逐题点选项
 * - 把答案整段粘进来（`1.A 2.B` 或纯 `ABCDA…`）
 * - 从 PDF 识别答案（可以只传答案页那几页）
 * - 从图片识别答案（拍照/截图，可多张）
 */
class AnswerFillerScreen(nav: Nav, private val bookId: Long) : Screen(nav) {

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        val book = Model.getBook(bookId)
        root.addView(Ui.toolbar(ctx, "补答案 · ${book?.title ?: ""}", { nav.pop() }))

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val missing = Model.listMissingAnswers(bookId)
        val total = Model.questionCount(bookId)

        val card = Ui.card(ctx, 16)
        card.setCardBackgroundColor(C.primarySoft(ctx))
        card.strokeWidth = 0
        val cb = card.getChildAt(0) as LinearLayout
        cb.addView(Ui.text(ctx, "${missing.size} / $total 题缺答案", 17f, C.text(ctx), true))
        cb.addView(
            Ui.text(
                ctx,
                "答案可以是 PDF（只选答案那几页也行）或截图；识别后按题号对、没有题号就按顺序填。",
                12f, C.text2(ctx), false, 1.5f
            ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        )
        cb.addView(Ui.primaryButton(ctx, "从 PDF 识别答案…") { importPdf(ctx) })
        cb.addView(Ui.secondaryButton(ctx, "从图片识别答案…") { importImages(ctx) })
        cb.addView(Ui.secondaryButton(ctx, "批量粘贴答案…") { batch(ctx) })
        body.addView(card)

        if (missing.isEmpty()) {
            body.addView(
                Ui.emptyState(
                    ctx, R.drawable.ic_check, "答案都齐了",
                    "这本题库没有缺答案的题"
                )
            )
            return root
        }

        body.addView(Ui.sectionHeader(ctx, "待补题目", "${missing.size} 题"))
        for ((i, q) in missing.withIndex()) {
            body.addView(questionRow(ctx, i + 1, q.id, q.stem, q.options.size))
        }
        return root
    }

    // ---------- 从 PDF ----------

    private fun importPdf(ctx: Context) {
        nav.host.pickDocument(arrayOf("application/pdf")) { uri ->
            if (uri == null) return@pickDocument
            val file = try {
                copyToCache(ctx, uri, "pdf")
            } catch (e: Exception) {
                Ui.toast(ctx, "读取 PDF 失败")
                null
            } ?: return@pickDocument

            val dialog = Ui.progress(ctx, "正在识别答案…")
            Thread {
                val text = try {
                    PdfOcr.run(file, { _, _ -> }, { false }).pages.joinToString("\n")
                } catch (e: Exception) {
                    ""
                }
                nav.host.runOnUiThread {
                    dialog.dismiss()
                    if (text.isBlank()) {
                        Ui.toast(ctx, "没识别到文字")
                    } else {
                        previewAndApply(ctx, text)
                    }
                }
            }.start()
        }
    }

    // ---------- 从图片 ----------

    private fun importImages(ctx: Context) {
        nav.host.pickImageFiles { uris ->
            if (uris.isEmpty()) return@pickImageFiles
            val dialog = Ui.progress(ctx, "正在识别答案…")
            Thread {
                val sb = StringBuilder()
                for (uri in uris) {
                    val bitmap = try {
                        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    } catch (e: Exception) {
                        null
                    }
                    if (bitmap == null) continue
                    val latch = CountDownLatch(1)
                    var text = ""
                    Ocr.recognize(bitmap) { s ->
                        text = s
                        latch.countDown()
                    }
                    latch.await(30, TimeUnit.SECONDS)
                    sb.appendLine(text)
                }
                val all = sb.toString()
                nav.host.runOnUiThread {
                    dialog.dismiss()
                    if (all.isBlank()) {
                        Ui.toast(ctx, "没识别到文字")
                    } else {
                        previewAndApply(ctx, all)
                    }
                }
            }.start()
        }
    }

    // ---------- 识别结果 → 预览 → 应用 ----------

    private fun previewAndApply(ctx: Context, text: String) {
        val numbered = try {
            PdfBook.extractAnswers(listOf(text), 0)
        } catch (e: Exception) {
            emptyMap()
        }
        val letterCount = text.count { it in 'A'..'H' && true } // 粗略计数
        val missingCount = Model.listMissingAnswers(bookId).size
        val total = Model.questionCount(bookId)

        if (numbered.isNotEmpty()) {
            Ui.confirm(
                ctx,
                "识别到 ${numbered.size} 个答案",
                "按题号填入（题库共 $total 题，当前缺 $missingCount 题）。\n确认后覆盖对应题目的旧答案。",
                "填入"
            ) {
                val n = Model.fillAnswersByNumber(bookId, numbered)
                Ui.toast(ctx, "已补 $n 题")
                nav.refresh()
            }
        } else {
            val seq = text
                .replace(Regex("(?m)^\\s*\\d{1,3}\\s*[.、:：]\\s*"), "")
                .filter { it in 'A'..'H' }
            if (seq.length < 2) {
                Ui.confirm(
                    ctx, "没认出答案",
                    "这段文字里没有成串的 A/B/C/D。\n可以把答案页截图后在「从图片识别答案」里再试，或改用批量粘贴。",
                    "知道了"
                ) {}
                return
            }
            Ui.confirm(
                ctx,
                "识别到 ${seq.length} 个答案",
                "没有题号，将按顺序填入缺答案的题目（缺 $missingCount 题）。\n确认后覆盖对应题目的旧答案。",
                "按顺序填"
            ) {
                val n = Model.fillAnswersSequential(bookId, seq)
                Ui.toast(ctx, "已补 $n 题")
                nav.refresh()
            }
        }
    }

    // ---------- 工具 ----------

    private fun copyToCache(ctx: Context, uri: Uri, ext: String): File {
        val name = "${System.currentTimeMillis()}.$ext"
        val file = File(File(ctx.cacheDir, "answers"), name)
        file.parentFile?.mkdirs()
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        return file
    }

    private fun questionRow(ctx: Context, number: Int, questionId: Long, stem: String, optionCount: Int): View {
        val card = Ui.card(ctx, 14)
        val body = card.getChildAt(0) as LinearLayout

        val head = Ui.row(ctx)
        head.addView(
            Ui.text(ctx, "$number", 12f, C.text3(ctx), true).apply { setPadding(0, 0, ctx.dp(8f), 0) }
        )
        val text = Ui.text(ctx, stem.ifBlank { "（无题干）" }, 13.5f, C.text(ctx), false, 1.4f)
        text.maxLines = 2
        text.ellipsize = TextUtils.TruncateAt.END
        head.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(head)

        val row = Ui.row(ctx)
        row.setPadding(ctx.dp(20f), ctx.dp(8f), 0, 0)
        val count = optionCount.coerceAtLeast(2).coerceAtMost(6)
        for (i in 0 until count) {
            val chip = Ui.text(ctx, Rules.letter(i), 13f, C.text2(ctx), true)
            chip.gravity = Gravity.CENTER
            chip.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(C.surface2(ctx))
                setStroke(ctx.dp(1f), C.border(ctx))
            }
            chip.layoutParams = LinearLayout.LayoutParams(ctx.dp(38f), ctx.dp(38f)).apply {
                rightMargin = ctx.dp(8f)
            }
            chip.setOnClickListener {
                Model.fillAnswer(questionId, i)
                Ui.toast(ctx, "已设为 ${Rules.letter(i)}")
                nav.refresh()
            }
            row.addView(chip)
        }
        body.addView(row)
        return card
    }

    private fun batch(ctx: Context) {
        Ui.input(
            ctx,
            "批量补答案",
            "例：1.A 2.B 3.C，或直接粘贴 ABCDA…",
            "",
            multiline = true
        ) { text ->
            if (text.isBlank()) return@input
            val map = PdfBook.extractAnswers(listOf(text), 0)
            val applied = if (map.isNotEmpty()) {
                Model.fillAnswersByNumber(bookId, map)
            } else {
                Model.fillAnswersSequential(bookId, text)
            }
            Ui.toast(ctx, "已补 $applied 题")
            nav.refresh()
        }
    }
}
