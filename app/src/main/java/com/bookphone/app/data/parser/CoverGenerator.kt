package com.bookphone.app.data.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

object CoverGenerator {

    private const val TARGET_MAX_WIDTH = 420
    private const val TARGET_MAX_HEIGHT = 640

    fun coversDir(context: Context): File {
        return File(context.filesDir, "covers").apply { mkdirs() }
    }

    fun saveCoverThumbnail(context: Context, key: String, rawBytes: ByteArray): String? {
        if (rawBytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while ((bounds.outWidth / sampleSize) > TARGET_MAX_WIDTH * 2 ||
                (bounds.outHeight / sampleSize) > TARGET_MAX_HEIGHT * 2
            ) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return null

            val scaled = scaleDownIfNeeded(decoded)
            if (scaled !== decoded) decoded.recycle()

            val outFile = File(coversDir(context), "${sha1Short(key)}.webp")
            saveBitmapAsWebp(scaled, outFile)
            scaled.recycle()
            outFile.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun saveCoverBitmap(context: Context, key: String, bitmap: Bitmap): String? {
        return try {
            val scaled = scaleDownIfNeeded(bitmap)
            val outFile = File(coversDir(context), "${sha1Short(key)}.webp")
            saveBitmapAsWebp(scaled, outFile)
            if (scaled !== bitmap) scaled.recycle()
            outFile.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    private fun scaleDownIfNeeded(src: Bitmap): Bitmap {
        val ratio = minOf(
            TARGET_MAX_WIDTH.toFloat() / src.width.coerceAtLeast(1),
            TARGET_MAX_HEIGHT.toFloat() / src.height.coerceAtLeast(1),
            1f
        )
        if (ratio >= 0.98f) return src
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    @Suppress("DEPRECATION")
    private fun saveBitmapAsWebp(bitmap: Bitmap, outFile: File) {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(format, 82, fos)
        }
    }

    private fun sha1Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }
}
