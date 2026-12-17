package com.bookphone.app.data.notes

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.bookphone.app.data.db.QuoteHighlightEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

enum class QuoteCardTheme(
    val label: String,
    val bgTop: Int,
    val bgBottom: Int,
    val frameColor: Int,
    val quoteTextColor: Int,
    val secondaryColor: Int,
    val accentColor: Int,
    val noteBgColor: Int
) {
    WARM_PAPER(
        label = "Warm Paper",
        bgTop = 0xFFFAF6EE.toInt(),
        bgBottom = 0xFFF1E7D6.toInt(),
        frameColor = 0x339C6644,
        quoteTextColor = 0xFF1F1C19.toInt(),
        secondaryColor = 0xFF6B6258.toInt(),
        accentColor = 0xFFB85D3B.toInt(),
        noteBgColor = 0x16B85D3B
    ),
    MIDNIGHT_INK(
        label = "Midnight Ink",
        bgTop = 0xFF1C1F26.toInt(),
        bgBottom = 0xFF12141A.toInt(),
        frameColor = 0x38E2A83B,
        quoteTextColor = 0xFFF2ECE2.toInt(),
        secondaryColor = 0xFFA59D92.toInt(),
        accentColor = 0xFFE2A83B.toInt(),
        noteBgColor = 0x1EE2A83B
    ),
    SAGE_FOLIO(
        label = "Sage Folio",
        bgTop = 0xFFEEF4EE.toInt(),
        bgBottom = 0xFFDFEAE0.toInt(),
        frameColor = 0x3A4A8C64,
        quoteTextColor = 0xFF1B2A22.toInt(),
        secondaryColor = 0xFF536A5C.toInt(),
        accentColor = 0xFF3E7D58.toInt(),
        noteBgColor = 0x183E7D58
    ),
    ROSE_DUSK(
        label = "Rose Dusk",
        bgTop = 0xFF2D2229.toInt(),
        bgBottom = 0xFF1E161C.toInt(),
        frameColor = 0x3DD47A8A,
        quoteTextColor = 0xFFF7ECEF.toInt(),
        secondaryColor = 0xFFB89EA6.toInt(),
        accentColor = 0xFFDF8B9B.toInt(),
        noteBgColor = 0x20DF8B9B
    );

    companion object {
        fun recommendedFor(marker: HighlightMarkerColor): QuoteCardTheme = when (marker) {
            HighlightMarkerColor.AMBER -> WARM_PAPER
            HighlightMarkerColor.SAGE -> SAGE_FOLIO
            HighlightMarkerColor.SKY -> MIDNIGHT_INK
            HighlightMarkerColor.ROSE -> ROSE_DUSK
        }
    }
}

/**
 * Renders high-resolution (1080 x 1350, 4:5 editorial portrait) shareable quote image cards
 * completely offline using Android Canvas + StaticLayout with subtle paper grain, double hairline
 * framing, adaptive serif typography, optional personal margin note, and book colophon.
 */
object QuoteCardGenerator {

    const val CARD_WIDTH = 1080
    const val CARD_HEIGHT = 1350

