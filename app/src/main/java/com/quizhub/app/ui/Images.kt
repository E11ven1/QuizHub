package com.quizhub.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

    fun delete(path: String) {
        if (path.isBlank()) return
        try {
            File(path).takeIf { it.exists() }?.delete()
        } catch (e: Exception) {
            // 删不掉就算了，最多留个孤儿文件
        }
    }
}
