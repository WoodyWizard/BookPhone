package com.bookphone.app.data.translate

import com.bookphone.app.data.booktranslate.OpenAiCompatClient
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.ChapterFrictionEntity
import com.bookphone.app.data.db.PassageRewriteEntity
import com.bookphone.app.data.prefs.AiTranslatorConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

enum class SimplifyLevel(val code: String, val label: String, val instruction: String) {
    B1(
        code = "B1",
        label = "Clear B1",
        instruction = "Rewrite into clear, natural intermediate (B1) English using everyday vocabulary and shorter sentences. Preserve 100% of plot details, dialogue, names, and emotional tone without summarizing."
    ),
    B2(
        code = "B2",
        label = "Smooth B2",
        instruction = "Rewrite into smooth, modern upper-intermediate (B2) English, replacing archaic or rare C2 vocabulary and dense syntax while keeping the author's voice, plot, and nuance intact."
    )
}

/**
 * On-the-fly "Brain-Tired" Page Simplifier & reading friction telemetry tracker.
 * Caches rewritten paragraphs permanently in Room (passage_rewrites) so reopening a page is instant.
 */
class PassageSimplifier(
    private val database: BookPhoneDatabase
) {
    private val companionDao = database.companionDao()

    suspend fun simplifyBlocks(
        bookId: Long,
        chapterIndex: Int,
        blocks: List<Pair<Int, String>>, // (blockIndex, rawText)
        level: SimplifyLevel,
        config: AiTranslatorConfig
    ): Result<Map<Int, String>> = withContext(Dispatchers.IO) {
        if (blocks.isEmpty()) return@withContext Result.success(emptyMap())

        val resultMap = linkedMapOf<Int, String>()
        val missing = mutableListOf<Triple<Int, String, String>>() // blockIndex, rawText, cacheKey

        for ((blockIdx, text) in blocks) {
            if (text.length < 18) {
                resultMap[blockIdx] = text
                continue
            }
            val key = cacheKey(bookId, chapterIndex, level.code, text)
            val cached = companionDao.getPassageRewrite(key)
            if (cached != null && cached.simplifiedText.isNotBlank()) {
                resultMap[blockIdx] = cached.simplifiedText
            } else {
                missing.add(Triple(blockIdx, text, key))
            }
        }

        if (missing.isEmpty()) {
            return@withContext Result.success(resultMap)
        }

        if (!config.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("Configure your AI API key in Settings to use on-the-fly page simplification.")
            )
        }

        val systemPrompt = buildString {
            appendLine("You are a literary reading assistant helping a tired English learner read smoothly.")
            appendLine(level.instruction)
            appendLine("Strict formatting rules:")
            appendLine("- Input blocks are labeled [P1], [P2], ...")
            appendLine("- Return the rewritten blocks using the EXACT same [P1], [P2], ... labels.")
            appendLine("- Never omit sentences, never add commentary or markdown fences.")
        }

        val userPrompt = buildString {
            appendLine("Rewrite these passages into ${level.label} English:")
            missing.forEachIndexed { i, (_, txt, _) ->
                append("[P").append(i + 1).append("] ").appendLine(txt)
            }
        }

        val completionRes = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.2,
            maxRetries = 2
        )

        val raw = completionRes.getOrElse { return@withContext Result.failure(it) }
        val parsed = parseLabeledBlocks(raw, missing.size)

        missing.forEachIndexed { idx, (blockIdx, origText, key) ->
            val simplified = parsed.getOrNull(idx)?.trim().orEmpty().ifBlank { origText }
            resultMap[blockIdx] = simplified
            if (simplified != origText) {
                companionDao.upsertPassageRewrite(
                    PassageRewriteEntity(
                        cacheKey = key,
                        bookId = bookId,
                        chapterIndex = chapterIndex,
                        level = level.code,
                        simplifiedText = simplified,
                        modelId = config.modelId
                    )
                )
            }
        }

        Result.success(resultMap)
    }

    suspend fun recordChapterLookup(bookId: Long, chapterIndex: Int, chapterWordEstimate: Int = 2000) {
        withContext(Dispatchers.IO) {
            val cur = companionDao.getChapterFriction(bookId, chapterIndex)
            val next = ChapterFrictionEntity(
                bookId = bookId,
                chapterIndex = chapterIndex,
                wordsRead = maxOf(cur?.wordsRead ?: 0, chapterWordEstimate.coerceAtLeast(100)),
                lookupCount = (cur?.lookupCount ?: 0) + 1
            )
            companionDao.upsertChapterFriction(next)
        }
    }

    companion object {
        fun cacheKey(bookId: Long, chapterIndex: Int, level: String, text: String): String {
            val input = "$bookId|$chapterIndex|$level|${text.trim()}"
            val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }

        internal fun parseLabeledBlocks(raw: String, expectedCount: Int): List<String> {
            val regex = Regex("\\[P(\\d+)]\\s*")
            val matches = regex.findAll(raw).toList()
            if (matches.isNotEmpty()) {
                val out = MutableList(expectedCount) { "" }
                for (i in matches.indices) {
                    val num = matches[i].groupValues[1].toIntOrNull() ?: continue
                    val start = matches[i].range.last + 1
                    val end = if (i + 1 < matches.size) matches[i + 1].range.first else raw.length
                    if (num in 1..expectedCount) {
                        out[num - 1] = raw.substring(start, end).trim()
                    }
                }
                if (out.any { it.isNotBlank() }) return out
            }
            val split = raw.trim().split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
            return List(expectedCount) { idx -> split.getOrElse(idx) { "" } }
        }
    }
}
