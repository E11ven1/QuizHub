package com.quizhub.app.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 矢量 PDF（没有文字层，例如粉笔导出）的导入方案：
 *
 * ① 系统 PdfRenderer 逐页渲染成图片
 * ② ML Kit 中文模型离线 OCR（多线程并行，每线程复用 recognizer）
 * ③ 按纵坐标聚行、横坐标排序拼行（片段之间补空格，答案表格才不会粘在一起）
 * ④ 二次精修：定位到末尾答案页后，用更高倍率重新识别，取「答案最全」的版本
 * ⑤ 交给 PdfBook.build：按目录分组、解析答案表、顺序回填
 */
object PdfOcr {

    private const val SCALE = 2.0f
    private const val MAX_WIDTH = 1600
    // 低端机 2 线程、旗舰机最多 6 线程，避免小内存机型被并发位图撑爆
    private val WORKERS = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
    private val MAX_IN_FLIGHT = WORKERS + 1

    /** 答案页的第二轮倍率：小字更清楚 */
    private val ANSWER_SCALES = floatArrayOf(2.6f, 3.2f, 4.0f)

    class Result(
        val pages: List<String>,
        val outline: List<OutlineEntry>,
        /** 每页的 OCR 行（含坐标），用于给图形题裁选项区域 */
        val pageLines: List<List<Ocr.Line>> = emptyList(),
        /** 每页渲染倍率（bitmap 宽 / PDF 页宽） */
        val pageScales: List<Float> = emptyList()
    )

