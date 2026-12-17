package com.bookphone.app.data.translate

import com.bookphone.app.data.booktranslate.OpenAiCompatClient
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.ParagraphEditEntity
import com.bookphone.app.data.prefs.AiTranslatorConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ParagraphRepairPreset(
    val label: String,
    val instruction: String
) {
    NATURAL(
        "More Natural",
        "Rewrite this single English paragraph so it reads smoothly, idiomatically, and naturally like a well-edited novel, preserving every detail and emotional beat."
    ),
    FAITHFUL(
        "Closer to Original",
        "Re-translate or revise this single English paragraph so it faithfully captures every nuance, metaphor, and tone of the original source paragraph."
    ),
    SIMPLER_B1(
        "Simpler B1",
        "Rewrite this single paragraph into crystal-clear, accessible B1 English with everyday vocabulary and crisp sentences without omitting plot details."
    ),
    LITERARY(
        "Literary Polish",
        "Elevate this single English paragraph into vivid, atmospheric literary prose while preserving dialogue and meaning."
    )
}

/**
 * Single-Paragraph AI Repair & Manual Edit service.
 * Persists every refined paragraph permanently in Room (paragraph_edits) with 1-tap Restore.
 */
class ParagraphRepairService(
    private val database: BookPhoneDatabase
) {
    private val companionDao = database.companionDao()

    suspend fun repairWithAi(
        bookId: Long,
        chapterIndex: Int,
        blockIndex: Int,
        originalBeforeEdit: String,
        currentText: String,
        sourceText: String?,
        preset: ParagraphRepairPreset,
        customInstruction: String,
        config: AiTranslatorConfig
    ): Result<ParagraphEditEntity> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("Add your AI API key in Settings to re-translate or refine a paragraph with AI.")
            )
        }

        val systemPrompt = buildString {
            appendLine("You are an expert literary book editor & translator fixing ONE single paragraph.")
            appendLine(preset.instruction)
            if (customInstruction.isNotBlank()) {
                appendLine("Additional user instruction: ${customInstruction.trim()}")
            }
            appendLine("Strict rule: Return ONLY the revised English paragraph text. No quotes, labels, notes, or markdown.")
        }

        val userPrompt = buildString {
            if (!sourceText.isNullOrBlank()) {
                appendLine("Original source paragraph:")
                appendLine(sourceText)
                appendLine()
            }
            appendLine("Current English paragraph to refine:")
            appendLine(currentText)
        }

        val res = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.25,
            maxRetries = 2
        )

        val rewritten = res.getOrElse { return@withContext Result.failure(it) }
            .trim()
            .removeSurrounding("\"")
            .trim()
        if (rewritten.isBlank()) {
            return@withContext Result.failure(IllegalStateException("AI returned an empty paragraph."))
        }

        val entity = ParagraphEditEntity(
            bookId = bookId,
            chapterIndex = chapterIndex,
            blockIndex = blockIndex,
            originalText = originalBeforeEdit,
            editedText = rewritten,
            sourceText = sourceText,
            editKind = "AI_REWRITE",
            updatedAt = System.currentTimeMillis()
        )
        companionDao.upsertParagraphEdit(entity)
        Result.success(entity)
    }

    suspend fun saveManualEdit(
        bookId: Long,
        chapterIndex: Int,
        blockIndex: Int,
        originalBeforeEdit: String,
        editedText: String,
        sourceText: String?
    ): ParagraphEditEntity = withContext(Dispatchers.IO) {
        val clean = editedText.trim()
        val entity = ParagraphEditEntity(
            bookId = bookId,
            chapterIndex = chapterIndex,
            blockIndex = blockIndex,
            originalText = originalBeforeEdit,
            editedText = clean,
            sourceText = sourceText,
            editKind = "MANUAL",
            updatedAt = System.currentTimeMillis()
        )
        companionDao.upsertParagraphEdit(entity)
        entity
    }

    suspend fun restoreOriginal(bookId: Long, chapterIndex: Int, blockIndex: Int) {
        withContext(Dispatchers.IO) {
            companionDao.deleteParagraphEdit(bookId, chapterIndex, blockIndex)
        }
    }
}
