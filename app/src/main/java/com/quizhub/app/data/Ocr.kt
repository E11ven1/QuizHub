package com.quizhub.app.data

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions

/**
 * 离线文字识别（ML Kit 中文模型，本地模型，不需要联网）。
 *
 * 每个线程复用一个 recognizer：创建 client 本身要几百毫秒，复用它才能把整本 PDF 的识别压到可接受时间。
 */
object Ocr {

    data class Line(val text: String, val top: Int, val left: Int, val bottom: Int = 0, val right: Int = 0)

    private val local = ThreadLocal<TextRecognizer?>()

    private fun recognizer(): TextRecognizer? {
        var r = local.get()
        if (r == null) {
            r = try {
                TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            } catch (e: Exception) {
                null
            }
            local.set(r)
        }
        return r
    }

    /** 识别图片中的文字；失败或没有文字时回调空串。 */
    fun recognize(bitmap: Bitmap, onDone: (String) -> Unit) {
        recognizeLines(bitmap) { lines ->
            onDone(lines.joinToString("\n") { it.text })
        }
    }

    /** 识别并保留每行坐标，便于按版面还原行序。回调在主线程。 */
    fun recognizeLines(bitmap: Bitmap, onDone: (List<Line>) -> Unit) {
        val recognizer = recognizer()
        if (recognizer == null) {
            onDone(emptyList())
            return
        }
        try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    val lines = ArrayList<Line>()
                    for (block in result.textBlocks) {
                        for (line in block.lines) {
                            val box = line.boundingBox
                            lines.add(Line(line.text, box?.top ?: 0, box?.left ?: 0, box?.bottom ?: 0, box?.right ?: 0))
                        }
                    }
                    onDone(lines)
                }
                .addOnFailureListener { onDone(emptyList()) }
        } catch (e: Exception) {
            onDone(emptyList())
        }
    }

    /**
     * 同步识别：只能在后台线程调用（回调落在主线程，主线程被占用会超时）。
     * PDF 逐页识别走这个入口。
     */
    fun recognizeSync(bitmap: Bitmap, timeoutSec: Long = 60): List<Line> {
        val latch = java.util.concurrent.CountDownLatch(1)
        var lines: List<Line> = emptyList()
        recognizeLines(bitmap) { result ->
            lines = result
            latch.countDown()
        }
        latch.await(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
        return lines
    }
}