    fun run(
        file: File,
        onProgress: (Int, Int) -> Unit,
        isCancelled: () -> Boolean
    ): Result {
        val pages: List<String>
        var answerFrom = 0
        var answerPages = 0
        var totalWork = 0
        var doneWork = 0
        var pageLinesOut: List<List<Ocr.Line>> = emptyList()
        var pageScalesOut: List<Float> = emptyList()

        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val total = renderer.pageCount
                val results = arrayOfNulls<String>(total)
                val linesByPage = arrayOfNulls<MutableList<Ocr.Line>>(total)
                val scales = FloatArray(total) { SCALE }
                pageLinesOut = emptyList()
                pageScalesOut = emptyList()
                val done = AtomicInteger(0)

                fun ocrRange(from: Int, to: Int, scale: Float, maxWidth: Int) {
                    val pool = Executors.newFixedThreadPool(WORKERS)
                    val permits = Semaphore(MAX_IN_FLIGHT)
                    for (i in from until to) {
                        if (isCancelled()) break
                        val rendered = try {
                            renderPage(renderer, i, scale, maxWidth)
                        } catch (e: Exception) {
                            null
                        }
                        val bitmap = rendered?.first
                        if (rendered != null) scales[i] = rendered.second
                        if (bitmap == null) {
                            results[i] = ""
                            val n = done.incrementAndGet()
                            onProgress(n, totalWork.coerceAtLeast(total))
                            continue
                        }
                        permits.acquire()
                        val index = i
                        pool.execute {
                            try {
                                val lines = Ocr.recognizeSync(bitmap)
                                linesByPage[index] = lines.toMutableList()
                                results[index] = assemble(lines)
                            } catch (e: Exception) {
                                results[index] = ""
                            } finally {
                                bitmap.recycle()
                                permits.release()
                                val n = done.incrementAndGet()
                                onProgress(n, totalWork.coerceAtLeast(total))
                            }
                        }
                    }
                    pool.shutdown()
                    pool.awaitTermination(30, TimeUnit.MINUTES)
                }

                try {
                    totalWork = total
                    ocrRange(0, total, SCALE, MAX_WIDTH)

                    // 定位答案页（末尾连续含答案区间的页面）
                    val snapshot = results.map { it ?: "" }
                    answerFrom = try {
                        PdfBook.findAnswerStart(snapshot)
                    } catch (e: Exception) {
                        total
                    }
                    answerPages = (total - answerFrom).coerceAtLeast(0)
                    if (answerPages in 1..20) {
                        totalWork = total + answerPages * ANSWER_SCALES.size
                        for ((round, sc) in ANSWER_SCALES.withIndex()) {
                            val before = results.map { it ?: "" }
                            done.set(total + answerPages * round)
                            ocrRange(answerFrom, total, sc, (MAX_WIDTH * 1.3f).toInt())
                            // 逐页保留「答案更多」的那版
                            for (i in answerFrom until total) {
                                val cand = results[i] ?: ""
                                val old = before.getOrElse(i) { "" }
                                if (answerScore(cand) > answerScore(old)) results[i] = cand
                                else results[i] = old
                            }
                        }
                    }
                } finally {
                    // 每轮内部已 shutdown
                }
                pages = results.map { it ?: "" }
                pageLinesOut = linesByPage.map { it ?: mutableListOf() }
                pageScalesOut = scales.toList()
            }
        }

        val outline = try {
            PdfText.outline(file)
        } catch (e: Exception) {
            emptyList()
        }
        return Result(pages, outline, pageLinesOut, pageScalesOut)
    }

    /**
     * 答案页的「信息量」评分：答案区间 + 字母越多越好。
     * 用最高倍率未必最好（可能识别出更多噪声），所以两轮都跑、逐页取高分版本。
     */
    private fun answerScore(text: String): Int {
        if (text.isBlank()) return 0
        val ranges = Regex("""\d{1,3}\s*[-~至]\s*\d{1,3}""").findAll(text).count()
        val letters = text.count { it in 'A'..'H' }
        return ranges * 8 + letters
    }

    /** 渲染某一页为位图（PdfRenderer 不是线程安全的，只在主循环里调用）。 */
    private fun renderPage(renderer: PdfRenderer, index: Int, scale: Float, maxWidth: Int): Pair<Bitmap, Float>? {
        renderer.openPage(index).use { page ->
            var width = (page.width * scale).toInt().coerceAtLeast(1)
            var height = (page.height * scale).toInt().coerceAtLeast(1)
            if (width > maxWidth) {
                val k = maxWidth.toFloat() / width
                width = maxWidth
                height = (height * k).toInt()
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(bitmap).drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bitmap to (width.toFloat() / page.width)
        }
    }

    /**
     * 按纵坐标聚行（容差 12px），行内按横坐标排序。
     * 片段之间补一个空格：答案表格里「1 A 2 B」这类内容，粘成「1A2B」就解析不出来了。
     */
    private fun assemble(lines: List<Ocr.Line>): String {
        if (lines.isEmpty()) return ""
        val sorted = lines.sortedWith(compareBy({ it.top }, { it.left }))
        val rows = ArrayList<MutableList<Ocr.Line>>()
        for (line in sorted) {
            val last = rows.lastOrNull()
            if (last == null) {
                rows.add(arrayListOf(line))
            } else {
                val anchor = last.first().top
                if (line.top - anchor <= 12) last.add(line) else rows.add(arrayListOf(line))
            }
        }
        val sb = StringBuilder()
        for (row in rows) {
            val ordered = row.sortedBy { it.left }
            val text = ordered.joinToString(" ") { it.text.trim() }.trim()
            if (text.isEmpty() || isHeaderOrFooter(text)) continue
            sb.append(text)
            sb.append('\n')
        }
        return sb.toString()
    }

    /** 页眉页脚 / 页码 / 组标题：混进正文会把上一题的选项或题干污染掉。 */
    private fun isHeaderOrFooter(text: String): Boolean {
        if (text.matches(Regex("""\d{1,4}"""))) return true
        if (text.matches(Regex("""第[一二三四五六七八九十百\d]+[组场](\s+第[一二三四五六七八九十百\d]+[组场])?"""))) return true
        if (text.matches(Regex("""[（(]?\d{1,4}[)）]?"""))) return true
        // 书名页眉：包含“题”且很短，且没有题号
        if (text.length <= 20 && (text.contains("600题") || text.endsWith("夸夸刷") || text.endsWith("专项提升"))) return true
        return false
    }
}
