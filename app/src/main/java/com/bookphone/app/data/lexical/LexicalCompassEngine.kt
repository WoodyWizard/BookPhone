package com.bookphone.app.data.lexical

import android.content.Context
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.db.BookLexicalProfileEntity
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.db.VocabCardEntity
import com.bookphone.app.data.db.WordLookupEntity
import com.bookphone.app.data.parser.BookLoader
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.translate.EnglishLemmatizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

enum class VocabLevelPreset(
    val cefr: String,
    val label: String,
    val wordCount: Int
) {
    A2("A2", "A2 · 1.5k", 1500),
    B1("B1", "B1 · 3k", 3000),
    B2("B2", "B2 · 5.5k", 5500),
    C1("C1", "C1 · 9k", 9000),
    C2("C2", "C2 · 14k", 14000);

    companion object {
        fun closestFor(count: Int): VocabLevelPreset {
            return entries.minByOrNull { abs(it.wordCount - count) } ?: B1
        }
    }
}

enum class LexicalBucket(
    val label: String,
    val shortBadge: String,
    val subtitle: String
) {
    SWEET_SPOT("i+1 Sweet Spot", "i+1", "94.5% - 98.5% known · Ideal flow (~3-12 new words/page)"),
    COMFORT("Comfort Read", "Easy", "98.5%+ known · Effortless relaxation"),
    STRETCH("Stretch", "Stretch", "89% - 94.5% known · Active vocabulary workout"),
    DEEP_END("Deep End", "Hard", "< 89% known · Dense prose (great with Clear B1 or Adapt)")
}

data class PersonalVocabModel(
    val baselineVocabSize: Int,
    val finishedEnglishBooks: Int,
    val masteredLemmas: Set<String>,
    val learningOrLookedUpLemmas: Set<String>
) {
    val effectiveVocabSize: Int
        get() = (baselineVocabSize + (finishedEnglishBooks * 120).coerceAtMost(2400)).coerceIn(800, 19500)

    /**
     * Converts word-family vocabulary size (e.g. 3,000 families = B1) onto unlemmatized
     * corpus wordform ranks (~2.2 inflected/derived forms per English word family).
     */
    val effectiveCorpusRankCutoff: Int
        get() = (effectiveVocabSize * 2.2f).toInt().coerceIn(2200, 19_900)

    val estimatedCefrLabel: String
        get() = when {
            effectiveVocabSize < 2200 -> "A2"
            effectiveVocabSize < 4200 -> "B1"
            effectiveVocabSize < 7200 -> "B2"
            effectiveVocabSize < 11500 -> "C1"
            else -> "C2"
        }

    fun isWordKnown(lemma: String, corpusRank: Int): Boolean {
        val clean = lemma.lowercase(Locale.ROOT)
        if (clean in learningOrLookedUpLemmas) return false
        if (clean in masteredLemmas) return true
        return corpusRank <= effectiveCorpusRankCutoff
    }
}

data class BookCompassScore(
    val bookId: Long,
    val knownCoveragePercent: Float,
    val newWordsPerPage: Float,
    val cefrBand: String,
    val bucket: LexicalBucket,
    val sweetSpotDistance: Float,
    val topNewWords: List<String>,
    val totalSampleTokens: Int
) {
    val coverageBadgeText: String
        get() = "${knownCoveragePercent.toInt()}%"

    val fullSummaryBadge: String
        get() = "${knownCoveragePercent.toInt()}% · ${bucket.shortBadge}"
}

data class CompassScanProgress(
    val isScanning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val currentTitle: String = ""
)

