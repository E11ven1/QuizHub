package com.quizhub.app.data

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

/**
 * PDF 读取（pdfbox-android）：
 * - 文字层探测（矢量 PDF 一秒内判定失败）
 * - 按页取文本
 * - 读目录（outline / 书签）
 */
object PdfText {

    class NoTextLayerException(val chars: Int) :
        Exception("这个 PDF 没有文字层（前两页只有 $chars 个字符）")

    /** 目录条目：标题 + 起始页（0 起）。 */
    data class OutlineEntry(val title: String, val pageIndex: Int)

    fun init(ctx: Context) {
        PDFBoxResourceLoader.init(ctx.applicationContext)
    }

    /** 抽样探测结果：抽样页数 + 这些页里的可见字符数。 */
    data class Probe(val chars: Int, val pages: Int)

    /**
     * 判断是不是「文字版 PDF」：抽首页/中间/末页三页看字符密度。
     * 只看前两页不够——有些矢量 PDF 前两页有页眉文字，正文全是图形。
     */
    fun probe(file: File): Probe {
        PDDocument.load(file).use { doc ->
            val total = doc.numberOfPages
            if (total <= 0) return Probe(0, 0)
            val sample = when {
                total <= 3 -> (1..total).toList()
                else -> listOf(1, total / 2, total)
            }
            var chars = 0
            for (p in sample) {
                chars += extractPages(doc, p, p).replace(Regex("""\s"""), "").length
            }
            return Probe(chars, sample.size)
        }
    }

    fun probeChars(file: File): Int {
        PDDocument.load(file).use { doc ->
            val end = minOf(2, doc.numberOfPages)
            if (end <= 0) return 0
            return extractPages(doc, 1, end).replace(Regex("""\s"""), "").length
        }
    }

    fun extract(file: File): String {
        PDDocument.load(file).use { doc ->
            if (doc.numberOfPages <= 0) return ""
            return extractPages(doc, 1, doc.numberOfPages)
        }
    }

    fun pageTexts(file: File): List<String> = PDDocument.load(file).use { pageTexts(it) }

    fun pageCount(file: File): Int = PDDocument.load(file).use { it.numberOfPages }

    fun pageTexts(doc: PDDocument): List<String> {
        val out = ArrayList<String>(doc.numberOfPages)
        for (i in 1..doc.numberOfPages) {
            out.add(extractPages(doc, i, i))
        }
        return out
    }

    fun outline(file: File): List<OutlineEntry> = PDDocument.load(file).use { outlineOf(it) }

    fun outlineOf(doc: PDDocument): List<OutlineEntry> {
        val result = ArrayList<OutlineEntry>()
        val catalog = doc.documentCatalog ?: return result
        val root: PDDocumentOutline = catalog.documentOutline ?: return result
        walk(doc, root.children(), result)
        return result
    }

    private fun walk(doc: PDDocument, items: Iterable<PDOutlineItem>?, out: MutableList<OutlineEntry>) {
        if (items == null) return
        for (item in items) {
            val title = item.title?.trim().orEmpty()
            val page = pageIndexOf(doc, item)
            if (title.isNotEmpty() && page >= 0) {
                out.add(OutlineEntry(title, page))
            }
            walk(doc, item.children(), out)
        }
    }

    private fun pageIndexOf(doc: PDDocument, item: PDOutlineItem): Int {
        val dest = item.destination ?: return -1
        return try {
            if (dest is PDPageDestination) {
                val page = dest.page ?: return -1
                doc.pages.indexOf(page)
            } else {
                -1
            }
        } catch (e: Exception) {
            -1
        }
    }

    private fun extractPages(doc: PDDocument, start: Int, end: Int): String {
        val stripper = PDFTextStripper()
        stripper.startPage = start
        stripper.endPage = end
        stripper.sortByPosition = true
        return stripper.getText(doc)
    }
}
