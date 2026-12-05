package com.quizhub.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.quizhub.app.data.Ocr
import com.quizhub.app.data.ParsedBook
import com.quizhub.app.data.ParsedQuestion
import com.quizhub.app.data.PdfOcr
import com.quizhub.app.data.Question
import com.quizhub.app.data.TextCleaner
import java.io.File
import java.util.UUID

/**
 * 图形题的「选项区域」裁图。
 *
 * OCR 只能拿到文字，选项如果是图片就完全没有内容，题目会变成「待修正」。
 * 这里用 OCR 时记录的行坐标，把「题干下方 → 下一题之前」的区域从原页裁下来，
 * 作为题目的配图带进题库，选项位置再用 A–D 占位，保证可作答。
 *
 * 坐标注意：OCR 行坐标是「OCR 位图」的像素（页面宽 * pageScales[i]），
 * 裁图渲染用的是 CROP_SCALE，两者比例不同；统一先除以 pageScales 换回 PDF 点，再乘渲染比例。
 */
object OptionCrops {

    private const val CROP_SCALE = 2.6f
    private const val MAX_WIDTH = 2000

    fun attach(ctx: Context, file: File, ocr: PdfOcr.Result, book: ParsedBook): ParsedBook {
        val targets = book.groups.flatMap { it.questions }.filter { q ->
            (q.optionsIncomplete || q.answer >= q.options.size) && q.imagePath.isBlank() && q.stem.length >= 8
        }
        if (targets.isEmpty() || ocr.pageLines.isEmpty()) return book

        val dir = imageDir(ctx)
        val crops = HashMap<Long, String>() // 用 stem 哈希做 key，回填时匹配

        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (q in targets) {
                    val page = findPage(ocr, q.stem) ?: continue
                    val rect = cropRect(ocr, page, q.stem) ?: continue
                    val bmp = renderCrop(renderer, page, rect.top / ocrScale(ocr, page), rect.bottom / ocrScale(ocr, page)) ?: continue
                    val name = "opt_${UUID.randomUUID().toString().take(8)}.png"
                    val out = File(dir, name)
                    try {
                        java.io.FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
                        crops[keyOf(q)] = out.absolutePath
                    } catch (e: Exception) {
                        // 忽略单张失败
                    } finally {
                        bmp.recycle()
                    }
                }
            }
        }
        if (crops.isEmpty()) return book

        return book.copy(groups = book.groups.map { g ->
            g.copy(questions = g.questions.map { q ->
                val path = crops[keyOf(q)]
                if (path != null) {
                    q.copy(
                        imagePath = path,
                        optionsIncomplete = true,
                        status = if (q.answer in 0..3) Question.STATUS_NORMAL else Question.STATUS_NEEDS_FIX
                    )
                } else q
            })
        })
    }

    /**
     * 材料题（资料分析）：一段表格/图表下面连续几道题共用。
     *
     * 分段依据是 [ParsedQuestion.material]——解析器在每段材料的第一道题上记了材料正文；
     * 老数据没有这个字段时退回「题号重新从 1 开始」。
     * 每段材料裁出来可能不止一张图（材料跨页、或一页里上下两张图表），答题页会横向滑动查看。
     */
    fun attachMaterials(ctx: Context, file: File, ocr: PdfOcr.Result, book: ParsedBook, force: Boolean = false): ParsedBook {
        if (ocr.pageLines.isEmpty()) return book
        val all = book.groups.flatMap { it.questions }
        if (all.size < 4) return book

        // 只在「资料 / 材料 / 统计 / 图表」类分组里做，避免给普通判断题乱挂图
        // 标题里没有「资料」时，用结构判断：出现多组「1 开始且 ≥4 题」的题组，说明是材料题
        val runsAll = ArrayList<Int>()
        var runLen = 0
        for (q in all) {
            if (q.number == 1) {
                if (runLen > 0) runsAll.add(runLen)
                runLen = 0
            }
            runLen++
        }
        if (runLen > 0) runsAll.add(runLen)
        val looksLikeMaterial = runsAll.count { it >= 4 } >= 3
        val dataGroups = if (force || looksLikeMaterial) book.groups else book.groups.filter { g ->
            val n = g.name
            n.contains("资料") || n.contains("材料") || n.contains("统计") || n.contains("图表") || n.contains("分析")
        }
        if (dataGroups.isEmpty()) return book

        val runs = ArrayList<MutableList<ParsedQuestion>>()
        var current = ArrayList<ParsedQuestion>()
        for (q in dataGroups.flatMap { it.questions }) {
            val startsMaterial = q.material.isNotBlank() || (q.number == 1 && current.isNotEmpty())
            if (startsMaterial && current.isNotEmpty()) {
                runs.add(current)
                current = ArrayList()
            }
            current.add(q)
        }
        if (current.isNotEmpty()) runs.add(current)

        val dir = imageDir(ctx)
        val materialPaths = HashMap<Long, List<String>>() // 题目 key -> 图片列表

        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (run in runs) {
                    if (run.size < 2) continue
                    val first = run.first()
                    val paths = ArrayList<String>()
                    for (band in materialBands(ocr, first)) {
                        val bmp = renderBand(renderer, band, ocr) ?: continue
                        val name = "mat_${UUID.randomUUID().toString().take(8)}.png"
                        val out = File(dir, name)
                        try {
                            java.io.FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
                            paths.add(out.absolutePath)
                        } catch (e: Exception) {
                            // 单张失败就跳过
                        } finally {
                            bmp.recycle()
                        }
                    }
                    if (paths.isEmpty()) continue
                    for (q in run) materialPaths[keyOf(q)] = paths
                }
            }
        }
        if (materialPaths.isEmpty()) return book
        return book.copy(groups = book.groups.map { g ->
            g.copy(questions = g.questions.map { q ->
                val paths = materialPaths[keyOf(q)]
                if (paths != null && q.sharedImages.isEmpty()) q.copy(sharedImages = paths) else q
            })
        })
    }

    /** 一段材料要裁的区域（OCR 像素坐标），可能跨页、也可能一页里拆成两张图。 */
    private class Band(val page: Int, val top: Int, val bottom: Int)

    private fun materialBands(ocr: PdfOcr.Result, first: ParsedQuestion): List<Band> {
        val qPage = findPage(ocr, first.stem) ?: return emptyList()
        val qLines = ocr.pageLines.getOrNull(qPage) ?: return emptyList()
        if (qLines.isEmpty()) return emptyList()
        // 页眉（书名 / 场次 / 页码）不算材料内容，材料从第一行正文算起
        val usable = qLines.filter { !TextCleaner.isNoise(it.text) }
        val probe = first.stem.replace(Regex("""\s"""), "").take(10)
        if (probe.length < 6) return emptyList()
        val firstQ = usable.firstOrNull { it.text.replace(Regex("""\s"""), "").contains(probe) } ?: return emptyList()
        val qTop = firstQ.top - 6

        // 材料从哪一行开始：找材料正文的第一行（"(二)" / "根据下列资料…" / 表格标题）
        val startProbe = first.material
            .lineSequence()
            .map { it.replace(Regex("""\s"""), "") }
            .firstOrNull { it.length >= 4 }
            ?.take(10)
        var startPage = qPage
        var startTop = usable.filter { it.top < qTop }.minOfOrNull { it.top } ?: 0
        if (startProbe != null) {
            outer@ for (p in qPage downTo maxOf(0, qPage - 2)) {
                val lines = ocr.pageLines.getOrNull(p) ?: continue
                val hit = lines.firstOrNull {
                    !TextCleaner.isNoise(it.text) && it.text.replace(Regex("""\s"""), "").contains(startProbe)
                } ?: continue
                if (p == qPage && hit.top > qTop) continue
                startPage = p
                startTop = hit.top - 4
                break@outer
            }
        }
        if (startTop < 0) startTop = 0

        val bands = ArrayList<Band>()
        if (startPage == qPage) {
            if (qTop - startTop >= 60) bands.addAll(splitBand(ocr, qPage, startTop, qTop))
        } else {
            // 材料从上一页开始：上一页底部一段 + 本页顶部到第一题
            val prev = ocr.pageLines.getOrNull(startPage) ?: emptyList()
            if (prev.isNotEmpty()) {
                val prevBottom = prev.maxOf { if (it.bottom > 0) it.bottom else it.top + 30 }
                if (prevBottom - startTop >= 60) {
                    bands.addAll(splitBand(ocr, startPage, startTop, prevBottom + 8))
                }
            }
            for (p in startPage + 1 until qPage) {
                val lines = ocr.pageLines.getOrNull(p) ?: continue
                if (lines.isEmpty()) continue
                bands.add(Band(p, lines.minOf { it.top }, lines.maxOf { if (it.bottom > 0) it.bottom else it.top + 30 }))
            }
            if (qTop >= 60) bands.addAll(splitBand(ocr, qPage, 0, qTop))
        }
        // 只有页眉/页码、没有实际内容的碎片直接丢掉
        return bands.filter { hasContent(ocr, it) }
    }

    /** 这段区域里是否有足够正文（否则就是页眉或空白条）。 */
    private fun hasContent(ocr: PdfOcr.Result, band: Band): Boolean {
        val lines = ocr.pageLines.getOrNull(band.page) ?: return false
        val chars = lines
            .filter { it.top >= band.top && it.top <= band.bottom && !TextCleaner.isNoise(it.text) }
            .sumOf { l -> l.text.count { it.isLetterOrDigit() } }
        return chars >= 24
    }

    /**
     * 一页里上下排了两张图表时，按「文字行之间的最大空白」把这一条切成两张，
     * 这样答题页可以左右滑，而不是挤成一张很长很长的图。
     */
    private fun splitBand(ocr: PdfOcr.Result, page: Int, top: Int, bottom: Int): List<Band> {
        val lines = ocr.pageLines.getOrNull(page) ?: return listOf(Band(page, top, bottom))
        val inside = lines
            .filter { it.top >= top && it.top <= bottom }
            .sortedBy { it.top }
        if (inside.size < 3) return listOf(Band(page, top, bottom))
        var bestGap = 0
        var cut = -1
        var prevBottom = inside.first().let { if (it.bottom > 0) it.bottom else it.top + 20 }
        for (i in 1 until inside.size) {
            val l = inside[i]
            val gap = l.top - prevBottom
            if (gap > bestGap) {
                bestGap = gap
                cut = (prevBottom + l.top) / 2
            }
            prevBottom = maxOf(prevBottom, if (l.bottom > 0) l.bottom else l.top + 20)
        }
        val minPart = 220
        if (bestGap >= 150 && cut - top >= minPart && bottom - cut >= minPart) {
            // 切点两侧都得有内容，否则会裁出一张几乎空白的图
            val above = inside.count { (if (it.bottom > 0) it.bottom else it.top + 20) <= cut }
            val below = inside.count { it.top >= cut }
            if (above >= 2 && below >= 2) {
                return listOf(Band(page, top, cut - 4), Band(page, cut + 4, bottom))
            }
        }
        return listOf(Band(page, top, bottom))
    }

    /**
     * 题干里夹着图表 / 选项本身是图表：
     * 用「题干最后一行」到「第一个选项标记」之间的垂直空白判断，
     * 空白足够大说明中间是图形，整段裁下来当题目配图。
     */
    fun attachFigures(ctx: Context, file: File, ocr: PdfOcr.Result, book: ParsedBook): ParsedBook {
        if (ocr.pageLines.isEmpty()) return book
        val dir = imageDir(ctx)
        val paths = HashMap<Long, String>()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (q in book.groups.flatMap { it.questions }) {
                    if (q.imagePath.isNotBlank() || q.sharedImages.isNotEmpty()) continue
                    if (q.options.size < 2) continue
                    val page = findPage(ocr, q.stem) ?: continue
                    val lines = ocr.pageLines.getOrNull(page) ?: continue
                    val probe = q.stem.replace(Regex("""\s"""), "").take(8)
                    val stemLine = lines.firstOrNull { it.text.replace(Regex("""\s"""), "").contains(probe) } ?: continue
                    val optLine = lines.firstOrNull {
                        it.top > stemLine.top + 30 && Regex("""^\s*[A-D]\s*[.、．]""").containsMatchIn(it.text)
                    } ?: continue
                    val gapTop = (if (stemLine.bottom > 0) stemLine.bottom else stemLine.top + 40) + 10
                    val gapBottom = optLine.top - 10
                    if (gapBottom - gapTop < 160) continue
                    val bmp = renderBand(renderer, Band(page, gapTop, gapBottom), ocr) ?: continue
                    val name = "fig_${UUID.randomUUID().toString().take(8)}.png"
                    val out = File(dir, name)
                    try {
                        java.io.FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
                        paths[keyOf(q)] = out.absolutePath
                    } catch (e: Exception) {
                    } finally {
                        bmp.recycle()
                    }
                }
            }
        }
        if (paths.isEmpty()) return book
        return book.copy(groups = book.groups.map { g ->
            g.copy(questions = g.questions.map { q ->
                val p = paths[keyOf(q)]
                if (p != null && q.imagePath.isBlank()) q.copy(imagePath = p) else q
            })
        })
    }

    /** 配图目录：优先 App 专属外部目录（不占内部空间、导出备份时好取），没有就退回内部。 */
    private fun imageDir(ctx: Context): File {
        val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        return File(base, "images").apply { mkdirs() }
    }

    private fun keyOf(q: ParsedQuestion): Long =
        (q.stem.take(40) + "_" + q.number).hashCode().toLong()

    private fun findPage(ocr: PdfOcr.Result, stem: String): Int? {
        val probe = stem.replace(Regex("""\s"""), "").take(16)
        if (probe.length < 6) return null
        for (i in ocr.pages.indices) {
            val page = ocr.pages[i].replace(Regex("""\s"""), "")
            if (page.contains(probe)) return i
        }
        // 退化：用前 8 个字找
        val short = probe.take(8)
        for (i in ocr.pages.indices) {
            if (ocr.pages[i].replace(Regex("""\s"""), "").contains(short)) return i
        }
        return null
    }

    /** 题干行下方 → 下一题之前 的矩形（OCR 像素坐标）。 */
    private fun cropRect(ocr: PdfOcr.Result, page: Int, stem: String): android.graphics.Rect? {
        val lines = ocr.pageLines.getOrNull(page) ?: return null
        if (lines.isEmpty()) return null
        val probe = stem.replace(Regex("""\s"""), "").take(14)
        if (probe.length < 6) return null
        val stemLine = lines.firstOrNull { it.text.replace(Regex("""\s"""), "").contains(probe.take(8)) } ?: return null
        val startY = (if (stemLine.bottom > 0) stemLine.bottom else stemLine.top + 40) + 6
        val nextQ = lines
            .filter { it.top > startY + 24 && Regex("""^\s*\d{1,3}\s*[.、．]""").containsMatchIn(it.text) }
            .minByOrNull { it.top }
        val pageBottom = lines.maxOf { if (it.bottom > 0) it.bottom else it.top }
        val endY = (nextQ?.top?.minus(6) ?: pageBottom + 40)
        if (endY - startY < 120) return null
        val maxRight = lines.maxOf { if (it.right > 0) it.right else it.left + 400 }
        return android.graphics.Rect(0, startY, maxRight + 20, endY)
    }

    /** 把 OCR 像素坐标裁成位图，并换算成渲染比例。 */
    private fun renderBand(renderer: PdfRenderer, band: Band, ocr: PdfOcr.Result): Bitmap? {
        val kOcr = ocrScale(ocr, band.page)
        if (kOcr <= 0f) return null
        return renderCrop(renderer, band.page, band.top / kOcr, band.bottom / kOcr)
    }

    private fun ocrScale(ocr: PdfOcr.Result, page: Int): Float =
        ocr.pageScales.getOrNull(page)?.takeIf { it > 0f } ?: 2.0f

    /** 按 PDF 点坐标裁一条横幅（整页宽）。 */
    private fun renderCrop(renderer: PdfRenderer, page: Int, topPt: Float, bottomPt: Float): Bitmap? {
        renderer.openPage(page).use { p ->
            var width = (p.width * CROP_SCALE).toInt().coerceAtLeast(1)
            var height = (p.height * CROP_SCALE).toInt().coerceAtLeast(1)
            if (width > MAX_WIDTH) {
                val k = MAX_WIDTH.toFloat() / width
                width = MAX_WIDTH
                height = (height * k).toInt()
            }
            val full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(full).drawColor(Color.WHITE)
            p.render(full, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            val k = width.toFloat() / p.width
            val t = (topPt * k).toInt().coerceIn(0, height - 2)
            val b = (bottomPt * k).toInt().coerceIn(t + 2, height)
            val band = Bitmap.createBitmap(full, 0, t, width, b - t)
            if (band !== full) full.recycle()
            return band
        }
    }
}