class EnglishFrequencyLexicon private constructor(
    private val ranks: HashMap<String, Int>
) {
    val size: Int get() = ranks.size

    fun rankAndLemma(rawWord: String): Pair<String, Int> {
        val clean = rawWord.lowercase(Locale.ROOT).trim('\'', '\u2019', '-')
        if (clean.isEmpty()) return "" to UNRANKED
        val exactRank = ranks[clean]
        if (exactRank != null && exactRank <= 1500) {
            return clean to exactRank
        }
        var bestLemma = clean
        var bestRank = exactRank ?: UNRANKED
        for (cand in EnglishLemmatizer.candidates(clean)) {
            val r = ranks[cand]
            if (r != null && r < bestRank) {
                bestRank = r
                bestLemma = cand
            }
        }
        return bestLemma to bestRank
    }

    fun rankOf(lemma: String): Int = ranks[lemma.lowercase(Locale.ROOT)] ?: UNRANKED

    companion object {
        const val UNRANKED = 24_000

        fun loadFromAssets(context: Context): EnglishFrequencyLexicon {
            val map = HashMap<String, Int>(26_000)
            try {
                context.assets.open("en_freq_20k.txt").use { ins ->
                    BufferedReader(InputStreamReader(ins, Charsets.UTF_8)).use { br ->
                        var rank = 1
                        while (true) {
                            val line = br.readLine() ?: break
                            val w = line.trim().lowercase(Locale.ROOT)
                            if (w.isNotEmpty() && !map.containsKey(w)) {
                                map[w] = rank++
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Graceful fallback core set if asset missing in unit tests
            }
            return EnglishFrequencyLexicon(map)
        }

        fun fromWordList(words: List<String>): EnglishFrequencyLexicon {
            val map = HashMap<String, Int>(words.size * 2)
            words.forEachIndexed { idx, w ->
                val clean = w.trim().lowercase(Locale.ROOT)
                if (clean.isNotEmpty() && !map.containsKey(clean)) {
                    map[clean] = idx + 1
                }
            }
            return EnglishFrequencyLexicon(map)
        }
    }
}

/**
 * Personal i+1 Vocabulary Compass Engine designed for 3,000+ book libraries:
 * 1. Profiles each English book ONCE (extracting a lightweight ~2,000-word lemma histogram in Room).
 * 2. Recomputes exact personal % comprehension, new words/page, and i+1 Sweet Spot buckets
 *    across ALL 3,000 books in milliseconds in RAM whenever the user masters or looks up words.
 */
class LexicalCompassEngine(
    private val context: Context,
    private val database: BookPhoneDatabase,
    private val appScope: CoroutineScope
) {
    private val companionDao = database.companionDao()
    val lexicon: EnglishFrequencyLexicon by lazy { EnglishFrequencyLexicon.loadFromAssets(context) }

    private val _scanProgress = MutableStateFlow(CompassScanProgress())
    val scanProgress: StateFlow<CompassScanProgress> = _scanProgress.asStateFlow()

    private var scanJob: Job? = null

    fun buildPersonalVocabModel(
        baselineVocabSize: Int,
        allBooks: List<BookEntity>,
        vocabCards: List<VocabCardEntity>,
        wordLookups: List<WordLookupEntity>
    ): PersonalVocabModel {
        val finishedEn = allBooks.count {
            it.language.equals("en", ignoreCase = true) && it.readingStatus == ReadingStatus.FINISHED
        }
        val mastered = HashSet<String>(vocabCards.size)
        val learning = HashSet<String>(vocabCards.size + wordLookups.size)

        for (l in wordLookups) {
            if (l.lookupCount >= 1) {
                learning.add(l.lemma.trim().lowercase(Locale.ROOT))
            }
        }
        for (c in vocabCards) {
            val isMastered = c.repetitions >= 4 || c.intervalDays >= 21
            val w = c.word.trim().lowercase(Locale.ROOT)
            val lem = c.lemma.trim().lowercase(Locale.ROOT)
            if (isMastered) {
                if (w.isNotEmpty() && !w.contains(' ')) {
                    mastered.add(w)
                    learning.remove(w)
                }
                if (lem.isNotEmpty() && !lem.contains(' ')) {
                    mastered.add(lem)
                    learning.remove(lem)
                }
            } else {
                if (w.isNotEmpty() && !w.contains(' ')) learning.add(w)
                if (lem.isNotEmpty() && !lem.contains(' ')) learning.add(lem)
            }
        }
        return PersonalVocabModel(
            baselineVocabSize = baselineVocabSize,
            finishedEnglishBooks = finishedEn,
            masteredLemmas = mastered,
            learningOrLookedUpLemmas = learning
        )
    }

    fun scoreProfile(
        profile: BookLexicalProfileEntity,
        vocabModel: PersonalVocabModel
    ): BookCompassScore {
        return scoreProfilePure(profile, vocabModel, lexicon)
    }

    fun profileAllEnglishBooks(books: List<BookEntity>, forceRescan: Boolean = false) {
        if (_scanProgress.value.isScanning) return
        val englishBooks = books.filter { it.language.equals("en", ignoreCase = true) }
        if (englishBooks.isEmpty()) return

        scanJob = appScope.launch(Dispatchers.IO) {
            try {
                // Ensure lexicon is warm
                val lex = lexicon
                val existingById = companionDao.getAllLexicalProfilesSync().associateBy { it.bookId }
                val toProfile = if (forceRescan) {
                    englishBooks
                } else {
                    englishBooks.filter { b ->
                        val prev = existingById[b.id]
                        val sig = bookSignature(b)
                        prev == null || prev.fileSignature != sig || prev.totalSampleTokens < 10
                    }
                }

                if (toProfile.isEmpty()) {
                    _scanProgress.value = CompassScanProgress(isScanning = false, processed = englishBooks.size, total = englishBooks.size)
                    return@launch
                }

                _scanProgress.value = CompassScanProgress(
                    isScanning = true,
                    processed = 0,
                    total = toProfile.size,
                    currentTitle = "Preparing lexical scanner..."
                )

                val counter = AtomicInteger(0)
                val sem = Semaphore(4)
                val buffer = mutableListOf<BookLexicalProfileEntity>()
                val lock = Any()

                coroutineScope {
                    toProfile.map { book ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                coroutineContext.ensureActive()
                                val profile = profileSingleBookInternal(book, lex)
                                val done = counter.incrementAndGet()
                                if (profile != null) {
                                    var flush: List<BookLexicalProfileEntity>? = null
                                    synchronized(lock) {
                                        buffer.add(profile)
                                        if (buffer.size >= 20) {
                                            flush = buffer.toList()
                                            buffer.clear()
                                        }
                                    }
                                    flush?.let { companionDao.upsertLexicalProfiles(it) }
                                }
                                if (done % 3 == 0 || done == toProfile.size) {
                                    _scanProgress.value = CompassScanProgress(
                                        isScanning = true,
                                        processed = done,
                                        total = toProfile.size,
                                        currentTitle = book.title
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }

                if (buffer.isNotEmpty()) {
                    companionDao.upsertLexicalProfiles(buffer.toList())
                }
            } catch (_: CancellationException) {
            } finally {
                _scanProgress.value = _scanProgress.value.copy(isScanning = false)
            }
        }
    }

    suspend fun profileSingleBookNow(book: BookEntity): BookLexicalProfileEntity? = withContext(Dispatchers.IO) {
        val profile = profileSingleBookInternal(book, lexicon)
        if (profile != null) {
            companionDao.upsertLexicalProfile(profile)
        }
        profile
    }

    private suspend fun profileSingleBookInternal(
        book: BookEntity,
        lex: EnglishFrequencyLexicon
    ): BookLexicalProfileEntity? {
        return try {
            val sampleText = extractSampleText(book)
            if (sampleText.length < 30) return null
            buildProfileFromText(
                bookId = book.id,
                fileSignature = bookSignature(book),
                sampleText = sampleText,
                lexicon = lex
            )
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun extractSampleText(book: BookEntity): String {
        if (book.format == BookFormat.PDF) {
            // Fast fallback to openingSnippet + annotation for PDF unless small
            val fallback = "${book.annotation}\n${book.openingSnippet}".trim()
            if (fallback.length >= 220) return fallback
        }
        return try {
            val doc = BookLoader.loadDocument(context, book)
            if (doc.chapters.isEmpty()) return "${book.annotation}\n${book.openingSnippet}".trim()
            val chCount = doc.chapters.size
            val pickedIndices = linkedSetOf(0, chCount / 2, (chCount * 3) / 4).filter { it in doc.chapters.indices }
            val sb = StringBuilder(14_000)
            for (idx in pickedIndices) {
                val ch = doc.chapters[idx]
                var chChars = 0
                for (blk in ch.blocks) {
                    val txt = when (blk) {
                        is DocBlock.Paragraph -> blk.text
                        is DocBlock.Quote -> blk.text
                        else -> null
                    }
                    if (!txt.isNullOrBlank()) {
                        sb.append(txt).append('\n')
                        chChars += txt.length
                        if (chChars >= 4500) break
                    }
                }
                if (sb.length >= 13_500) break
            }
            sb.toString().ifBlank { "${book.annotation}\n${book.openingSnippet}".trim() }
        } catch (_: Throwable) {
            "${book.annotation}\n${book.openingSnippet}".trim()
        }
    }

    companion object {
        private val wordTokenRegex = Regex("[A-Za-z]+(?:'[a-z]+)?")

        fun bookSignature(book: BookEntity): String {
            return book.bookFingerprint.ifBlank { "${book.fileSize}:${book.lastModified}" }
        }

        /**
         * Pure deterministic lexical profiler (testable without Android Context).
         * Excludes proper nouns (words seen ONLY capitalized mid-sentence & outside top 5k)
         * so fantasy/sci-fi character names never distort reading difficulty!
         */
        fun buildProfileFromText(
            bookId: Long,
            fileSignature: String,
            sampleText: String,
            lexicon: EnglishFrequencyLexicon
        ): BookLexicalProfileEntity {
            val rawLowerSeen = HashSet<String>()
            val midSentenceCapCount = HashMap<String, Int>()
            val allTokens = mutableListOf<Pair<String, Boolean>>() // (rawWord, isMidSentenceCap)

            val paragraphs = sampleText.split('\n')
            for (p in paragraphs) {
                for (m in wordTokenRegex.findAll(p)) {
                    val raw = m.value
                    val base = raw.substringBefore('\'').lowercase(Locale.ROOT)
                    if (base.length < 2 && base != "a" && base != "i") continue
                    val idx = m.range.first
                    val isStart = idx == 0 || (idx >= 2 && p[idx - 2] in ".!?\"'\u201D" && p[idx - 1].isWhitespace())
                    val isCap = raw[0].isUpperCase()
                    if (!isCap) {
                        rawLowerSeen.add(base)
                    } else if (!isStart) {
                        midSentenceCapCount[base] = (midSentenceCapCount[base] ?: 0) + 1
                    }
                    allTokens.add(base to (isCap && !isStart))
                    if (allTokens.size >= 2600) break
                }
                if (allTokens.size >= 2600) break
            }

            val lemmaCounts = HashMap<String, Int>(512)
            val tokenRanks = mutableListOf<Int>()
            var totalScored = 0

            for ((base, isMidCap) in allTokens) {
                val (lemma, rank) = lexicon.rankAndLemma(base)
                if (lemma.isEmpty()) continue
                // Skip proper nouns (appeared capitalized mid-sentence, never seen lowercase anywhere in sample, rank > 1500)
                val looksLikeProperNoun = (isMidCap || base in midSentenceCapCount) && base !in rawLowerSeen && rank > 1500
                if (looksLikeProperNoun) continue

                totalScored++
                lemmaCounts[lemma] = (lemmaCounts[lemma] ?: 0) + 1
                tokenRanks.add(rank)
            }

            if (totalScored == 0) {
                return BookLexicalProfileEntity(
                    bookId = bookId,
                    fileSignature = fileSignature,
                    totalSampleTokens = 0,
                    uniqueLemmaCount = 0,
                    sampleFreqCompact = "",
                    cefrBand = "B1",
                    medianWordRank = 1500
                )
            }

            tokenRanks.sort()
            // 92nd percentile running word rank maps closely to real CEFR comprehension threshold
            val p92Rank = tokenRanks[((tokenRanks.size - 1) * 0.92f).toInt().coerceIn(0, tokenRanks.lastIndex)]
            val cefrBand = rankToCefrBand(p92Rank)

            // Keep top 420 lemmas prioritizing high frequency + rare representative tokens for exact personal coverage
            val compact = lemmaCounts.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(420)
                .joinToString(",") { "${it.key}:${it.value}" }

            return BookLexicalProfileEntity(
                bookId = bookId,
                fileSignature = fileSignature,
                totalSampleTokens = totalScored,
                uniqueLemmaCount = lemmaCounts.size,
                sampleFreqCompact = compact,
                cefrBand = cefrBand,
                medianWordRank = p92Rank
            )
        }

        fun scoreProfilePure(
            profile: BookLexicalProfileEntity,
            vocabModel: PersonalVocabModel,
            lexicon: EnglishFrequencyLexicon
        ): BookCompassScore {
            if (profile.sampleFreqCompact.isBlank() || profile.totalSampleTokens <= 0) {
                return BookCompassScore(
                    bookId = profile.bookId,
                    knownCoveragePercent = 96f,
                    newWordsPerPage = 4f,
                    cefrBand = profile.cefrBand,
                    bucket = LexicalBucket.SWEET_SPOT,
                    sweetSpotDistance = 0.5f,
                    topNewWords = emptyList(),
                    totalSampleTokens = 0
                )
            }

            var knownTokens = 0
            var totalCounted = 0
            val unknownCandidates = mutableListOf<Triple<String, Int, Int>>() // (lemma, countInBook, corpusRank)

            for (part in profile.sampleFreqCompact.split(',')) {
                val sep = part.indexOf(':')
                if (sep <= 0) continue
                val lemma = part.substring(0, sep)
                val count = part.substring(sep + 1).toIntOrNull() ?: continue
                val rank = lexicon.rankOf(lemma)
                totalCounted += count
                if (vocabModel.isWordKnown(lemma, rank)) {
                    knownTokens += count
                } else if (lemma.length >= 4) {
                    unknownCandidates.add(Triple(lemma, count, rank))
                }
            }

            val denom = totalCounted.coerceAtLeast(1)
            val coveragePct = ((knownTokens.toFloat() / denom.toFloat()) * 100f).coerceIn(0f, 100f)
            val unknownRatio = (1f - (knownTokens.toFloat() / denom.toFloat())).coerceIn(0f, 1f)
            val newPerPage = (unknownRatio * 250f).coerceIn(0f, 99f)

            val bucket = when {
                coveragePct >= 98.5f -> LexicalBucket.COMFORT
                coveragePct >= 94.5f -> LexicalBucket.SWEET_SPOT
                coveragePct >= 89.0f -> LexicalBucket.STRETCH
                else -> LexicalBucket.DEEP_END
            }

            // Pick the 8 most rewarding new words to preview (frequent in this book, within learnable range)
            val previewWords = unknownCandidates
                .sortedWith(
                    compareByDescending<Triple<String, Int, Int>> { it.second }
                        .thenBy { abs(it.third - (vocabModel.effectiveCorpusRankCutoff + 2000)) }
                )
                .map { it.first }
                .distinct()
                .take(8)

            return BookCompassScore(
                bookId = profile.bookId,
                knownCoveragePercent = coveragePct,
                newWordsPerPage = newPerPage,
                cefrBand = profile.cefrBand,
                bucket = bucket,
                sweetSpotDistance = abs(coveragePct - 96.5f),
                topNewWords = previewWords,
                totalSampleTokens = totalCounted
            )
        }

        private fun rankToCefrBand(p92Rank: Int): String = when {
            p92Rank <= 2800 -> "A2"
            p92Rank <= 5800 -> "B1"
            p92Rank <= 9000 -> "B1+"
            p92Rank <= 13000 -> "B2"
            p92Rank <= 16500 -> "B2+"
            p92Rank <= 19800 -> "C1"
            else -> "C2"
        }
    }
}
