package com.bookphone.app.data.booktranslate

import android.content.Context
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.BookLoader
import com.bookphone.app.data.parser.CoverGenerator
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.prefs.AiTranslatorConfig
import com.bookphone.app.data.prefs.BookTranslationStyle
import com.bookphone.app.data.smartlib.BookFingerprint
import com.bookphone.app.data.smartlib.LibraryIntelligence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.coroutineContext

enum class BookTransformMode(val label: String, val shortBadge: String) {
    RU_TO_EN("Translate to English", "AI EN"),
    SIMPLIFY_EN_B2("Adapt to Smooth B2 English", "Adapted B2"),
    SIMPLIFY_EN_B1("Adapt to Clear B1 English", "Adapted B1")
}

enum class AdaptiveCefrTier(val label: String, val instruction: String) {
    B1(
        "B1 Entry",
        "Write in approachable, crystal-clear B1 English with common everyday vocabulary and crisp sentences so the reader settles effortlessly into the book's world. Never omit or summarize events."
    ),
    B1_PLUS(
        "B1+ Bridge",
        "Write in smooth B1+ English, introducing natural idioms and expressive adjectives while keeping sentence structure clean and easy to follow. Never omit or summarize."
    ),
    B2(
        "B2 Fluent",
        "Write in fluent modern upper-intermediate (B2) English with natural literary cadence, rich dialogue, and vivid verbs while avoiding archaic jargon."
    ),
    B2_PLUS(
        "B2+ Rich",
        "Write in nuanced B2+/C1 literary English with atmospheric imagery, varied sentence rhythm, and authentic idioms preserving the author's voice."
    ),
    C1(
        "C1 Literary",
        "Write in full, idiomatic literary C1 English preserving every metaphor, subtext, stylistic flourish, and character voice from the original."
    )
}

enum class TranslationPhase(val label: String) {
    PREPARING("Reading source..."),
    BUILDING_GLOSSARY("Building glossary..."),
    TRANSLATING("Translating chapters..."),
    BUILDING_EPUB("Building English EPUB..."),
    COMPLETED("Edition ready"),
    FAILED("Translation failed"),
    CANCELLED("Cancelled")
}

data class BookTranslationJobState(
    val sourceBookId: Long,
    val sourceTitle: String,
    val author: String,
    val coverPath: String?,
    val colorSeed: Int,
    val modelId: String,
    val style: BookTranslationStyle,
    val transformMode: BookTransformMode = BookTransformMode.RU_TO_EN,
    val currentCefrTier: String = "",
    val phase: TranslationPhase = TranslationPhase.PREPARING,
    val currentChapter: Int = 0,
    val totalChapters: Int = 0,
    val completedChunks: Int = 0,
    val totalChunks: Int = 0,
    val progress: Float = 0f,
    val currentChapterTitle: String = "",
    val livePreviewSnippet: String = "",
    val resultBookId: Long? = null,
    val resultTitle: String? = null,
    val errorMessage: String? = null,
    val startedAtMillis: Long = System.currentTimeMillis()
) {
    val isActive: Boolean
        get() = phase == TranslationPhase.PREPARING ||
            phase == TranslationPhase.BUILDING_GLOSSARY ||
            phase == TranslationPhase.TRANSLATING ||
            phase == TranslationPhase.BUILDING_EPUB
}

