package com.bookphone.app.data.parser

/**
 * Recovers clean chapter boundaries for flat/poorly indexed TXT, FB2, EPUB, or PDF files
 * that originally parsed into 1-2 giant monolithic chapters.
 * Already well-structured books pass through untouched.
 */
object SmartChapterSplitter {

    private val CHAPTER_HEADING_REGEX = Regex(
        pattern = "^(?:chapter|part|book|act|section|prologue|epilogue|interlude|глава|часть|книга|пролог|эпилог|интерлюдия|действие)\\b.*$|" +
            "^(?:[IVXLCDM]{1,7}|\\d{1,3})[.)]?$",
        option = RegexOption.IGNORE_CASE
    )

    private const val MIN_CHARS_FOR_AUTO_SPLIT = 28_000
    private const val TARGET_FALLBACK_SECTION_CHARS = 14_000

    fun normalizeIfNeeded(document: BookDocument): BookDocument {
        if (document.chapters.size > 2) return document
        if (document.totalEstimatedChars < MIN_CHARS_FOR_AUTO_SPLIT) return document

        val allBlocks = document.chapters.flatMap { ch ->
            if (ch.blocks.isEmpty()) emptyList() else ch.blocks
        }
        if (allBlocks.size < 18) return document

        val headingIndices = mutableListOf<Int>()
        allBlocks.forEachIndexed { idx, blk ->
            val candidate = when (blk) {
                is DocBlock.Heading -> blk.text.trim()
                is DocBlock.Paragraph -> blk.text.trim().takeIf { it.length in 1..90 }
                else -> null
            }
            if (!candidate.isNullOrBlank() && isChapterBoundaryText(candidate)) {
                val prevIdx = headingIndices.lastOrNull()
                if (prevIdx == null || idx - prevIdx >= 3) {
                    headingIndices.add(idx)
                }
            }
        }

        // Strategy 1: Found real textual chapter headings inside the flat stream
        if (headingIndices.size >= 3) {
            val built = mutableListOf<BookChapter>()
            if (headingIndices.first() > 2) {
                val openingBlocks = allBlocks.subList(0, headingIndices.first())
                built.add(
                    BookChapter(
                        index = built.size,
                        title = document.chapters.firstOrNull()?.title?.ifBlank { "Opening" } ?: "Opening",
                        blocks = openingBlocks
                    )
                )
            }
            for (i in headingIndices.indices) {
                val start = headingIndices[i]
                val end = if (i + 1 < headingIndices.size) headingIndices[i + 1] else allBlocks.size
                val slice = allBlocks.subList(start, end)
                val rawTitle = when (val first = slice.firstOrNull()) {
                    is DocBlock.Heading -> first.text.trim()
                    is DocBlock.Paragraph -> first.text.trim()
                    else -> "Chapter ${built.size + 1}"
                }.take(72)
                val normalizedBlocks = if (slice.firstOrNull() is DocBlock.Paragraph) {
                    listOf(DocBlock.Heading(rawTitle, level = 1)) + slice.drop(1)
                } else {
                    slice
                }
                built.add(
                    BookChapter(
                        index = built.size,
                        title = rawTitle.ifBlank { "Chapter ${built.size + 1}" },
                        blocks = normalizedBlocks
                    )
                )
            }
            if (built.size >= 3) {
                return document.copy(chapters = built)
            }
        }

        // Strategy 2: Fallback balanced scene/section chunking so huge flat files remain navigable & analyzable
        val sections = mutableListOf<BookChapter>()
        var currentBlocks = mutableListOf<DocBlock>()
        var currentChars = 0

        for (blk in allBlocks) {
            val blkLen = blockCharLength(blk)
            val isDivider = blk is DocBlock.Divider
            if (currentBlocks.isNotEmpty() &&
                ((isDivider && currentChars >= TARGET_FALLBACK_SECTION_CHARS * 0.65) ||
                    currentChars >= TARGET_FALLBACK_SECTION_CHARS)
            ) {
                val secNum = sections.size + 1
                sections.add(
                    BookChapter(
                        index = sections.size,
                        title = "Section $secNum",
                        blocks = currentBlocks
                    )
                )
                currentBlocks = mutableListOf()
                currentChars = 0
                if (isDivider) continue
            }
            currentBlocks.add(blk)
            currentChars += blkLen
        }
        if (currentBlocks.isNotEmpty()) {
            val secNum = sections.size + 1
            sections.add(
                BookChapter(
                    index = sections.size,
                    title = "Section $secNum",
                    blocks = currentBlocks
                )
            )
        }

        return if (sections.size >= 2) {
            document.copy(chapters = sections)
        } else {
            document
        }
    }

    fun isChapterBoundaryText(raw: String): Boolean {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty() || clean.length > 90) return false
        if (clean.endsWith(".") && clean.length > 24) return false
        return CHAPTER_HEADING_REGEX.matches(clean)
    }

    private fun blockCharLength(block: DocBlock): Int = when (block) {
        is DocBlock.Heading -> block.text.length + 10
        is DocBlock.Paragraph -> block.text.length + 2
        is DocBlock.Quote -> block.text.length + (block.attribution?.length ?: 0) + 4
        is DocBlock.Poem -> block.lines.sumOf { it.length + 2 }
        is DocBlock.Image -> 120
        is DocBlock.Divider -> 10
    }
}
