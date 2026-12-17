package com.bookphone.app.data.parser

data class BookMetadata(
    val title: String,
    val authorRaw: String,
    val seriesName: String? = null,
    val seriesIndex: Float? = null,
    val language: String = "unknown",
    val annotation: String = "",
    val coverBytes: ByteArray? = null,
    val totalPages: Int = 0,
    val genres: String = "",
    val publicationYear: Int? = null,
    val originalTitle: String? = null,
    val openingSnippet: String = "",
    val estimatedWordCount: Int = 0
)

enum class InlineStyle {
    BOLD,
    ITALIC,
    CODE,
    FOOTNOTE_REF
}

data class InlineSpan(
    val start: Int,
    val end: Int,
    val style: InlineStyle,
    val refId: String? = null
)

sealed class DocBlock {
    data class Heading(val text: String, val level: Int = 1) : DocBlock()
    data class Paragraph(
        val text: String,
        val spans: List<InlineSpan> = emptyList(),
        val isFirstAfterHeading: Boolean = false,
        val sourceText: String? = null
    ) : DocBlock()
    data class Quote(
        val text: String,
        val attribution: String? = null,
        val spans: List<InlineSpan> = emptyList()
    ) : DocBlock()
    data class Poem(val lines: List<String>) : DocBlock()
    data class Image(val bytes: ByteArray, val caption: String? = null) : DocBlock()
    data object Divider : DocBlock()
}

data class BookChapter(
    val index: Int,
    val title: String,
    val blocks: List<DocBlock>
) {
    val estimatedCharCount: Int by lazy {
        blocks.sumOf { block ->
            when (block) {
                is DocBlock.Heading -> block.text.length + 2
                is DocBlock.Paragraph -> block.text.length + 1
                is DocBlock.Quote -> block.text.length + (block.attribution?.length ?: 0) + 2
                is DocBlock.Poem -> block.lines.sumOf { it.length + 1 }
                is DocBlock.Image -> 200
                is DocBlock.Divider -> 20
            }
        }
    }
}

data class BookDocument(
    val title: String,
    val author: String,
    val language: String,
    val chapters: List<BookChapter>,
    val footnotes: Map<String, String> = emptyMap()
) {
    val totalEstimatedChars: Int by lazy {
        chapters.sumOf { it.estimatedCharCount }.coerceAtLeast(1)
    }
}

data class PdfWordBox(
    val text: String,
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float,
    val sentenceIndex: Int,
    val wordIndex: Int
)

data class PdfPageTextLayer(
    val pageIndex: Int,
    val words: List<PdfWordBox>,
    val sentences: List<String>
)