    fun renderBitmap(
        quote: QuoteHighlightEntity,
        theme: QuoteCardTheme,
        includeNote: Boolean = true,
        width: Int = CARD_WIDTH,
        height: Int = CARD_HEIGHT
    ): Bitmap {
        val scale = width / CARD_WIDTH.toFloat()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // 1. Rich editorial vertical gradient backdrop
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width * 0.25f, height.toFloat(),
                theme.bgTop, theme.bgBottom, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // 2. Subtle deterministic paper grain dots for tactile print warmth
        val grainPaint = Paint().apply {
            color = if (theme == QuoteCardTheme.WARM_PAPER || theme == QuoteCardTheme.SAGE_FOLIO) {
                0x0A000000
            } else {
                0x0BFFFFFF
            }
        }
        var seed = (quote.quoteText.hashCode() * 31 + theme.ordinal * 997).toLong()
        val grainStep = (18f * scale).coerceAtLeast(8f).toInt()
        var gy = grainStep
        while (gy < height) {
            var gx = grainStep
            while (gx < width) {
                seed = (seed * 6364136223846793005L + 1442695040888963407L)
                val jitterX = ((seed ushr 16) % grainStep).toInt()
                val jitterY = ((seed ushr 24) % grainStep).toInt()
                val radius = if ((seed and 3L) == 0L) 1.35f * scale else 0.85f * scale
                canvas.drawCircle(
                    (gx + abs(jitterX)).toFloat(),
                    (gy + abs(jitterY)).toFloat(),
                    radius,
                    grainPaint
                )
                gx += grainStep
            }
            gy += grainStep
        }

        // 3. Double editorial border frame
        val outerPad = 48f * scale
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * scale
            color = theme.frameColor
        }
        canvas.drawRoundRect(
            RectF(outerPad, outerPad, width - outerPad, height - outerPad),
            26f * scale,
            26f * scale,
            framePaint
        )

        val contentLeft = 104f * scale
        val contentWidth = (width - contentLeft * 2f).toInt().coerceAtLeast(100)

