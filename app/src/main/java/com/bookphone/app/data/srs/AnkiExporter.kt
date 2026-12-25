package com.bookphone.app.data.srs

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.bookphone.app.data.db.VocabCardEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AnkiExporter {

    fun formatAnkiTsv(cards: List<VocabCardEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("#separator:tab")
        sb.appendLine("#html:true")
        sb.appendLine("#deck:BookPhone")
        sb.appendLine("#notetype:Basic")
        sb.appendLine("#tags column:3")

        for (card in cards) {
            val frontParts = mutableListOf<String>()
            val wordHtml = "<b>${escapeHtml(card.displayWord)}</b>" +
                if (card.ipa.isNotBlank()) " <span style=\"color:#777\">${escapeHtml(card.ipa)}</span>" else ""
            frontParts.add(wordHtml)
            if (card.contextSentence.isNotBlank()) {
                val highlighted = highlightWordInSentence(card.contextSentence, card.displayWord)
                frontParts.add("<br><br><i style=\"color:#555\">$highlighted</i>")
            }

            val backParts = mutableListOf<String>()
            val posPrefix = if (card.partOfSpeech.isNotBlank()) "<i>(${escapeHtml(card.partOfSpeech)})</i> " else ""
            if (card.contextualTranslation.isNotBlank()) {
                backParts.add("$posPrefix<b>${escapeHtml(card.contextualTranslation)}</b>")
                if (card.contextualNuance.isNotBlank()) {
                    backParts.add("<br><span style=\"color:#444\">${escapeHtml(card.contextualNuance)}</span>")
                }
                if (card.translation.isNotBlank() &&
                    !card.translation.equals(card.contextualTranslation, ignoreCase = true)
                ) {
                    backParts.add("<br><small style=\"color:#777\">Dict: ${escapeHtml(card.translation)}</small>")
                }
            } else {
                backParts.add("$posPrefix${escapeHtml(card.translation)}")
            }
            if (card.sentenceTranslation.isNotBlank()) {
                backParts.add("<br><br><span style=\"color:#555\">${escapeHtml(card.sentenceTranslation)}</span>")
            }
            if (card.bookTitle.isNotBlank()) {
                backParts.add("<br><small style=\"color:#888\">${escapeHtml(card.bookTitle)}</small>")
            }

            val tags = buildList {
                add("BookPhone")
                if (card.bookTitle.isNotBlank()) {
                    val safeTag = card.bookTitle
                        .replace(Regex("[^\\p{L}\\p{N}]+"), "_")
                        .trim('_')
                        .take(36)
                    if (safeTag.isNotEmpty()) add(safeTag)
                }
            }.joinToString(" ")

            val front = sanitizeTsvField(frontParts.joinToString(""))
            val back = sanitizeTsvField(backParts.joinToString(""))
            sb.append(front).append('\t').append(back).append('\t').append(tags).append('\n')
        }
        return sb.toString()
    }

    fun writeExportFile(context: Context, cards: List<VocabCardEntity>): Pair<File, Uri> {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT).format(Date())
        val outFile = File(exportsDir, "BookPhone_Anki_$stamp.tsv")
        outFile.writeText(formatAnkiTsv(cards), Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        return outFile to uri
    }

    private fun highlightWordInSentence(sentence: String, word: String): String {
        val escaped = escapeHtml(sentence)
        val target = escapeHtml(word)
        if (target.isBlank()) return escaped
        val regex = Regex("(?i)\\b${Regex.escape(target)}\\b")
        return regex.replaceFirst(escaped, "<b>$0</b>")
    }

    private fun escapeHtml(raw: String): String {
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    private fun sanitizeTsvField(raw: String): String {
        return raw.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ')
    }
}
