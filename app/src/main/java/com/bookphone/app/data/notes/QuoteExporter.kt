package com.bookphone.app.data.notes

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.bookphone.app.data.db.QuoteHighlightEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports colored quotes & margin notes into:
 * 1. Obsidian / Notion ready Markdown (.md) with YAML frontmatter, book/chapter grouping,
 *    marker badges, blockquotes, and callout-style margin commentary.
 * 2. Anki-ready UTF-8 TSV deck (.tsv) with #separator:tab + #html:true headers so desktop
 *    Anki and AnkiDroid import cleanly in one tap.
 */
object QuoteExporter {

    fun buildObsidianMarkdown(
        highlights: List<QuoteHighlightEntity>,
        documentTitle: String = "BookPhone Reading Highlights"
    ): String {
        val isoDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val uniqueBooks = highlights.map { it.bookTitle }.distinct()
        val sb = StringBuilder()

        // YAML frontmatter (cleanly parsed by Obsidian Properties & Notion Markdown import)
        sb.appendLine("---")
        sb.appendLine("title: \"${escapeYaml(documentTitle)}\"")
        if (uniqueBooks.size == 1) {
            val single = highlights.first()
            sb.appendLine("book: \"${escapeYaml(single.bookTitle)}\"")
            sb.appendLine("author: \"${escapeYaml(single.bookAuthor)}\"")
        } else {
            sb.appendLine("books_count: ${uniqueBooks.size}")
        }
        sb.appendLine("highlights_count: ${highlights.size}")
        sb.appendLine("exported_at: $isoDate")
        sb.appendLine("tags:")
        sb.appendLine("  - bookphone")
        sb.appendLine("  - reading-notes")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# $documentTitle")
        sb.appendLine()

        if (highlights.isEmpty()) {
            sb.appendLine("_No highlights yet._")
            return sb.toString()
        }

        val groupedByBook = highlights.groupBy { it.bookTitle to it.bookAuthor }
        for ((bookPair, bookItems) in groupedByBook) {
            val (title, author) = bookPair
            sb.appendLine("## $title")
            if (author.isNotBlank()) {
                sb.appendLine("_by ${author}_")
            }
            sb.appendLine()

            val ordered = bookItems.sortedWith(
                compareBy<QuoteHighlightEntity> { it.chapterIndex }
                    .thenBy { it.blockIndex }
                    .thenBy { it.createdAt }
            )
            var lastChapterHeader: String? = null
            for (item in ordered) {
                val chHeader = item.chapterTitle.ifBlank { "Chapter ${item.chapterIndex + 1}" }
                if (chHeader != lastChapterHeader) {
                    sb.appendLine("### $chHeader")
                    sb.appendLine()
                    lastChapterHeader = chHeader
                }
                val marker = HighlightMarkerColor.fromKey(item.colorKey)
                val dateLabel = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(item.updatedAt))
                sb.appendLine("**[${marker.markdownTag}]** · $dateLabel")
                item.quoteText.trim().lines().forEach { line ->
                    sb.appendLine("> ${line.trim()}")
                }
                if (item.noteText.isNotBlank()) {
                    sb.appendLine(">")
                    sb.appendLine("> **Margin Note:** ${item.noteText.trim().replace("\n", " ")}")
                }
                val tagList = parseTags(item.tags)
                if (tagList.isNotEmpty()) {
                    sb.appendLine()
                    sb.appendLine(tagList.joinToString(" ") { "#${slugifyTag(it)}" })
                }
                sb.appendLine()
            }
        }
        return sb.toString().trimEnd() + "\n"
    }

    /**
     * Generates an Anki-importable UTF-8 TSV deck (Front \t Back \t Tags).
     * Includes #separator:tab and #html:true directives recognized by Anki 2.1.54+ & AnkiDroid.
     */
    fun buildAnkiTsv(highlights: List<QuoteHighlightEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("#separator:tab")
        sb.appendLine("#html:true")
        sb.appendLine("#tags column:3")
        for (item in highlights) {
            val marker = HighlightMarkerColor.fromKey(item.colorKey)
            val chLabel = item.chapterTitle.ifBlank { "Ch. ${item.chapterIndex + 1}" }
            val safeTitle = escapeHtml(item.bookTitle)
            val safeAuthor = escapeHtml(item.bookAuthor)
            val safeCh = escapeHtml(chLabel)
            val safeQuote = escapeHtml(item.quoteText.trim()).replace("\n", "<br>")
            val safeNote = escapeHtml(item.noteText.trim()).replace("\n", "<br>")

            val front = if (safeNote.isNotBlank()) {
                "<b>$safeTitle</b> ($safeAuthor · $safeCh)<br><br><i>Recall quote for note:</i> $safeNote"
            } else {
                "<b>$safeTitle</b> ($safeAuthor · $safeCh)<br><br><i>${marker.label} highlight</i>"
            }
            val colorHex = String.format(Locale.US, "#%06X", marker.ribbonHex and 0xFFFFFFL)
            val back = buildString {
                append("<div style=\"border-left:4px solid $colorHex;padding-left:10px;font-family:Georgia,serif;\">")
                append(safeQuote)
                append("</div>")
                if (safeNote.isNotBlank()) {
                    append("<br><div><b>Margin Note:</b> $safeNote</div>")
                }
                append("<br><small>$safeTitle - $safeAuthor ($safeCh)</small>")
            }

            val tagTokens = buildList {
                add("bookphone")
                add("quote")
                add("marker_${marker.key}")
                val bookSlug = slugifyTag(item.bookTitle).take(28)
                if (bookSlug.isNotBlank()) add(bookSlug)
                parseTags(item.tags).forEach { t ->
                    val s = slugifyTag(t)
                    if (s.isNotBlank()) add(s)
                }
            }.distinct().joinToString(" ")

            sb.append(cleanTsvCell(front))
            sb.append('\t')
            sb.append(cleanTsvCell(back))
            sb.append('\t')
            sb.appendLine(cleanTsvCell(tagTokens))
        }
        return sb.toString()
    }

    suspend fun writeTextToUri(context: Context, uri: Uri, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: error("Unable to open export file")
            }
        }

    suspend fun shareTextFile(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String,
        chooserTitle: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(dir, fileName)
            outFile.writeText(content, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    fun suggestedFileName(prefix: String, bookTitle: String?, extension: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val slug = bookTitle?.let { slugifyTag(it).take(28) }?.takeIf { it.isNotBlank() }
        return if (slug != null) "${prefix}_${slug}_$stamp.$extension" else "${prefix}_$stamp.$extension"
    }

    fun parseTags(raw: String): List<String> =
        raw.split(',', ';', '#')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    private fun slugifyTag(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{Nd}_-]+"), "_")
            .trim('_')

    private fun escapeYaml(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

    private fun cleanTsvCell(s: String): String =
        s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ')
}