        // 4. Marker accent bar + decorative opening quotation glyph
        val marker = HighlightMarkerColor.fromKey(quote.colorKey)
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = marker.ribbonHex.toInt()
        }
        canvas.drawRoundRect(
            RectF(contentLeft, 108f * scale, contentLeft + 88f * scale, 117f * scale),
            5f * scale,
            5f * scale,
            accentPaint
        )

        val quoteGlyphPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentColor
            alpha = 90
            textSize = 148f * scale
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("\u201C", contentLeft - 8f * scale, 250f * scale, quoteGlyphPaint)

        // 5. Adaptive serif quote typography (auto-scales gracefully for short aphorisms vs long paragraphs)
        val cleanQuote = quote.quoteText.trim().take(680)
        val hasNote = includeNote && quote.noteText.isNotBlank()
        val maxQuoteHeight = (if (hasNote) 560f else 740f) * scale

        var quoteSizeSp = when {
            cleanQuote.length <= 95 -> 56f
            cleanQuote.length <= 190 -> 48f
            cleanQuote.length <= 320 -> 42f
            cleanQuote.length <= 460 -> 37f
            else -> 33f
        }
        lateinit var quoteLayout: StaticLayout
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.quoteTextColor
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        }
        while (quoteSizeSp >= 26f) {
            quotePaint.textSize = quoteSizeSp * scale
            quoteLayout = StaticLayout.Builder.obtain(cleanQuote, 0, cleanQuote.length, quotePaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(10f * scale, 1.24f)
                .setIncludePad(false)
                .build()
            if (quoteLayout.height <= maxQuoteHeight) break
            quoteSizeSp -= 2.5f
        }

        // Vertically balance quote + optional margin note inside the central canvas zone
        val noteClean = if (hasNote) quote.noteText.trim().take(240) else ""
        var noteLayout: StaticLayout? = null
        val noteBoxPad = 24f * scale
        if (hasNote) {
            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = theme.secondaryColor
                textSize = 27f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
            }
            noteLayout = StaticLayout.Builder.obtain(
                noteClean,
                0,
                noteClean.length,
                notePaint,
                (contentWidth - noteBoxPad * 2 - 14f * scale).toInt().coerceAtLeast(80)
            )
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(5f * scale, 1.18f)
                .setIncludePad(false)
                .build()
        }

        val noteBlockHeight = noteLayout?.let { it.height + noteBoxPad * 2 + 26f * scale } ?: 0f
        val totalCenterBlockHeight = quoteLayout.height + (if (hasNote) 38f * scale + noteBlockHeight else 0f)
        val centerZoneTop = 265f * scale
        val centerZoneBottom = height - 250f * scale
        val startY = (centerZoneTop + ((centerZoneBottom - centerZoneTop - totalCenterBlockHeight) * 0.42f))
            .coerceAtLeast(centerZoneTop)

        canvas.save()
        canvas.translate(contentLeft, startY)
        quoteLayout.draw(canvas)
        canvas.restore()

        // 6. Optional personal margin-note callout box
        if (noteLayout != null) {
            val noteTop = startY + quoteLayout.height + 40f * scale
            val boxBottom = (noteTop + noteLayout.height + noteBoxPad * 2 + 24f * scale)
                .coerceAtMost(centerZoneBottom + 16f * scale)
            val noteBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = theme.noteBgColor }
            val boxRect = RectF(contentLeft, noteTop, contentLeft + contentWidth, boxBottom)
            canvas.drawRoundRect(boxRect, 18f * scale, 18f * scale, noteBgPaint)

            // Thin marker left ribbon on note box
            canvas.drawRoundRect(
                RectF(contentLeft, noteTop + 14f * scale, contentLeft + 6f * scale, boxBottom - 14f * scale),
                3f * scale,
                3f * scale,
                accentPaint
            )

            val noteLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = theme.accentColor
                textSize = 20f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                letterSpacing = 0.08f
            }
            canvas.drawText("MARGIN NOTE", contentLeft + noteBoxPad + 8f * scale, noteTop + noteBoxPad + 12f * scale, noteLabelPaint)

            canvas.save()
            canvas.translate(contentLeft + noteBoxPad + 8f * scale, noteTop + noteBoxPad + 28f * scale)
            noteLayout.draw(canvas)
            canvas.restore()
        }

        // 7. Footer hairline + Book Title, Author, Chapter & BookPhone colophon
        val footerDividerY = height - 206f * scale
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.frameColor
            strokeWidth = 1.6f * scale
        }
        canvas.drawLine(contentLeft, footerDividerY, contentLeft + contentWidth, footerDividerY, dividerPaint)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.quoteTextColor
            textSize = 31f * scale
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val titleText = quote.bookTitle.trim().take(52)
        canvas.drawText(titleText, contentLeft, footerDividerY + 54f * scale, titlePaint)

        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.secondaryColor
            textSize = 24f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val chPart = quote.chapterTitle.ifBlank { "Ch. ${quote.chapterIndex + 1}" }.take(34)
        val metaLine = buildList {
            if (quote.bookAuthor.isNotBlank()) add(quote.bookAuthor.trim())
            if (chPart.isNotBlank()) add(chPart)
        }.joinToString(" · ")
        canvas.drawText(metaLine.take(64), contentLeft, footerDividerY + 94f * scale, metaPaint)

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentColor
            alpha = 195
            textSize = 21f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.09f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("BOOKPHONE", contentLeft + contentWidth, footerDividerY + 94f * scale, brandPaint)

        return bmp
    }

    suspend fun saveCardPngToUri(
        context: Context,
        uri: Uri,
        quote: QuoteHighlightEntity,
        theme: QuoteCardTheme,
        includeNote: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bmp = renderBitmap(quote, theme, includeNote)
            try {
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    check(bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG compression failed" }
                } ?: error("Cannot open PNG destination")
            } finally {
                bmp.recycle()
            }
        }
    }

    suspend fun shareCardPng(
        context: Context,
        quote: QuoteHighlightEntity,
        theme: QuoteCardTheme,
        includeNote: Boolean
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "exports/quote_cards").apply { mkdirs() }
            val outFile = File(dir, "bookphone_quote_${quote.id}_${System.currentTimeMillis()}.png")
            val bmp = renderBitmap(quote, theme, includeNote)
            try {
                FileOutputStream(outFile).use { fos ->
                    check(bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)) { "PNG compression failed" }
                }
            } finally {
                bmp.recycle()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share Quote Card").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            outFile
        }
    }
}