class BookTranslationManager(
    private val context: Context,
    private val database: BookPhoneDatabase,
    private val appScope: CoroutineScope
) {
    private val _jobs = MutableStateFlow<Map<Long, BookTranslationJobState>>(emptyMap())
    val jobs: StateFlow<Map<Long, BookTranslationJobState>> = _jobs.asStateFlow()

    private val runningCoroutines = mutableMapOf<Long, Job>()

    private data class TranslatableChunk(
        val chapterIndex: Int,
        val chapterTitle: String,
        val blockIndices: List<Int>,
        val blocks: List<DocBlock>
    )

    fun startTranslation(
        sourceBook: BookEntity,
        config: AiTranslatorConfig,
        style: BookTranslationStyle = config.style,
        mode: BookTransformMode = BookTransformMode.RU_TO_EN,
        bilingualInline: Boolean = true
    ) {
        if (!config.isConfigured) {
            updateJob(sourceBook.id) {
                BookTranslationJobState(
                    sourceBookId = sourceBook.id,
                    sourceTitle = sourceBook.title,
                    author = sourceBook.authorNormalized,
                    coverPath = sourceBook.coverPath,
                    colorSeed = sourceBook.coverColorSeed,
                    modelId = config.modelId,
                    style = style,
                    transformMode = mode,
                    phase = TranslationPhase.FAILED,
                    errorMessage = "Add an API key and model in Settings first."
                )
            }
            return
        }

        // Do not double-start if already running
        if (_jobs.value[sourceBook.id]?.isActive == true) return

        val initialState = BookTranslationJobState(
            sourceBookId = sourceBook.id,
            sourceTitle = sourceBook.title,
            author = sourceBook.authorNormalized,
            coverPath = sourceBook.coverPath,
            colorSeed = sourceBook.coverColorSeed,
            modelId = config.modelId,
            style = style,
            transformMode = mode,
            phase = TranslationPhase.PREPARING,
            progress = 0.02f
        )
        _jobs.update { it + (sourceBook.id to initialState) }

        val job = appScope.launch(Dispatchers.IO) {
            try {
                executeTranslation(sourceBook, config, style, mode, bilingualInline)
            } catch (_: CancellationException) {
                updateJob(sourceBook.id) { cur ->
                    cur.copy(phase = TranslationPhase.CANCELLED)
                }
            } catch (t: Throwable) {
                updateJob(sourceBook.id) { cur ->
                    cur.copy(
                        phase = TranslationPhase.FAILED,
                        errorMessage = t.localizedMessage ?: t.message ?: "Unknown translation error"
                    )
                }
            } finally {
                synchronized(runningCoroutines) {
                    runningCoroutines.remove(sourceBook.id)
                }
            }
        }
        synchronized(runningCoroutines) {
            runningCoroutines[sourceBook.id] = job
        }
    }

    fun cancelTranslation(sourceBookId: Long) {
        synchronized(runningCoroutines) {
            runningCoroutines.remove(sourceBookId)?.cancel()
        }
        updateJob(sourceBookId) { cur ->
            if (cur.isActive) cur.copy(phase = TranslationPhase.CANCELLED) else cur
        }
    }

    fun dismissJob(sourceBookId: Long) {
        if (_jobs.value[sourceBookId]?.isActive == true) return
        _jobs.update { it - sourceBookId }
    }

    private suspend fun executeTranslation(
        sourceBook: BookEntity,
        config: AiTranslatorConfig,
        style: BookTranslationStyle,
        mode: BookTransformMode,
        bilingualInline: Boolean
    ) {
        coroutineContext.ensureActive()
        val doc = BookLoader.loadDocument(context, sourceBook)
        if (doc.chapters.isEmpty()) {
            throw IllegalStateException("No readable chapters found to process.")
        }

        // Compute reader's historical lookup friction for Adaptive B1->C1 calibration
        val frictionRows = runCatching { database.companionDao().getFrictionForBook(sourceBook.id) }
            .getOrDefault(emptyList())
        val avgLookupPerThousand = if (frictionRows.isNotEmpty()) {
            val totalLookups = frictionRows.sumOf { it.lookupCount }
            val totalWords = frictionRows.sumOf { it.wordsRead }.coerceAtLeast(1000)
            (totalLookups * 1000f) / totalWords.toFloat()
        } else {
            0f
        }

        // Step 1: Build translation chunks across all chapters (~1200 words per chunk)
        val chunks = buildChunks(doc)
        val totalChunks = chunks.size.coerceAtLeast(1)

        updateJob(sourceBook.id) { cur ->
            cur.copy(
                phase = TranslationPhase.BUILDING_GLOSSARY,
                totalChapters = doc.chapters.size,
                totalChunks = totalChunks,
                progress = 0.05f
            )
        }

        // Step 2: Build title + glossary (skip title translation when adapting an English book!)
        val openingSample = doc.chapters.asSequence()
            .flatMap { it.blocks.asSequence() }
            .mapNotNull { blockTextForSample(it) }
            .take(28)
            .joinToString("\n")
            .take(4500)

        val (translatedTitle, glossaryText) = if (mode == BookTransformMode.RU_TO_EN) {
            buildTitleAndGlossary(
                sourceTitle = sourceBook.title,
                author = sourceBook.authorNormalized,
                openingSample = openingSample,
                config = config
            )
        } else {
            val suffix = if (mode == BookTransformMode.SIMPLIFY_EN_B1) " (Clear B1)" else " (Smooth B2)"
            "${sourceBook.title}$suffix" to ""
        }

        updateJob(sourceBook.id) { cur ->
            cur.copy(
                phase = TranslationPhase.TRANSLATING,
                resultTitle = translatedTitle,
                progress = 0.09f,
                livePreviewSnippet = "Edition: $translatedTitle"
            )
        }

        // Prepare mutable chapter structures for transformed output
        val translatedBlocksByChapter = doc.chapters.map { ch -> ch.blocks.toMutableList() }
        val translatedChapterTitles = doc.chapters.map { it.title }.toMutableList()
        val translatedTitleDone = BooleanArray(doc.chapters.size)

        var trailingContext = ""
        val totalChapters = doc.chapters.size.coerceAtLeast(1)

        for ((chunkIdx, chunk) in chunks.withIndex()) {
            coroutineContext.ensureActive()
            val chIdx = chunk.chapterIndex
            val adaptiveTier = if (mode == BookTransformMode.RU_TO_EN && style == BookTranslationStyle.ADAPTIVE_RAMP) {
                computeAdaptiveCefrTier(chIdx, totalChapters, avgLookupPerThousand)
            } else {
                null
            }
            val systemPrompt = buildSystemPrompt(style, mode, glossaryText, adaptiveTier)

            updateJob(sourceBook.id) { cur ->
                cur.copy(
                    phase = TranslationPhase.TRANSLATING,
                    currentChapter = chIdx + 1,
                    currentChapterTitle = chunk.chapterTitle,
                    currentCefrTier = adaptiveTier?.label ?: when (mode) {
                        BookTransformMode.SIMPLIFY_EN_B1 -> "Clear B1"
                        BookTransformMode.SIMPLIFY_EN_B2 -> "Smooth B2"
                        BookTransformMode.RU_TO_EN -> style.label
                    },
                    completedChunks = chunkIdx,
                    progress = 0.09f + 0.85f * (chunkIdx.toFloat() / totalChunks.toFloat())
                )
            }

            // Translate chapter title once per chapter (only for RU->EN mode)
            if (mode == BookTransformMode.RU_TO_EN && !translatedTitleDone[chIdx] && chunk.chapterTitle.isNotBlank()) {
                translatedTitleDone[chIdx] = true
                val titleRes = OpenAiCompatClient.chatCompletion(
                    baseUrl = config.baseUrl,
                    apiKey = config.apiKey,
                    model = config.modelId,
                    systemPrompt = "Translate this single chapter title into natural English. Return ONLY the translated title, no quotes or extra text.",
                    userPrompt = chunk.chapterTitle,
                    temperature = 0.2
                ).getOrNull()
                if (!titleRes.isNullOrBlank()) {
                    translatedChapterTitles[chIdx] = titleRes.lines().first().trim().trim('"', '«', '»')
                }
            }

            val numberedInput = buildNumberedChunkPrompt(chunk.blocks, trailingContext, mode)
            val completion = OpenAiCompatClient.chatCompletion(
                baseUrl = config.baseUrl,
                apiKey = config.apiKey,
                model = config.modelId,
                systemPrompt = systemPrompt,
                userPrompt = numberedInput,
                temperature = 0.25
            ).getOrThrow()

            val mappedParagraphs = parseNumberedOutput(completion, chunk.blocks.size)
            chunk.blockIndices.forEachIndexed { localIdx, origBlockIdx ->
                val translatedStr = mappedParagraphs.getOrNull(localIdx)?.trim().orEmpty()
                if (translatedStr.isNotEmpty()) {
                    translatedBlocksByChapter[chIdx][origBlockIdx] = applyTranslationToBlock(
                        original = chunk.blocks[localIdx],
                        translatedText = translatedStr
                    )
                }
            }

            val lastTranslated = mappedParagraphs.lastOrNull { it.isNotBlank() }.orEmpty()
            trailingContext = extractLastTwoSentences(lastTranslated)
            val preview = mappedParagraphs.firstOrNull { it.length > 24 }
                ?: lastTranslated

            updateJob(sourceBook.id) { cur ->
                cur.copy(
                    completedChunks = chunkIdx + 1,
                    progress = 0.09f + 0.85f * ((chunkIdx + 1).toFloat() / totalChunks.toFloat()),
                    livePreviewSnippet = preview.take(180)
                )
            }
        }

        // Step 3: Build 1:1 original paragraph source map for offline "Peek Original" in Reader!
        val sourceMap = mutableMapOf<Int, Map<Int, String>>()
        doc.chapters.forEachIndexed { chIdx, origCh ->
            val paraSources = mutableMapOf<Int, String>()
            var paraCounter = 0
            origCh.blocks.forEach { origBlk ->
                if (origBlk is DocBlock.Paragraph) {
                    paraSources[paraCounter] = origBlk.text
                    paraCounter++
                }
            }
            if (paraSources.isNotEmpty()) sourceMap[chIdx] = paraSources
        }

        // Step 4: Assemble valid English EPUB preserving cover, author, series, and source map!
        coroutineContext.ensureActive()
        updateJob(sourceBook.id) { cur ->
            cur.copy(
                phase = TranslationPhase.BUILDING_EPUB,
                progress = 0.96f
            )
        }

        val translatedChapters = doc.chapters.indices.map { idx ->
            BookChapter(
                index = idx,
                title = translatedChapterTitles[idx],
                blocks = translatedBlocksByChapter[idx].toList()
            )
        }
        val translatedDoc = BookDocument(
            title = translatedTitle,
            author = sourceBook.authorNormalized,
            language = "en",
            chapters = translatedChapters
        )

        val translatedDir = File(context.filesDir, "translated_books").apply { mkdirs() }
        val safeBase = translatedTitle.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(40).ifBlank { "book_${sourceBook.id}" }
        val epubFile = File(translatedDir, "${safeBase}_${sourceBook.id}_${System.currentTimeMillis()}.epub")

        val coverFile = sourceBook.coverPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        val coverBytes = coverFile?.readBytes()
        val coverMime = if (coverFile?.extension?.equals("webp", true) == true) "image/webp" else "image/jpeg"

        val annotationNote = buildString {
            when (mode) {
                BookTransformMode.RU_TO_EN -> append(
                    if (bilingualInline) "Bilingual EN + Original EPUB (${config.modelId}, ${style.label})."
                    else "AI English translation (${config.modelId}, ${style.label})."
                )
                BookTransformMode.SIMPLIFY_EN_B2 -> append("Bilingual Graded Smooth B2 English edition (${config.modelId}).")
                BookTransformMode.SIMPLIFY_EN_B1 -> append("Bilingual Graded Clear B1 English edition (${config.modelId}).")
            }
            if (sourceBook.title.isNotBlank()) append("\nOriginal: ${sourceBook.title}")
            if (sourceBook.annotation.isNotBlank()) append("\n\n${sourceBook.annotation.take(600)}")
        }

        EpubWriter.writeEpub(
            outputFile = epubFile,
            document = translatedDoc,
            seriesName = sourceBook.seriesName,
            seriesIndex = sourceBook.seriesIndex,
            annotation = annotationNote,
            coverBytes = coverBytes,
            coverMimeType = coverMime,
            sourceMap = sourceMap,
            bilingualInline = bilingualInline
        )

        val savedCoverPath = if (coverBytes != null) {
            CoverGenerator.saveCoverThumbnail(context, epubFile.absolutePath, coverBytes) ?: sourceBook.coverPath
        } else {
            null
        }

        val workGroup = sourceBook.workGroupId?.takeIf { it.isNotBlank() }
            ?: LibraryIntelligence.computeWorkGroupId(sourceBook)

        val newEntity = BookEntity(
            filePath = epubFile.absolutePath,
            isContentUri = false,
            rootId = 0L,
            fileName = epubFile.name,
            format = BookFormat.EPUB,
            fileSize = epubFile.length(),
            lastModified = epubFile.lastModified(),
            title = translatedTitle,
            authorRaw = sourceBook.authorNormalized,
            authorNormalized = sourceBook.authorNormalized,
            authorSortKey = sourceBook.authorSortKey,
            seriesName = sourceBook.seriesName,
            seriesIndex = sourceBook.seriesIndex,
            language = "en",
            annotation = annotationNote,
            coverPath = savedCoverPath,
            coverColorSeed = sourceBook.coverColorSeed,
            readingStatus = ReadingStatus.UNREAD,
            totalChapters = translatedChapters.size,
            addedAt = System.currentTimeMillis(),
            manualMetadata = true,
            isAiTranslated = true,
            sourceBookId = sourceBook.id,
            translatedByModel = config.modelId,
            bookFingerprint = BookFingerprint.compute(epubFile),
            workGroupId = workGroup,
            genres = sourceBook.genres,
            publicationYear = sourceBook.publicationYear,
            originalTitle = sourceBook.originalTitle ?: sourceBook.title,
            openingSnippet = sourceBook.openingSnippet,
            transformMode = mode.name
        )

        val insertedId = database.bookDao().insertBook(newEntity)

        updateJob(sourceBook.id) { cur ->
            cur.copy(
                phase = TranslationPhase.COMPLETED,
                progress = 1f,
                completedChunks = totalChunks,
                resultBookId = insertedId,
                resultTitle = translatedTitle
            )
        }
    }

    private fun buildChunks(doc: BookDocument): List<TranslatableChunk> {
        val out = mutableListOf<TranslatableChunk>()
        val targetMaxChars = 5500 // ~900-1200 words per chunk for crisp high-fidelity output

        for (chapter in doc.chapters) {
            var curIndices = mutableListOf<Int>()
            var curBlocks = mutableListOf<DocBlock>()
            var curChars = 0

            fun flush() {
                if (curBlocks.isNotEmpty()) {
                    out.add(TranslatableChunk(chapter.index, chapter.title, curIndices.toList(), curBlocks.toList()))
                    curIndices = mutableListOf()
                    curBlocks = mutableListOf()
                    curChars = 0
                }
            }

            chapter.blocks.forEachIndexed { idx, block ->
                val txt = blockTextForSample(block)
                if (txt.isNullOrBlank()) return@forEachIndexed
                if (curChars + txt.length > targetMaxChars && curBlocks.isNotEmpty()) {
                    flush()
                }
                curIndices.add(idx)
                curBlocks.add(block)
                curChars += txt.length
            }
            flush()
        }
        return out
    }

    private suspend fun buildTitleAndGlossary(
        sourceTitle: String,
        author: String,
        openingSample: String,
        config: AiTranslatorConfig
    ): Pair<String, String> {
        val prompt = """
            Book title: $sourceTitle
            Author: $author
            Opening excerpt:
            $openingSample

            Task:
            1. Line 1 must be: TITLE: <natural English translation of the book title>
            2. Lines 2+: a compact glossary (up to 15 lines) of recurring character names, places, and key terms in the form "Source -> English" for consistent translation across all chapters.
            Return ONLY those lines.
        """.trimIndent()

        val raw = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = "You are a professional literary translator preparing a concise translation glossary.",
            userPrompt = prompt,
            temperature = 0.2
        ).getOrNull().orEmpty()

        var translatedTitle = sourceTitle
        val glossaryLines = mutableListOf<String>()
        for (line in raw.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("TITLE:", ignoreCase = true)) {
                val cand = trimmed.substringAfter(':').trim().trim('"', '«', '»')
                if (cand.isNotBlank()) translatedTitle = cand
            } else if (trimmed.isNotEmpty() && !trimmed.startsWith("```")) {
                glossaryLines.add(trimmed)
            }
        }
        return translatedTitle to glossaryLines.take(16).joinToString("\n")
    }

    private fun buildSystemPrompt(
        style: BookTranslationStyle,
        mode: BookTransformMode,
        glossary: String,
        adaptiveTier: AdaptiveCefrTier?
    ): String {
        return buildString {
            when (mode) {
                BookTransformMode.RU_TO_EN -> {
                    appendLine("You are an expert literary book translator translating into English.")
                    appendLine(adaptiveTier?.instruction ?: style.promptInstruction)
                }
                BookTransformMode.SIMPLIFY_EN_B2 -> {
                    appendLine("You are an expert English literary editor creating a Graded Modern B2 edition of an English book.")
                    appendLine("Rewrite archaic, dense, or C2-level prose into clear, smooth modern B2 English while keeping 100% of plot, character voices, names, atmosphere, and dialogue intact without summarizing.")
                }
                BookTransformMode.SIMPLIFY_EN_B1 -> {
                    appendLine("You are an expert English literary editor creating an Accessible B1 Graded Reader edition of an English book.")
                    appendLine("Rewrite difficult vocabulary and complex clauses into clear, natural B1 English using everyday words and crisp sentences. Preserve every event, dialogue exchange, name, and emotional beat without summarizing.")
                }
            }
            appendLine("Strict rules:")
            appendLine("- The input contains numbered blocks formatted as [B1] text, [B2] text, etc.")
            appendLine("- Process EVERY block completely and accurately without omitting or summarizing anything.")
            appendLine("- Return the output blocks using the EXACT same [B1], [B2], ... markers, one block per marker.")
            appendLine("- Do NOT add explanations, notes, or markdown code fences.")
            if (glossary.isNotBlank()) {
                appendLine()
                appendLine("Consistent glossary (use these exact spellings):")
                appendLine(glossary)
            }
        }
    }

    private fun buildNumberedChunkPrompt(
        blocks: List<DocBlock>,
        trailingContext: String,
        mode: BookTransformMode
    ): String {
        return buildString {
            if (trailingContext.isNotBlank()) {
                appendLine("Previous output context (DO NOT repeat this, use only for continuity):")
                appendLine(trailingContext)
                appendLine()
            }
            val verb = if (mode == BookTransformMode.RU_TO_EN) {
                "Translate the following blocks into English:"
            } else {
                "Adapt the following English blocks to the target reading level:"
            }
            appendLine(verb)
            blocks.forEachIndexed { idx, block ->
                val text = blockTextForSample(block).orEmpty()
                append("[B").append(idx + 1).append("] ").appendLine(text)
            }
        }
    }

    companion object {
        /**
         * Computes the target CEFR tier along the Adaptive B1 -> C1 difficulty curve.
         * Smoothly ramps from B1 (opening chapters) through B2 (mid-book) to C1 (climax/ending),
         * automatically easing down 1 tier if the reader's historical lookup friction is high (>18 lookups/1k words).
         */
        fun computeAdaptiveCefrTier(
            chapterIndex: Int,
            totalChapters: Int,
            avgLookupsPerThousandWords: Float = 0f
        ): AdaptiveCefrTier {
            val fraction = if (totalChapters <= 1) 0.5f else (chapterIndex.toFloat() / (totalChapters - 1).toFloat()).coerceIn(0f, 1f)
            var tierIndex = when {
                fraction < 0.16f -> 0 // B1
                fraction < 0.36f -> 1 // B1+
                fraction < 0.62f -> 2 // B2
                fraction < 0.84f -> 3 // B2+
                else -> 4             // C1
            }
            if (avgLookupsPerThousandWords >= 22f) {
                tierIndex = (tierIndex - 1).coerceAtLeast(0)
            }
            return AdaptiveCefrTier.entries[tierIndex]
        }
    }

    internal fun parseNumberedOutput(rawOutput: String, expectedCount: Int): List<String> {
        val markerRegex = Regex("\\[B(\\d+)]\\s*")
        val matches = markerRegex.findAll(rawOutput).toList()
        if (matches.isNotEmpty()) {
            val result = MutableList(expectedCount) { "" }
            for (i in matches.indices) {
                val num = matches[i].groupValues[1].toIntOrNull() ?: continue
                val start = matches[i].range.last + 1
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else rawOutput.length
                val slice = rawOutput.substring(start, end).trim()
                if (num in 1..expectedCount) {
                    result[num - 1] = slice
                }
            }
            if (result.any { it.isNotBlank() }) return result
        }

        // Graceful fallback if model omitted [Bn] markers: split by double newlines
        val fallback = rawOutput.trim().split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        return if (fallback.size == expectedCount) {
            fallback
        } else {
            List(expectedCount) { idx ->
                when {
                    idx < fallback.size -> fallback[idx]
                    else -> ""
                }
            }
        }
    }

    private fun blockTextForSample(block: DocBlock): String? = when (block) {
        is DocBlock.Heading -> block.text
        is DocBlock.Paragraph -> block.text
        is DocBlock.Quote -> block.text
        is DocBlock.Poem -> block.lines.joinToString("\n")
        is DocBlock.Image, DocBlock.Divider -> null
    }

    private fun applyTranslationToBlock(original: DocBlock, translatedText: String): DocBlock = when (original) {
        is DocBlock.Heading -> original.copy(text = translatedText)
        is DocBlock.Paragraph -> DocBlock.Paragraph(
            text = translatedText,
            spans = emptyList(),
            isFirstAfterHeading = original.isFirstAfterHeading
        )
        is DocBlock.Quote -> DocBlock.Quote(text = translatedText, attribution = original.attribution)
        is DocBlock.Poem -> DocBlock.Poem(lines = translatedText.lines().filter { it.isNotBlank() })
        else -> original
    }

    private fun extractLastTwoSentences(text: String): String {
        val trimmed = text.trim()
        if (trimmed.length <= 240) return trimmed
        return trimmed.takeLast(240).substringAfter(' ', trimmed.takeLast(200))
    }

    private fun updateJob(sourceBookId: Long, transform: (BookTranslationJobState) -> BookTranslationJobState) {
        _jobs.update { current ->
            val existing = current[sourceBookId] ?: return@update current
            current + (sourceBookId to transform(existing))
        }
    }
}
