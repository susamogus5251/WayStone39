package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object Code39Encoder {
    // 9-element bar/space pattern: 'n' = narrow, 'w' = wide; alternating bar, space, bar, space...
    private val CODE39_TABLE: Map<Char, String> = mapOf(
        '0' to "nnnwwnwnn", '1' to "wnnwnnnnw", '2' to "nnwwnnnnw", '3' to "wnwwnnnnn",
        '4' to "nnnwwnnnw", '5' to "wnnwwnnnn", '6' to "nnwwwnnnn", '7' to "nnnwnnwnw",
        '8' to "wnnwnnwnn", '9' to "nnwwnnwnn", 'A' to "wnnnnwnnw", 'B' to "nnwnnwnnw",
        'C' to "wnwnnwnnn", 'D' to "nnnnwwnnw", 'E' to "wnnnwwnnn", 'F' to "nnwnwwnnn",
        'G' to "nnnnnwwnw", 'H' to "wnnnnwwnn", 'I' to "nnwnnwwnn", 'J' to "nnnnwwwnn",
        'K' to "wnnnnnnww", 'L' to "nnwnnnnww", 'M' to "wnwnnnnwn", 'N' to "nnnnwnnww",
        'O' to "wnnnwnnwn", 'P' to "nnwnwnnwn", 'Q' to "nnnnnnwww", 'R' to "wnnnnnwwn",
        'S' to "nnwnnnwwn", 'T' to "nnnnwnwwn", 'U' to "wwnnnnnnw", 'V' to "nwwnnnnnw",
        'W' to "wwwnnnnnn", 'X' to "nwnnwnnnw", 'Y' to "wwnnwnnnn", 'Z' to "nwwnwnnnn",
        '-' to "nwnnnnwnw", '.' to "wwnnnnwnn", ' ' to "nwwnnnwnn", '$' to "nwnwnwnnn",
        '/' to "nwnwnnnwn", '+' to "nwnnnwnwn", '%' to "nnnwnwnwn", '*' to "nwnnwnwnn"
    )

    fun sanitizeCode39(raw: String): String {
        return raw.uppercase(Locale.ROOT).filter { it != '*' && CODE39_TABLE.containsKey(it) }
    }

    /**
     * Returns list of Pair(isBar, weightInUnits) where narrow=1, wide=3.
     */
    fun encodeBars(rawCode: String): List<Pair<Boolean, Int>> {
        val clean = sanitizeCode39(rawCode).ifEmpty { "0000000000000" }
        val full = "*$clean*"
        val segments = mutableListOf<Pair<Boolean, Int>>()
        full.forEachIndexed { idx, ch ->
            val pattern = CODE39_TABLE[ch] ?: return@forEachIndexed
            pattern.forEachIndexed { pIdx, widthChar ->
                val isBar = (pIdx % 2 == 0)
                val units = if (widthChar == 'w') 3 else 1
                segments.add(isBar to units)
            }
            // Inter-character narrow space
            if (idx < full.lastIndex) {
                segments.add(false to 1)
            }
        }
        return segments
    }

    fun renderLabelBitmap(
        code: String,
        recipientName: String,
        address: String,
        parcelType: String
    ): Bitmap {
        val cleanCode = sanitizeCode39(code).ifEmpty { "0000000000000" }
        val bars = encodeBars(cleanCode)
        val totalUnits = bars.sumOf { it.second }.coerceAtLeast(1)

        val width = 1080
        val height = 560
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#0A8759".toColorInt()
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawRoundRect(16f, 16f, width - 16f, height - 16f, 24f, 24f, borderPaint)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#0A8759".toColorInt()
            textSize = 28f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("WayStone39 • ${parcelType.uppercase(Locale.ROOT)}", 48f, 64f, headerPaint)

        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#131D1A".toColorInt()
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val displayRecipient = recipientName.ifBlank { "Destinatario" }.take(38)
        canvas.drawText(displayRecipient, 48f, 114f, namePaint)

        val addrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#374151".toColorInt()
            textSize = 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val displayAddress = address.ifBlank { "Indirizzo non specificato" }.take(52)
        canvas.drawText(displayAddress, 48f, 158f, addrPaint)

        val barAreaLeft = 64f
        val barAreaRight = width - 64f
        val barAreaTop = 196f
        val barAreaBottom = 420f
        val unitWidth = (barAreaRight - barAreaLeft) / totalUnits.toFloat()

        val barPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }

        var cursorX = barAreaLeft
        for ((isBar, units) in bars) {
            val w = units * unitWidth
            if (isBar) {
                canvas.drawRect(cursorX, barAreaTop, cursorX + w, barAreaBottom, barPaint)
            }
            cursorX += w
        }

        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 46f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.14f
        }
        canvas.drawText("*$cleanCode*", width / 2f, 488f, codePaint)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = "#6B7280".toColorInt()
            textSize = 22f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("CODE39 • WayStone39", width - 48f, 526f, footerPaint)

        return bitmap
    }

    fun saveBarcodePngToGallery(
        context: Context,
        code: String,
        recipientName: String,
        address: String,
        parcelType: String
    ): Uri? {
        val bitmap = renderLabelBitmap(code, recipientName, address, parcelType)
        val fileName = "WayStone39_${sanitizeCode39(code)}_${System.currentTimeMillis()}.png"

        try {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/WayStone39")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                val dir = File(context.filesDir, "barcodes").apply { mkdirs() }
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        } catch (_: Exception) {
            return null
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    fun shareBarcodePng(
        context: Context,
        code: String,
        recipientName: String,
        address: String,
        parcelType: String
    ) {
        val bitmap = renderLabelBitmap(code, recipientName, address, parcelType)
        val cacheDir = File(context.cacheDir, "barcodes").apply { mkdirs() }
        val file = File(cacheDir, "WayStone39_${sanitizeCode39(code)}.png")
        try {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } catch (_: Exception) {
            return
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "Codice CODE39: $code\nDestinatario: $recipientName\nIndirizzo: $address")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Condividi codice a barre CODE39").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: Exception) {
        }
    }
}
