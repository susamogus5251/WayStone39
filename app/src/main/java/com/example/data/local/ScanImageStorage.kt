package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * App-private bounded JPEG storage for scanned parcel label snapshots.
 * Images stay in [Context.getFilesDir]/scan_images (zero storage permissions required)
 * and are flushed when the trip is archived or when stops/parcels are deleted.
 */
object ScanImageStorage {

    private const val DIR_NAME = "scan_images"
    private const val MAX_DIMENSION_PX = 1440
    private const val JPEG_QUALITY = 84

    fun imageDir(context: Context): File =
        File(context.applicationContext.filesDir, DIR_NAME)

    fun saveScanBitmap(context: Context, bitmap: Bitmap): String? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val dir = imageDir(context).apply { if (!exists()) mkdirs() }
        val file = File(dir, "ws_scan_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg")

        val maxSide = maxOf(bitmap.width, bitmap.height)
        val scaledBitmap = if (maxSide > MAX_DIMENSION_PX) {
            val scale = MAX_DIMENSION_PX.toFloat() / maxSide.toFloat()
            val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
            val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
            try {
                Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            } catch (_: OutOfMemoryError) {
                bitmap
            }
        } else {
            bitmap
        }

        return try {
            FileOutputStream(file).use { out ->
                val ok = scaledBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.flush()
                if (!ok) {
                    file.delete()
                    return null
                }
            }
            file.absolutePath
        } catch (_: Throwable) {
            runCatching { file.delete() }
            null
        } finally {
            if (scaledBitmap !== bitmap && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }
        }
    }

    fun imageExists(path: String): Boolean {
        if (path.isBlank()) return false
        return runCatching {
            val f = File(path)
            f.exists() && f.isFile && f.length() > 0L
        }.getOrDefault(false)
    }

    fun decodeBoundedBitmap(path: String, maxDim: Int = 1600): Bitmap? {
        if (!imageExists(path)) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxSide > 0 && maxSide / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize.coerceAtLeast(1)
            }
            try {
                BitmapFactory.decodeFile(path, opts)
            } catch (_: OutOfMemoryError) {
                opts.inSampleSize = (sampleSize * 2).coerceAtLeast(2)
                BitmapFactory.decodeFile(path, opts)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun deleteImageFile(context: Context, path: String): Boolean {
        if (path.isBlank()) return false
        return runCatching {
            val baseCanonical = imageDir(context).canonicalFile
            val targetCanonical = File(path).canonicalFile
            if (targetCanonical.parentFile == baseCanonical && targetCanonical.isFile) {
                targetCanonical.delete()
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun flushImagesForPaths(context: Context, paths: Collection<String>) {
        paths.asSequence()
            .filter { it.isNotBlank() }
            .distinct()
            .forEach { path -> deleteImageFile(context, path) }
    }

    fun flushUnreferencedImages(context: Context, referencedPaths: Set<String>) {
        val dir = imageDir(context)
        if (!dir.exists() || !dir.isDirectory) return
        val referencedCanonical = referencedPaths.mapNotNull { path ->
            if (path.isBlank()) null else runCatching { File(path).canonicalPath }.getOrNull()
        }.toHashSet()

        dir.listFiles()?.forEach { file ->
            if (file.isFile) {
                val canonical = runCatching { file.canonicalPath }.getOrNull()
                if (canonical == null || canonical !in referencedCanonical) {
                    runCatching { file.delete() }
                }
            }
        }
    }
}
