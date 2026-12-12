package com.quizhub.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import java.io.File

/** 题目配图的本地存储与解码。图片复制到 filesDir/images，随应用数据一起保存。 */
object Images {

    fun dir(ctx: Context): File {
        val d = File(ctx.filesDir, "images")
        if (!d.exists()) d.mkdirs()
        return d
    }

    /** 把相册/文件选择器里的图片复制进来，返回绝对路径。 */
    fun saveFromUri(ctx: Context, uri: Uri): String? {
        return try {
            val target = File(dir(ctx), "img_${System.currentTimeMillis()}_${(0..99).random()}.jpg")
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { out -> input.copyTo(out) }
            } ?: return null
            target.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun load(path: String, maxPx: Int = 1400): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxPx || bounds.outHeight / sample > maxPx) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
                inSampleSize = sample
            })
        } catch (e: Exception) {
            null
        }
    }

    /** 下载网络图片（Markdown 题库里的图片地址），返回本地路径；失败返回 null。 */
    fun download(ctx: Context, url: String): String? {
        if (url.isBlank()) return null
        if (!url.startsWith("http", ignoreCase = true)) return null
        var lastErr: Exception? = null
        for (attempt in 0 until 3) {
            try {
                val r = downloadOnce(url, ctx)
                if (r != null) return r
            } catch (e: Exception) {
                lastErr = e
            }
            try { Thread.sleep(400L * (attempt + 1)) } catch (e: InterruptedException) { }
        }
        return null
    }

    private fun downloadOnce(url: String, ctx: Context): String? {
        return try {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 QuizHub")
            conn.instanceFollowRedirects = true
            if (conn.responseCode !in 200..299) return null
            val ext = when {
                url.contains(".png", true) -> "png"
                url.contains(".webp", true) -> "webp"
                else -> "jpg"
            }
            val target = File(dir(ctx), "md_${System.currentTimeMillis()}_${(0..999).random()}.$ext")
            conn.inputStream.use { input -> target.outputStream().use { out -> input.copyTo(out) } }
            conn.disconnect()
            if (target.length() > 0) target.absolutePath else null
        } catch (e: Exception) {
            null
        }
    }

    /** 把字节存成本地图片文件，返回路径。 */
    fun saveBytes(ctx: Context, bytes: ByteArray, ext: String = "jpg"): String? {
        return try {
            val target = File(dir(ctx), "img_${System.currentTimeMillis()}_${(0..999).random()}.$ext")
            target.outputStream().use { it.write(bytes) }
            target.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    /** 本地图片 → data: URI（导出 JSON 时嵌入，换设备也能看图）。 */
    fun toDataUri(path: String): String? {
        if (path.isBlank()) return null
        val f = File(path)
        if (!f.exists() || f.length() <= 0) return null
        return try {
            val ext = f.extension.lowercase().ifBlank { "jpeg" }
            val b64 = android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)
            "data:image/$ext;base64,$b64"
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 把题库里的图片来源解析成本地路径：
     * - data: URI → 解码存文件
     * - http(s) → 下载
     * - 本地路径 → 存在就原样返回
     */
    fun resolve(ctx: Context, ref: String): String {
        if (ref.isBlank()) return ""
        if (ref.startsWith("data:image", true)) {
            return try {
                val b64 = ref.substringAfter("base64,", "")
                val ext = when {
                    ref.contains("png", true) -> "png"
                    ref.contains("webp", true) -> "webp"
                    else -> "jpg"
                }
                saveBytes(ctx, android.util.Base64.decode(b64, android.util.Base64.DEFAULT), ext) ?: ""
            } catch (e: Exception) {
                ""
            }
        }
        if (ref.startsWith("http", true)) return download(ctx, ref) ?: ""
        return if (File(ref).exists()) ref else ""
    }

    /** 批量解析图片（并行下载，同一地址只下一次），返回 地址→本地路径。 */
    fun resolveAll(ctx: Context, refs: List<String>): Map<String, String> {
        val out = java.util.concurrent.ConcurrentHashMap<String, String>()
        val uniq = refs.filter { it.isNotBlank() }.distinct()
        if (uniq.isEmpty()) return out
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(threads)
        try {
            val futures = uniq.map { ref -> pool.submit { out[ref] = resolve(ctx, ref) } }
            futures.forEach { it.get() }
        } catch (e: Exception) {
            // 个别图片失败不影响导入
        } finally {
            pool.shutdown()
        }
        return out
    }

    /**
     * 一张图里并排画了 A/B/C/D 四个小图（图形推理常见）时，按空白列切成 count 段。
     * 返回切好的本地图片路径；切不出来返回空列表。
     */
    fun splitComposite(ctx: Context, path: String, count: Int = 4): List<String> {
        if (path.isBlank()) return emptyList()
        val src = load(path, 2000) ?: return emptyList()
        return try {
            // 先找「横向空白带」把图分成若干行：有些题图里上面是题干图形序列，下面是 A~D 选项
            val bands = inkBands(src)
            // 只挑「够高」的条带，跳过底下那行 A B C D 字母；选项通常在最下面
            val strong = bands.filter { it[1] - it[0] >= src.height * 0.18f }
            val region = if (strong.size >= 2) strong.last() else intArrayOf(0, src.height)
            val y0 = region[0]
            val bh = region[1] - region[0]
            if (bh < 20) return emptyList()
            val strip = Bitmap.createBitmap(src, 0, y0, src.width, bh)

            val w = strip.width
            val h = strip.height
            val pixels = IntArray(w * h)
            strip.getPixels(pixels, 0, w, 0, 0, w, h)
            val ink = BooleanArray(w)
            for (x in 0 until w) {
                var hit = false
                var y = 0
                while (y < h) {
                    val c = pixels[y * w + x]
                    val lum = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                    if (lum < 235) { hit = true; break }
                    y += 2
                }
                ink[x] = hit
            }

            // 优先用「竖线边框」切：图形题的选项框通常有完整竖边
            val dark = BooleanArray(w)
            for (x in 0 until w) {
                var cnt = 0
                var total = 0
                var y = 0
                while (y < h) {
                    val c = pixels[y * w + x]
                    val lum = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                    if (lum < 120) cnt++
                    total++
                    y += 1
                }
                dark[x] = total > 0 && cnt.toFloat() / total > 0.85f
            }
            val borderCols = ArrayList<Int>()
            var bx = 0
            while (bx < w) {
                if (dark[bx]) {
                    val s = bx
                    while (bx < w && dark[bx]) bx++
                    borderCols.add((s + bx - 1) / 2)
                } else bx++
            }
            val cuts = ArrayList<Int>()
            if (borderCols.size >= count + 1) {
                // 去掉最外两条边框，取中间 count-1 条作切点
                val inner = borderCols.subList(1, borderCols.size - 1)
                val step = inner.size.toFloat() / (count - 1)
                for (k in 1 until count) {
                    cuts.add(inner[((k - 1) * step).toInt().coerceIn(0, inner.size - 1)])
                }
                val bandsLeft = borderCols.first()
                val bandsRight = borderCols.last()
                if (bandsRight - bandsLeft > count * 20) {
                    // 用边框内区域重新裁，避免把外框算进去
                    val innerBmp = Bitmap.createBitmap(strip, bandsLeft, 0, bandsRight - bandsLeft, h)
                    strip.recycle()
                    return splitByCuts(ctx, innerBmp, cuts.map { it - bandsLeft }, count)
                }
            }
            var x = 0
            val gaps = ArrayList<IntArray>()
            while (x < w) {
                if (!ink[x]) {
                    val s = x
                    while (x < w && !ink[x]) x++
                    gaps.add(intArrayOf(s, x - s))
                } else x++
            }
            if (gaps.size >= count - 1) {
                cuts.addAll(gaps.sortedByDescending { it[1] }.take(count - 1).map { it[0] + it[1] / 2 }.sorted())
            } else {
                // 没有足够空白列（图连在一起）就等分
                for (k in 1 until count) cuts.add(w * k / count)
            }
            val bounds = ArrayList<Int>()
            bounds.add(0); bounds.addAll(cuts); bounds.add(w)

            val out = ArrayList<String>()
            for (i in 0 until count) {
                val x0 = bounds[i]
                val x1 = bounds[i + 1]
                if (x1 - x0 < 10) return emptyList()
                val part = Bitmap.createBitmap(strip, x0, 0, x1 - x0, h)
                val file = File(dir(ctx), "opt_${System.currentTimeMillis()}_${i}_${(0..999).random()}.jpg")
                file.outputStream().use { part.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                part.recycle()
                out.add(file.absolutePath)
            }
            strip.recycle()
            out
        } catch (e: Exception) {
            emptyList()
        } finally {
            src.recycle()
        }
    }

    /** 按给定切点把图切成 count 段。 */
    private fun splitByCuts(ctx: Context, bmp: Bitmap, cuts: List<Int>, count: Int): List<String> {
        val w = bmp.width
        val h = bmp.height
        val pts = ArrayList<Int>()
        pts.add(0); pts.addAll(cuts); pts.add(w)
        val out = ArrayList<String>()
        for (i in 0 until count) {
            val x0 = pts[i]
            val x1 = pts[i + 1]
            if (x1 - x0 < 10) { bmp.recycle(); return emptyList() }
            val part = Bitmap.createBitmap(bmp, x0, 0, x1 - x0, h)
            val file = File(dir(ctx), "opt_${System.currentTimeMillis()}_${i}_${(0..999).random()}.jpg")
            file.outputStream().use { part.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            part.recycle()
            out.add(file.absolutePath)
        }
        bmp.recycle()
        return out
    }

    /** 找出「有内容」的横向条带（按整行空白切分）。 */
    private fun inkBands(bmp: Bitmap): List<IntArray> {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val rowInk = BooleanArray(h)
        for (y in 0 until h) {
            var hit = false
            var x = 0
            while (x < w) {
                val c = pixels[y * w + x]
                val lum = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                if (lum < 235) { hit = true; break }
                x += 2
            }
            rowInk[y] = hit
        }
        val bands = ArrayList<IntArray>()
        var y = 0
        while (y < h) {
            if (rowInk[y]) {
                val s = y
                while (y < h && rowInk[y]) y++
                if (y - s >= 16) bands.add(intArrayOf(s, y))
            } else y++
        }
        return bands
    }
    fun delete(path: String) {
        if (path.isBlank()) return
        try {
            File(path).takeIf { it.exists() }?.delete()
        } catch (e: Exception) {
            // 删不掉就算了，最多留个孤儿文件
        }
    }
}
