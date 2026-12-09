package com.quizhub.app.ui.screens

import android.content.Context
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.BankJson
import com.quizhub.app.data.ImportResult
import com.quizhub.app.data.Model
import com.quizhub.app.data.Ocr
import com.quizhub.app.data.ParsedBook
import com.quizhub.app.data.ParsedGroup
import com.quizhub.app.data.ParsedQuestion
import com.quizhub.app.data.Parser
import com.quizhub.app.data.PdfBook
import com.quizhub.app.data.PdfOcr
import com.quizhub.app.data.PdfText
import com.quizhub.app.data.Question
import com.quizhub.app.data.Seed
import com.quizhub.app.ui.C
import com.quizhub.app.ui.CategoryPicker
import com.quizhub.app.ui.Images
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp
import java.io.File

/**
 * 导入页：三条通道（PDF / 粘贴文本 / 题库文件）+ 内置示例题库。
 * 解析完成后在同一页进入「预览」态，确认后写入数据库。
 */
class ImportScreen(nav: Nav) : Screen(nav) {

    private var parsed: ParsedBook? = null
    private var sourceLabel: String = ""
    private var bookTitle: String = ""
    private var categoryId: Long = 0L
    private var topCatId: Long = 0L
    private var subCatId: Long = 0L
    private var thirdCatId: Long = 0L
    private var groupMode: Int = 0 // 0=按目录 1=按固定题数 2=按目录再切成每组 N 题
    private var perGroup: Int = 30
    /** 「目录 + 每组 N 题」用的题数，默认 10（资料分析/言语理解那种一组 10 题） */
    private var chunkSize: Int = 10
    private var asExam = false

    override fun createView(ctx: Context): View {
        val root = Ui.page(ctx)
        val title = if (parsed == null) "导入题库" else "确认导入"
        root.addView(Ui.toolbar(ctx, title, { if (parsed != null) { parsed = null; nav.refresh() } else nav.pop() }))

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        val p = parsed
        if (p == null) buildSourceList(ctx, body) else buildPreview(ctx, body, p)
        return root
    }

    // ---------------- 选择来源 ----------------

    private fun buildSourceList(ctx: Context, body: LinearLayout) {
        val intro = Ui.text(
            ctx,
            "解析全部在本机完成，不联网、不上传。文字版 PDF 可以直接读；扫描/矢量 PDF 没有文字层，需要先在电脑上转成 JSON 或文本。",
            12.5f, C.text2(ctx), false, 1.5f
        )
        intro.setPadding(0, ctx.dp(4f), 0, ctx.dp(12f))
        body.addView(intro)

        body.addView(
            sourceCard(
                ctx, R.drawable.ic_star, "内置示例题库",
                "言语理解与表达 600 题（2027）· 已随安装包附带",
                "一键导入"
            ) { loadSeed(ctx) }
        )
        body.addView(
            sourceCard(
                ctx, R.drawable.ic_doc, "从 PDF 导入",
                "仅支持带文字层的 PDF；解析不了时会明确告诉你",
                "选择 PDF"
            ) { pickPdf(ctx) }
        )
        body.addView(
            sourceCard(
                ctx, R.drawable.ic_star, "从图片导入（图形推理 / 截图）",
                "一次可选多张；图片会作为题干配图，文字自动识别预填",
                "选择图片"
            ) { pickImages(ctx) }
        )
        body.addView(
            sourceCard(
                ctx, R.drawable.ic_copy, "粘贴文本导入",
                "从网页、Word、微信里复制题目，粘贴进来即可切题",
                "粘贴文本"
            ) { pasteText(ctx) }
        )
        body.addView(
            sourceCard(
                ctx, R.drawable.ic_doc, "导入 Markdown 题库（.md）",
                "原生 md：## 分组、**1.** 题目、A. 选项、![图](链接) 自动下载",
                "选择 .md"
            ) { pickMarkdown(ctx) }
        )
        body.addView(
            sourceCard(
                ctx, R.drawable.ic_import, "导入题库文件",
                "JSON 格式（本 App 导出的题库文件或成品题库）",
                "选择文件"
            ) { pickJson(ctx) }
        )

        body.addView(Ui.sectionHeader(ctx, "导入后会怎样"))
        val tips = Ui.card(ctx, 14)
        val tb = tips.getChildAt(0) as LinearLayout
        tb.addView(
            Ui.text(
                ctx,
                "· 题目按「第 X 场/第 X 组」自动分组，也可以按固定题数切组\n" +
                    "· 缺答案或缺选项的题会标为「待修正」，仍可作答\n" +
                    "· 导入后可在题库里改名、换分类、逐题编辑",
                12.5f, C.text2(ctx), false, 1.6f
            )
        )
        body.addView(tips)
    }

    private fun sourceCard(
        ctx: Context,
        icon: Int,
        title: String,
        desc: String,
        action: String,
        onClick: () -> Unit
    ): View {
        val card = Ui.card(ctx, 16) { onClick() }
        val body = card.getChildAt(0) as LinearLayout
        val row = Ui.row(ctx)
        val ic = Ui.icon(ctx, icon, C.primary(ctx), 24)
        ic.setPadding(0, 0, ctx.dp(4f), 0)
        row.addView(ic)

        val col = Ui.column(ctx)
        col.addView(Ui.text(ctx, title, 15f, C.text(ctx), true))
        col.addView(
            Ui.text(ctx, desc, 12f, C.text2(ctx), false, 1.4f).apply {
                setPadding(0, ctx.dp(4f), 0, 0)
            }
        )
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val go = Ui.text(ctx, action, 12f, C.primary(ctx), true)
        go.gravity = Gravity.CENTER
        row.addView(go)
        body.addView(row)
        return card
    }

    // ---------------- 预览 ----------------

    private fun buildPreview(ctx: Context, body: LinearLayout, book: ParsedBook) {
        val total = book.questionCount
        val needsFix = book.needsFixCount
        // 预览就按当前分组方式显示组数（选「目录+每组N题」时能提前看到会切成多少组）
        val shownGroups = when (groupMode) {
            1 -> Parser.chunkGroups(book.groups, chunkSize).size
            else -> book.groups.size
        }

        val stat = Ui.card(ctx, 16)
        stat.setCardBackgroundColor(C.primarySoft(ctx))
        stat.strokeWidth = 0
        val sb = stat.getChildAt(0) as LinearLayout
        sb.addView(Ui.text(ctx, "来源：$sourceLabel", 12f, C.text2(ctx)))
        val row = Ui.row(ctx)
        row.setPadding(0, ctx.dp(10f), 0, 0)
        row.addView(statCell(ctx, "$total", "题目"))
        row.addView(statCell(ctx, "$shownGroups", "分组"))
        row.addView(statCell(ctx, "$needsFix", "待修正"))
        sb.addView(row)
        body.addView(stat)

        body.addView(Ui.sectionHeader(ctx, "题库名称"))
        val titleEdit = Ui.editText(ctx, "题库名称", bookTitle)
        titleEdit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                bookTitle = s?.toString() ?: ""
            }
        })
        body.addView(titleEdit)

        body.addView(Ui.sectionHeader(ctx, "归入分类"))
        val catLabel = when {
            thirdCatId > 0 -> "分类：${Model.categoryName(topCatId)} / ${Model.categoryName(subCatId)} / ${Model.categoryName(thirdCatId)}"
            subCatId > 0 -> "分类：${Model.categoryName(topCatId)} / ${Model.categoryName(subCatId)}（可再选三级）"
            topCatId > 0 -> "分类：${Model.categoryName(topCatId)}（可再选下级）"
            else -> "不分类 · 点击选择"
        }
        body.addView(Ui.secondaryButton(ctx, catLabel) {
            CategoryPicker.pickThreeLevel(ctx, topCatId, subCatId, thirdCatId) { top, sub, third ->
                topCatId = top
                subCatId = sub
                thirdCatId = third
                categoryId = when {
                    third > 0 -> third
                    sub > 0 -> sub
                    else -> top
                }
                nav.refresh()
            }
        })

        body.addView(Ui.sectionHeader(ctx, "用途"))
        body.addView(
            Ui.segmented(ctx, listOf("练习题库", "考试题库"), if (asExam) 1 else 0) { i ->
                asExam = i == 1
                nav.refresh()
            }
        )
        body.addView(
            Ui.text(
                ctx,
                if (asExam) "考试题库会出现在首页「考试专栏」，用来限时模考" else "练习题库用于日常刷题",
                11.5f, C.text3(ctx)
            ).apply { setPadding(0, ctx.dp(6f), 0, 0) }
        )

        body.addView(Ui.sectionHeader(ctx, "分组方式"))
        body.addView(
            Ui.segmented(ctx, listOf("按目录分组", "目录+每组N题", "固定题数"), groupMode) { i ->
                groupMode = i
                nav.refresh()
            }
        )
        if (groupMode == 1 || groupMode == 2) {
            val def = if (groupMode == 1) chunkSize else perGroup
            val r = Ui.row(ctx)
            r.setPadding(0, ctx.dp(10f), 0, 0)
            r.addView(Ui.text(ctx, "每", 13f, C.text2(ctx)))
            val e = Ui.editText(ctx, def.toString(), def.toString(), numeric = true)
            e.setText(def.toString())
            e.layoutParams = LinearLayout.LayoutParams(ctx.dp(70f), ctx.dp(44f)).apply {
                leftMargin = ctx.dp(8f)
                rightMargin = ctx.dp(8f)
            }
            e.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    val v = s?.toString()?.toIntOrNull() ?: return
                    if (v !in 1..500) return
                    if (groupMode == 1) chunkSize = v else perGroup = v
                }
            })
            r.addView(e)
            r.addView(Ui.text(ctx, "题一组", 13f, C.text2(ctx)))
            body.addView(r)
        }

        if (needsFix > 0) {
            val warn = Ui.card(ctx, 14)
            warn.setCardBackgroundColor(C.warnSoft(ctx))
            warn.strokeColor = C.warn(ctx)
            val wb = warn.getChildAt(0) as LinearLayout
            wb.addView(
                Ui.text(
                    ctx,
                    "有 $needsFix 道题缺答案或缺选项，导入后会标为「待修正」。不影响练习，但判分可能不准，建议导入后修正。",
                    12f, C.warn(ctx), false, 1.5f
                )
            )
            body.addView(warn)
        }

        body.addView(Ui.primaryButton(ctx, "确认导入 $total 题") { doImport(ctx, book) })
        body.addView(Ui.secondaryButton(ctx, "换一个来源") {
            parsed = null
            nav.refresh()
        })
    }

    private fun statCell(ctx: Context, value: String, label: String): View {
        val col = Ui.column(ctx)
        val v = Ui.text(ctx, value, 20f, C.text(ctx), true)
        v.gravity = Gravity.CENTER
        val l = Ui.text(ctx, label, 11f, C.text3(ctx))
        l.gravity = Gravity.CENTER
        l.setPadding(0, ctx.dp(3f), 0, 0)
        col.addView(v)
        col.addView(l)
        col.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        return col
    }



    // ---------------- 动作 ----------------

    private fun loadSeed(ctx: Context) {
        val exists = Seed.alreadyImported()
        val run = {
            parseInBackground(ctx, "正在读取内置题库…") {
                PreviewData(Seed.load(ctx), "内置示例题库")
            }
        }
        if (exists) {
            Ui.confirm(ctx, "重复导入", "看起来已经导入过这份示例题库了，仍然再导入一份吗？") { run() }
        } else {
            run()
        }
    }

    private fun pickPdf(ctx: Context) {
        nav.host.pickDocument(arrayOf("application/pdf")) { uri ->
            if (uri == null) return@pickDocument
            val name = fileNameOf(uri, ctx).removeSuffix(".pdf").ifBlank { "PDF 题库" }
            val file = try {
                copyToCache(ctx, uri, "pdf")
            } catch (e: Exception) {
                Ui.toast(ctx, "读取 PDF 失败")
                null
            } ?: return@pickDocument

            val dialog = Ui.progress(ctx, "正在检查 PDF…")
            Thread {
                var chars = -1
                var pages = 0
                var sampled = 0
                var error: String? = null
                try {
                    val probe = PdfText.probe(file)
                    chars = probe.chars
                    sampled = probe.pages
                    pages = PdfText.pageCount(file)
                } catch (e: Exception) {
                    error = e.message ?: "PDF 读取失败"
                }
                nav.host.runOnUiThread {
                    dialog.dismiss()
                    when {
                        error != null -> {
                            file.delete()
                            errorDialog(ctx, "解析失败", error)
                        }
                        // 密度判定：平均每页不到 20 个字符，当成矢量/扫描版
                        sampled > 0 && chars < sampled * 20 -> askOcr(ctx, file, name, pages, chars, sampled)
                        else -> textPdfPreview(ctx, file, name)
                    }
                }
            }.start()
        }
    }

    /** 有文字层：直接抽文字解析（按目录分组 + 末尾答案表）。 */
    private fun textPdfPreview(ctx: Context, file: File, name: String) {
        val dialog = Ui.progress(ctx, "正在解析 PDF…")
        Thread {
            var data: PreviewData? = null
            var error: String? = null
            try {
                val parsed = PdfBook.parse(file)
                val book = parsed.book.copy(title = name)
                data = PreviewData(book, pdfSourceLabel(book, parsed, false))
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                file.delete()
            }
            nav.host.runOnUiThread {
                dialog.dismiss()
                if (error != null) errorDialog(ctx, "解析失败", error)
                else if (data != null) applyPreview(data!!)
            }
        }.start()
    }

    /** 没有文字层：问用户要不要用本机 OCR。 */
    private fun askOcr(ctx: Context, file: File, name: String, pages: Int, chars: Int, sampled: Int) {
        val minutes = kotlin.math.ceil(pages * 0.9 / 60.0).toInt().coerceAtLeast(1)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle("这个 PDF 没有文字层")
            .setMessage(
                "抽样的 $sampled 页里只有 $chars 个可见字符，属于矢量 / 扫描版 PDF。\n\n" +
                    "可以用本机 OCR 把 $pages 页识别成题目，全程离线，预计 $minutes 分钟左右。" +
                    "识别质量通常不如电脑端，导入后建议抽几题核对。"
            )
            .setPositiveButton("用 OCR 识别") { _, _ -> runOcr(ctx, file, name, pages) }
            .setNegativeButton("取消") { _, _ -> file.delete() }
            .show()
    }

    private fun runOcr(ctx: Context, file: File, name: String, pages: Int) {
        var cancelled = false
        val wrap = Ui.column(ctx, ctx.dp(20f))
        val bar = com.google.android.material.progressindicator.LinearProgressIndicator(ctx)
        bar.max = pages.coerceAtLeast(1)
        bar.setProgressCompat(0, false)
        val label = Ui.text(ctx, "准备中…（共 $pages 页）", 12.5f, C.text2(ctx))
        label.setPadding(0, ctx.dp(10f), 0, 0)
        wrap.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(8f)))
        wrap.addView(label)

        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle("OCR 识别中")
            .setView(wrap)
            .setNegativeButton("取消", null)
            .setCancelable(false)
            .create()
        dialog.show()
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            cancelled = true
            label.text = "正在取消…"
        }

        Thread {
            var data: PreviewData? = null
            var error: String? = null
            try {
                val result = PdfOcr.run(
                    file,
                    { done, total ->
                        nav.host.runOnUiThread {
                            // total 里除了正文页，还含「答案页复核」（每页多识别 3 遍），
                            // 直接当页数显示会显得比 PDF 页数多，所以拆开说清楚
                            bar.max = total
                            bar.progress = done
                            label.text = when {
                                done <= pages -> "已识别 $done/$pages 页"
                                else -> "正文 $pages 页已识别完，正在复核答案页（${done - pages}/${total - pages}）"
                            }
                        }
                    },
                    { cancelled }
                )
                if (!cancelled) {
                    saveOcrDump(ctx, result.pages)
                    val parsed = PdfBook.build(result.pages, result.outline, padOptions = true)
                    // 图形题：选项是图片的，把「题干下方 → 下一题之前」裁出来当配图
                    val cropped = try {
                        val withOptions = com.quizhub.app.ui.OptionCrops.attach(ctx, file, result, parsed.book)
                        val isData = name.contains("资料") || name.contains("分析") || name.contains("材料")
                        val withMaterial = com.quizhub.app.ui.OptionCrops.attachMaterials(ctx, file, result, withOptions, isData)
                        com.quizhub.app.ui.OptionCrops.attachFigures(ctx, file, result, withMaterial)
                    } catch (e: Exception) {
                        parsed.book
                    }
                    val fixed = parsed.copy(book = settleMaterialText(cropped))
                    val book = fixed.book.copy(title = name)
                    data = PreviewData(book, pdfSourceLabel(book, fixed, true))
                }
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                file.delete()
            }
            nav.host.runOnUiThread {
                dialog.dismiss()
                when {
                    cancelled -> Ui.toast(ctx, "已取消")
                    error != null -> errorDialog(ctx, "识别失败", error)
                    data != null -> applyPreview(data!!)
                }
            }
        }.start()
    }

    /**
     * 材料正文落地：这一组裁到了材料图，就把文本丢掉（否则图 + 一大段表格文字重复，
     * 选项被挤到屏幕外）；没裁到图，就把材料拼回题干，保证题目还读得懂。
     */
    private fun settleMaterialText(book: ParsedBook): ParsedBook = book.copy(groups = book.groups.map { g ->
        g.copy(questions = g.questions.map { q ->
            // 材料单独存，答题页分栏显示（不再拼回题干）
            q
        })
    })

    /**
     * 把 OCR 出来的分页文本存一份：内部 cache 一份，App 专属外部目录再放一份。
     * 导入分组不对时，这份文本是唯一能复盘「解析器到底看到了什么」的东西。
     */
    private fun saveOcrDump(ctx: Context, pages: List<String>) {
        val text = pages.joinToString("\n===PAGE===\n")
        try {
            java.io.File(ctx.cacheDir, "ocr_dump.txt").writeText(text)
        } catch (e: Exception) {
            // 调试用，写失败不影响导入
        }
        try {
            val dir = ctx.getExternalFilesDir(null) ?: return
            java.io.File(dir, "ocr_dump.txt").writeText(text)
        } catch (e: Exception) {
            // 同上
        }
    }

    private fun pdfSourceLabel(book: ParsedBook, parsed: PdfBook.Result, ocr: Boolean): String =
        buildString {
            append(if (ocr) "PDF(OCR)" else "PDF")
            append(" · ${book.questionCount} 题")
            if (parsed.usedOutline) append(" · 按目录分 ${book.groups.size} 组")
            if (parsed.answerTableFound) append(" · 答案表匹配 ${parsed.answersApplied} 题")
            if (parsed.missingAnswers > 0) append(" · ${parsed.missingAnswers} 题缺答案")
        }

    private fun errorDialog(ctx: Context, title: String, message: String) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("知道了", null)
            .show()
    }

    private fun pickJson(ctx: Context) {
        nav.host.pickDocument(arrayOf("application/json", "text/plain", "*/*")) { uri ->
            if (uri == null) return@pickDocument
            parseInBackground(ctx, "正在读取题库文件…") {
                val text = readText(ctx, uri)
                val book = try {
                    BankJson.parse(text)
                } catch (e: Exception) {
                    // 不是 JSON 就按纯文本题库解析，txt 也能直接导入
                    val r = Parser.parse(text)
                    if (r.stats.total == 0) throw IllegalStateException("文件既不是 JSON 题库，也没切出题目")
                    ParsedBook(
                        fileNameOf(uri, ctx).substringBeforeLast('.').ifBlank { "导入题库" },
                        0,
                        r.groups
                    )
                }
                if (book.questionCount == 0) throw IllegalStateException("文件里没有题目")
                val withImages = prepareImages(ctx, book)
                val imgCount = withImages.groups.sumOf { g ->
                    g.questions.sumOf { q -> (if (q.imagePath.isNotBlank()) 1 else 0) + q.optionImages.count { it.isNotBlank() } }
                }
                val label = if (imgCount > 0) "文件 · ${withImages.questionCount} 题 · 图片 $imgCount" else "文件 · ${withImages.questionCount} 题"
                PreviewData(withImages, label)
            }
        }
    }

    /** 导入 Markdown：解析题目/选项/图片 → 下载图片 → 进预览 */
    /** 解析图片（并行下载/data URI 解码），并把「一张图含 4 个选项」的图形题切成 A/B/C/D 选项图。 */
    private fun prepareImages(ctx: Context, book: com.quizhub.app.data.ParsedBook): com.quizhub.app.data.ParsedBook {
        val refs = com.quizhub.app.data.MarkdownBank.imageSources(book)
        if (refs.isEmpty()) return book
        val map = com.quizhub.app.ui.Images.resolveAll(ctx, refs)
        val withLocal = com.quizhub.app.data.MarkdownBank.applyLocalImages(book, map)
        if (!com.quizhub.app.data.Model.splitOptionImages) return withLocal
        return withLocal.copy(groups = withLocal.groups.map { g ->
            g.copy(questions = g.questions.map { q ->
                val figure = q.options.isNotEmpty() && q.options.all { it.trim().startsWith("（见图") }
                if (figure && q.optionImages.all { it.isBlank() } && q.imagePath.isNotBlank()) {
                    val parts = com.quizhub.app.ui.Images.splitComposite(ctx, q.imagePath, q.options.size.coerceIn(2, 4))
                    if (parts.size == q.options.size) q.copy(optionImages = parts) else q
                } else q
            })
        })
    }

    private fun pickMarkdown(ctx: Context) {
        nav.host.pickDocument(arrayOf("text/markdown", "text/plain", "*/*")) { uri ->
            if (uri == null) return@pickDocument
            parseInBackground(ctx, "正在解析 Markdown…") {
                val text = readText(ctx, uri)
                if (text.isBlank()) throw IllegalStateException("文件是空的")
                val parsed = com.quizhub.app.data.MarkdownBank.parse(text)
                if (parsed.questionCount == 0) throw IllegalStateException("没解析出题目，检查 md 格式（## 分组、**1.** 题目、A. 选项）")
                val withImages = prepareImages(ctx, parsed)
                val sources = com.quizhub.app.data.MarkdownBank.imageSources(parsed)
                val imgInfo = if (sources.isEmpty()) "" else " · 图片 ${withImages.groups.sumOf { g -> g.questions.count { it.imagePath.isNotBlank() } }}/${sources.size}"
                val name = fileNameOf(uri, ctx).substringBeforeLast('.').ifBlank { "Markdown 题库" }
                PreviewData(withImages, "Markdown · ${withImages.questionCount} 题$imgInfo")
            }
        }
    }

    private fun pickImages(ctx: Context) {
        nav.host.pickImageFiles { uris ->
            if (uris.isEmpty()) return@pickImageFiles
            parseInBackground(ctx, "正在识别图片文字…") {
                val questions = ArrayList<ParsedQuestion>()
                for (uri in uris) {
                    val path = Images.saveFromUri(ctx, uri) ?: continue
                    val bmp = Images.load(path, 1600)
                    val text = if (bmp != null) recognizeBlocking(bmp) else ""
                    val answer = answerFromText(text)
                    questions.add(
                        ParsedQuestion(
                            stem = shortStem(text),
                            options = listOf("A", "B", "C", "D"),
                            answer = answer,
                            status = if (answer >= 0) Question.STATUS_NORMAL else Question.STATUS_NEEDS_FIX,
                            imagePath = path
                        )
                    )
                }
                if (questions.isEmpty()) throw IllegalStateException("没有读到图片")
                val withAnswer = questions.count { it.answer >= 0 }
                val source = "图片 · ${questions.size} 题" + if (withAnswer > 0) {
                    " · 已识别答案 $withAnswer"
                } else {
                    "（答案待补）"
                }
                PreviewData(
                    ParsedBook("图片导入", 0, listOf(ParsedGroup("图片题", questions))),
                    source
                )
            }
        }
    }

    private fun recognizeBlocking(bitmap: android.graphics.Bitmap): String {
        val latch = java.util.concurrent.CountDownLatch(1)
        var text = ""
        Ocr.recognize(bitmap) { t ->
            text = t
            latch.countDown()
        }
        latch.await(25, java.util.concurrent.TimeUnit.SECONDS)
        return text
    }

    /** 从识别文字里找「参考答案：B」这类答案。 */
    private fun answerFromText(text: String): Int {
        val m = Regex("""(?:参考答案|正确答案|答案)\s*[:：]?\s*([A-H])""").find(text) ?: return -1
        val idx = m.groupValues[1][0] - 'A'
        return if (idx in 0..5) idx else -1
    }

    /** OCR 出来的文字压一压：只保留选项之前的题干，避免把选项和答案塞进题干。 */
    private fun shortStem(text: String): String {
        val lines = text.replace(Regex("""[ \t]+"""), " ")
            .replace(Regex("""\r"""), "")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val kept = ArrayList<String>()
        for (line in lines) {
            if (Regex("""^[A-H]\s*[.、．:：]""").containsMatchIn(line)) break
            if (Regex("""^(参考答案|正确答案|答案)""").containsMatchIn(line)) break
            kept.add(line)
            if (kept.size >= 8) break
        }
        val stem = kept.joinToString("\n").ifBlank { lines.firstOrNull().orEmpty() }
        return if (stem.length <= 400) stem else stem.substring(0, 400)
    }

    private fun pasteText(ctx: Context) {
        val wrap = Ui.column(ctx)
        wrap.setPadding(ctx.dp(20f), ctx.dp(12f), ctx.dp(20f), 0)
        val e = Ui.editText(ctx, "把题目粘贴到这里：题号、选项、答案、解析都能识别", "", multiline = true, minLines = 8)
        wrap.addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(240f)))

        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle("粘贴文本")
            .setView(wrap)
            .setPositiveButton("解析") { _, _ ->
                val text = e.text.toString()
                if (text.isBlank()) {
                    Ui.toast(ctx, "内容是空的")
                } else {
                    parseInBackground(ctx, "正在切题…") {
                        val result = Parser.parse(text)
                        if (result.stats.total == 0) throw IllegalStateException("没切出题目，检查一下格式")
                        PreviewData(ParsedBook("粘贴导入", 0, result.groups), "粘贴文本 · ${result.stats.total} 题")
                    }
                }
            }
            .setNegativeButton("取消", null)
            .create()
        dialog.show()
        e.requestFocus()
    }

    private data class PreviewData(val book: ParsedBook, val source: String)

    private fun applyPreview(data: PreviewData) {
        parsed = data.book
        sourceLabel = data.source
        bookTitle = data.book.title
        nav.refresh()
    }

    private fun doImport(ctx: Context, book: ParsedBook) {
        val groups = when (groupMode) {
            1 -> Parser.chunkGroups(book.groups, chunkSize)
            2 -> Parser.regroupFixed(book.groups, perGroup)
            else -> book.groups
        }
        val toImport = book.copy(title = bookTitle.ifBlank { book.title }, groups = groups)
        val dialog = Ui.progress(ctx, "正在写入题库…")
        Thread {
            val result: ImportResult? = try {
                Model.importParsedBook(toImport, categoryId, if (asExam) "exam" else "practice")
            } catch (e: Exception) {
                null
            }
            nav.host.runOnUiThread {
                dialog.dismiss()
                if (result == null) {
                    Ui.toast(ctx, "导入失败")
                } else {
                    nav.replaceTop(ImportedScreen(nav, result))
                }
            }
        }.start()
    }

    private fun parseInBackground(
        ctx: Context,
        message: String,
        block: () -> PreviewData
    ) {
        val dialog = Ui.progress(ctx, message)
        Thread {
            var error: String? = null
            var data: PreviewData? = null
            try {
                data = block()
            } catch (e: PdfText.NoTextLayerException) {
                error = "这个 PDF 没有文字层（前两页只有 ${e.chars} 个可见字符）。\n\n" +
                    "常见于粉笔等机构导出的矢量 PDF。请先在电脑上把它转成题库 JSON 或复制成文本，再用另外两种方式导入。"
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            nav.host.runOnUiThread {
                dialog.dismiss()
                if (error != null) {
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                        .setTitle("解析失败")
                        .setMessage(error)
                        .setPositiveButton("知道了", null)
                        .show()
                } else if (data != null) {
                    applyPreview(data!!)
                }
            }
        }.start()
    }

    private fun copyToCache(ctx: Context, uri: Uri, suffix: String): File {
        val file = File(ctx.cacheDir, "import_${System.currentTimeMillis()}.$suffix")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { out -> input.copyTo(out) }
        }
        return file
    }

    private fun readText(ctx: Context, uri: Uri): String =
        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalStateException("读不到文件内容")

    private fun fileNameOf(uri: Uri, ctx: Context): String {
        var name = "题库"
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
        }
        return name
    }
}
