package com.bookphone.app.data.smartlib

import com.bookphone.app.data.booktranslate.OpenAiCompatClient
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.db.ExternalBookRatingEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.prefs.AiTranslatorConfig
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

enum class ReadingVibe(
    val label: String,
    val description: String,
    val keywords: List<String>
) {
    ANY("Surprise Me", "Any mood", emptyList()),
    EPIC_FANTASY(
        "Epic Fantasy",
        "Magic, kingdoms, quests",
        listOf("fantasy", "magic", "dragon", "kingdom", "wizard", "sword", "prophecy", "throne", "elf", "mage", "фэнтези", "магия", "дракон", "королевств", "меч", "чародей", "ведьмак")
    ),
    SCI_FI(
        "Sci-Fi & Space",
        "Worlds, stars, future",
        listOf("sci-fi", "science fiction", "space", "planet", "starship", "galaxy", "dune", "cyberpunk", "dystopia", "future", "robot", "alien", "empire", "фантастика", "космос", "планет", "звезд", "галактик", "будущ", "антиутопия", "киберпанк")
    ),
    MYSTERY(
        "Mystery",
        "Clues, detectives, intrigue",
        listOf("mystery", "detective", "murder", "crime", "clue", "investigation", "sherlock", "secret", "conspiracy", "spy", "noir", "детектив", "расследован", "убийств", "тайна", "сыщик", "загадк", "интриг")
    ),
    DARK_THRILLER(
        "Dark & Tense",
        "Suspense, gothic, survival",
        listOf("thriller", "dark", "horror", "gothic", "survival", "war", "shadow", "curse", "blood", "nightmare", "grim", "триллер", "мрачн", "ужас", "мистик", "выживан", "война", "тень", "проклят")
    ),
    COZY_WARM(
        "Cozy & Warm",
        "Gentle, comforting, slice of life",
        listOf("cozy", "warm", "village", "tea", "friendship", "family", "cat", "garden", "comfort", "gentle", "humor", "comedy", "уют", "добр", "тепл", "дружб", "семь", "юмор", "комед", "сказк", "путешеств")
    ),
    CLASSICS_HISTORY(
        "Classics & History",
        "Timeless prose, past eras",
        listOf("classic", "history", "historical", "century", "roman", "victorian", "aristocrat", "war", "empire", "literary", "классик", "истори", "роман", "век", "импери", "дворян", "проза")
    ),
    IDEAS_NONFICTION(
        "Ideas & Non-Fiction",
        "Science, psychology, essays",
        listOf("nonfiction", "science", "psychology", "philosophy", "biography", "economics", "habit", "thinking", "brain", "memoir", "essay", "научпоп", "психолог", "философ", "биограф", "наука", "мышлен", "эссе")
    )
}

enum class LengthPreference(val label: String) {
    ANY("Any length"),
    SHORT("Quick (< 4h)"),
    MEDIUM("Standard (4-10h)"),
    EPIC("Epic (10h+)")
}

enum class ConciergeScope(val label: String) {
    UNREAD("Unread only"),
    UNREAD_AND_STARTED("Include started"),
    ALL("All books")
}

data class FoldedBookEntry(
    val primary: BookEntity,
    val editions: List<BookEntity>
) {
    val editionCount: Int get() = editions.size
    val isFolded: Boolean get() = editions.size > 1
    val effectiveRating: Int get() = editions.maxOfOrNull { it.userRating } ?: primary.userRating
    val effectiveRatedAt: Long get() = editions.maxOfOrNull { it.ratedAt } ?: primary.ratedAt
    val formatsLabel: String
        get() = editions.map { it.format.replace('_', '.') }.distinct().joinToString(" · ")
    val languagesLabel: String
        get() = editions.map { it.language.uppercase(Locale.ROOT) }
            .filter { it != "UNKNOWN" && it.isNotBlank() }
            .distinct()
            .joinToString(" · ")
}

data class DuplicateGroup(
    val fingerprint: String,
    val keep: BookEntity,
    val duplicates: List<BookEntity>
) {
    val reclaimableBytes: Long get() = duplicates.sumOf { it.fileSize }
}

data class AuthorAliasGroup(
    val canonicalName: String,
    val canonicalSortKey: String,
    val aliases: List<String>,
    val totalBooks: Int
)

data class LibraryHygieneReport(
    val exactDuplicates: List<DuplicateGroup>,
    val multiEditionGroups: List<FoldedBookEntry>,
    val authorAliases: List<AuthorAliasGroup>
) {
    val totalDuplicateFiles: Int get() = exactDuplicates.sumOf { it.duplicates.size }
    val totalReclaimableBytes: Long get() = exactDuplicates.sumOf { it.reclaimableBytes }
    val hasActionableItems: Boolean
        get() = exactDuplicates.isNotEmpty() || authorAliases.isNotEmpty() || multiEditionGroups.isNotEmpty()
}

data class VibeMatch(
    val book: BookEntity,
    val score: Float,
    val reason: String,
    val aiPitch: String? = null
)

object LibraryIntelligence {

    private val bracketNoiseRegex = Regex("[(\\[\\{][^)\\]\\}]*[)\\]\\}]")
    private val nonWordRegex = Regex("[^\\p{L}\\p{Nd}]+")
    private val editionSuffixRegex = Regex(
        "\\b(english|russian|edition|translated|translation|ai|v\\d+|vol\\.?\\s*\\d+|book\\s*\\d+|epub|fb2|pdf|fixed|complete|unabridged|адаптация|перевод)\\b",
        RegexOption.IGNORE_CASE
    )

    private val cyrillicTable = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d",
        'е' to "e", 'ё' to "e", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n",
        'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch",
        'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "",
        'э' to "e", 'ю' to "yu", 'я' to "ya", 'є' to "ye", 'і' to "i",
        'ї' to "yi", 'ґ' to "g"
    )

    // Bilingual mood & trope concept expansion so RU queries match EN books and vice versa
    private val bilingualConcepts: List<Pair<List<String>, List<String>>> = listOf(
        listOf("уют", "тепл", "добр", "спокой", "чай", "дожд", "вечер", "плед") to
            listOf("cozy", "warm", "gentle", "comfort", "tea", "village", "rain", "kind", "heartwarming", "quiet", "home"),
        listOf("детектив", "сыщик", "расследован", "убийств", "загадк", "тайн", "преступлен", "нуар") to
            listOf("detective", "mystery", "murder", "crime", "clue", "investigation", "noir", "secret", "suspect", "inspector", "sherlock"),
        listOf("фэнтези", "маги", "дракон", "королев", "меч", "чароде", "волшеб", "ведьмак", "трон", "эльф") to
            listOf("fantasy", "magic", "dragon", "kingdom", "sword", "wizard", "mage", "sorcerer", "throne", "elf", "quest", "realm", "witcher"),
        listOf("космос", "фантастик", "планет", "галактик", "звезд", "корабл", "импери", "дюна", "пришельц") to
            listOf("space", "sci-fi", "science fiction", "planet", "galaxy", "starship", "empire", "dune", "alien", "colony", "orbit", "desert"),
        listOf("антиутопи", "киберпанк", "будущ", "робот", "искусствен", "матриц", "хакер", "тоталитар") to
            listOf("dystopia", "cyberpunk", "future", "robot", "artificial", "hacker", "totalitarian", "surveillance", "neon", "android"),
        listOf("мрачн", "темн", "ужас", "готик", "мистик", "проклят", "вампир", "призрак", "триллер", "напряж") to
            listOf("dark", "grim", "horror", "gothic", "curse", "vampire", "ghost", "thriller", "suspense", "tension", "shadow", "nightmare"),
        listOf("интриг", "политик", "заговор", "власт", "дипломат", "дом", "престол") to
            listOf("intrigue", "political", "conspiracy", "power", "diplomacy", "house", "court", "noble", "betrayal", "empire"),
        listOf("приключен", "путешеств", "море", "пират", "экспедиц", "остров", "дорог") to
            listOf("adventure", "journey", "voyage", "sea", "pirate", "expedition", "island", "road", "quest", "treasure", "explorer"),
        listOf("любов", "романтик", "чувств", "сердц", "страст") to
            listOf("romance", "love", "heart", "passion", "relationship", "marriage", "affair"),
        listOf("юмор", "смешн", "ирони", "сатир", "комед", "остроум") to
            listOf("humor", "funny", "comedy", "satire", "wit", "irony", "hilarious", "parody", "pratchett"),
        listOf("философ", "смысл", "психолог", "мышлен", "наук", "мозг", "истори", "биограф") to
            listOf("philosophy", "meaning", "psychology", "thinking", "science", "brain", "history", "biography", "essay", "mind", "memoir"),
        listOf("быстр", "коротк", "легк", "небольш", "вечер") to
            listOf("short", "novella", "quick", "fast", "light", "stories", "tale"),
        listOf("война", "битв", "солдат", "арми", "флот", "тактик") to
            listOf("war", "battle", "soldier", "army", "fleet", "tactics", "military", "front", "campaign")
    )

    fun transliterateCyrillicToLatin(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input.lowercase(Locale.ROOT)) {
            val mapped = cyrillicTable[ch]
            if (mapped != null) {
                sb.append(mapped)
            } else {
                sb.append(ch)
            }
        }
        return Normalizer.normalize(sb.toString(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
    }

    /**
     * Phonetic normalization so Cyrillic and English transcriptions of the same surname match:
     * e.g., "Брэндон Сандерсон" and "Brandon Sanderson" both yield "sanderson".
     */
    fun phoneticKey(raw: String): String {
        var latin = transliterateCyrillicToLatin(raw)
            .replace(nonWordRegex, "")
            .replace("shch", "sh")
            .replace("sch", "sh")
            .replace("ph", "f")
            .replace("ck", "k")
            .replace("kh", "h")
            .replace("zh", "j")
            .replace("ts", "c")
            .replace("ya", "ia")
            .replace("yu", "iu")
            .replace("ye", "e")
            .replace("yo", "o")
            .replace("ce", "se") // Vance -> vanse -> vans
            .replace("ci", "si")
            .replace('w', 'v')
            .replace('y', 'i')
            .replace('q', 'k')
            .replace("x", "ks")
            .replace("eh", "e")
            .replace("ae", "e")
            .replace("ou", "u")
            .replace("ow", "o")
            .replace("gh", "g")
            .replace("th", "t")
            .replace("dz", "z")
            .replace("dj", "j")
            .replace("dzh", "j")
            .replace("gerb", "herb") // Герберт <-> Herbert
            .replace("gein", "hein") // Хайнлайн/Гейнлайн
        if (latin.length >= 4 && latin.endsWith('e')) {
            latin = latin.dropLast(1)
        }
        // Collapse repeated adjacent letters
        val out = StringBuilder(latin.length)
        var prev = '\u0000'
        for (c in latin) {
            if (c != prev) {
                out.append(c)
                prev = c
            }
        }
        return out.toString()
    }

    fun normalizeAuthorTokens(author: String): List<String> {
        return transliterateCyrillicToLatin(author)
            .split(nonWordRegex)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    fun extractAuthorSurnameKey(author: String): String {
        val tokens = normalizeAuthorTokens(author).filter { it.length > 1 }
        if (tokens.isEmpty()) return ""
        val surname = tokens.last()
        return phoneticKey(surname)
    }

    fun computeWorkGroupId(book: BookEntity): String {
        // Explicit AI translation link always stays in the same work group as its source
        if (book.sourceBookId != null) {
            return "src_${book.sourceBookId}"
        }
        val titleBase = (book.originalTitle?.takeIf { it.isNotBlank() } ?: book.title)
            .let { bracketNoiseRegex.replace(it, " ") }
            .let { editionSuffixRegex.replace(it, " ") }
            .trim()
        val normTitle = transliterateCyrillicToLatin(titleBase)
            .replace(nonWordRegex, "")
            .take(40)
        val surname = extractAuthorSurnameKey(book.authorNormalized).take(20)
        if (normTitle.isBlank()) return "book_${book.id}"
        return "w_${surname}_${normTitle}"
    }

    fun canonicalSeriesKey(seriesName: String, authorName: String = ""): String {
        val s = transliterateCyrillicToLatin(seriesName).replace(nonWordRegex, "").take(48)
        val a = extractAuthorSurnameKey(authorName).take(20)
        return if (a.isNotBlank()) "${a}__${s}" else s
    }

    fun formatRank(format: String): Int = when (format.uppercase(Locale.ROOT)) {
        BookFormat.EPUB -> 0
        BookFormat.FB2 -> 1
        BookFormat.FB2_ZIP -> 2
        BookFormat.PDF -> 3
        BookFormat.RTF -> 4
        BookFormat.HTML -> 5
        BookFormat.TXT -> 6
        else -> 7
    }

    /**
     * Folds multiple editions (e.g. EPUB + FB2, or Original + AI EN edition) of the same work
     * into one representative card while preserving the input list's sort order.
     */
    fun foldEditions(
        books: List<BookEntity>,
        preferredLanguage: String? = null
    ): List<FoldedBookEntry> {
        if (books.size <= 1) return books.map { FoldedBookEntry(it, listOf(it)) }

        // Build unified group keys linking sourceBookId pairs as well
        val byId = books.associateBy { it.id }
        val keyForBook = HashMap<Long, String>(books.size)
        for (book in books) {
            val explicitKey = when {
                book.sourceBookId != null && byId.containsKey(book.sourceBookId) -> {
                    val src = byId[book.sourceBookId]!!
                    src.workGroupId?.takeIf { it.isNotBlank() } ?: computeWorkGroupId(src)
                }
                !book.workGroupId.isNullOrBlank() -> book.workGroupId
                else -> computeWorkGroupId(book)
            }
            keyForBook[book.id] = explicitKey
        }

        val grouped = linkedMapOf<String, MutableList<BookEntity>>()
        for (book in books) {
            val key = keyForBook[book.id] ?: "book_${book.id}"
            grouped.getOrPut(key) { mutableListOf() }.add(book)
        }

        return grouped.values.map { group ->
            val sortedEditions = group.sortedWith(
                compareByDescending<BookEntity> { it.readingStatus == ReadingStatus.READING }
                    .thenByDescending { it.progressPercent }
                    .thenByDescending { it.lastReadAt }
                    .thenByDescending {
                        preferredLanguage != null && it.language.equals(preferredLanguage, ignoreCase = true)
                    }
                    .thenBy { formatRank(it.format) }
                    .thenByDescending { !it.coverPath.isNullOrBlank() }
                    .thenBy { it.id }
            )
            FoldedBookEntry(
                primary = sortedEditions.first(),
                editions = sortedEditions
            )
        }
    }

    fun analyzeLibraryHygiene(books: List<BookEntity>): LibraryHygieneReport {
        // 1. Exact duplicate detection via move-proof bookFingerprint (fallback to size+title+format)
        val fpGroups = books
            .filter { it.bookFingerprint.isNotBlank() }
            .groupBy { it.bookFingerprint }
            .filterValues { it.size > 1 }

        val duplicateIdsSeen = HashSet<Long>()
        val exactDuplicates = mutableListOf<DuplicateGroup>()

        for ((fp, list) in fpGroups) {
            val ranked = list.sortedWith(
                compareByDescending<BookEntity> { it.progressPercent }
                    .thenByDescending { it.lastReadAt }
                    .thenByDescending { it.manualMetadata }
                    .thenByDescending { !it.coverPath.isNullOrBlank() }
                    .thenBy { it.id }
            )
            exactDuplicates.add(
                DuplicateGroup(
                    fingerprint = fp,
                    keep = ranked.first(),
                    duplicates = ranked.drop(1)
                )
            )
            ranked.forEach { duplicateIdsSeen.add(it.id) }
        }

        // Fallback duplicate heuristic for older rows that haven't been re-fingerprinted yet
        val fallbackGroups = books
            .filter { it.id !in duplicateIdsSeen && it.bookFingerprint.isBlank() && it.fileSize > 1024L }
            .groupBy { "${it.fileSize}_${it.format}_${it.title.lowercase(Locale.ROOT)}_${it.authorNormalized.lowercase(Locale.ROOT)}" }
            .filterValues { it.size > 1 }
        for ((key, list) in fallbackGroups) {
            val ranked = list.sortedWith(
                compareByDescending<BookEntity> { it.progressPercent }
                    .thenByDescending { it.lastReadAt }
                    .thenBy { it.id }
            )
            exactDuplicates.add(
                DuplicateGroup(
                    fingerprint = key,
                    keep = ranked.first(),
                    duplicates = ranked.drop(1)
                )
            )
        }

        // 2. Multi-edition groups (excluding exact duplicates)
        val nonExactBooks = books.filter { b -> exactDuplicates.none { g -> g.duplicates.any { it.id == b.id } } }
        val multiEditions = foldEditions(nonExactBooks).filter { it.isFolded }

        // 3. Cross-script & spelling Author Alias clustering
        val authorAliases = detectAuthorAliases(books)

        return LibraryHygieneReport(
            exactDuplicates = exactDuplicates.sortedByDescending { it.reclaimableBytes },
            multiEditionGroups = multiEditions,
            authorAliases = authorAliases
        )
    }

    fun detectAuthorAliases(books: List<BookEntity>): List<AuthorAliasGroup> {
        val countsByAuthor = books
            .filter { it.authorNormalized.isNotBlank() && !it.authorNormalized.equals("Unknown Author", true) }
            .groupingBy { it.authorNormalized }
            .eachCount()
        val sortKeyByAuthor = books.associate { it.authorNormalized to it.authorSortKey }
        val distinctAuthors = countsByAuthor.keys.toList()
        if (distinctAuthors.size < 2) return emptyList()

        // Union-find clustering over author names
        val parent = IntArray(distinctAuthors.size) { it }
        fun find(x: Int): Int {
            var cur = x
            while (parent[cur] != cur) {
                parent[cur] = parent[parent[cur]]
                cur = parent[cur]
            }
            return cur
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[ra] = rb
        }

        val tokenCache = distinctAuthors.map { name ->
            val tokens = normalizeAuthorTokens(name)
            val surname = phoneticKey(tokens.lastOrNull().orEmpty())
            val firstInitial = tokens.firstOrNull()?.firstOrNull()
            val fullSorted = tokens.map { phoneticKey(it) }.sorted().joinToString(" ")
            Triple(surname, firstInitial, fullSorted)
        }

        for (i in distinctAuthors.indices) {
            val (s1, i1, full1) = tokenCache[i]
            if (s1.length < 3) continue
            for (j in i + 1 until distinctAuthors.size) {
                val (s2, i2, full2) = tokenCache[j]
                if (s2.length < 3) continue
                if (areAuthorAliases(s1, i1, full1, s2, i2, full2)) {
                    union(i, j)
                }
            }
        }

        val clusters = distinctAuthors.indices.groupBy { find(it) }.values.filter { it.size > 1 }
        return clusters.map { indices ->
            val names = indices.map { distinctAuthors[it] }
            // Prefer highest book count, then Latin/longer readable name
            val canonical = names.sortedWith(
                compareByDescending<String> { countsByAuthor[it] ?: 0 }
                    .thenByDescending { it.length }
                    .thenBy { it }
            ).first()
            val others = names.filter { it != canonical }.sorted()
            val totalBooks = names.sumOf { countsByAuthor[it] ?: 0 }
            AuthorAliasGroup(
                canonicalName = canonical,
                canonicalSortKey = sortKeyByAuthor[canonical] ?: canonical,
                aliases = others,
                totalBooks = totalBooks
            )
        }.sortedByDescending { it.totalBooks }
    }

    private fun areAuthorAliases(
        surname1: String,
        initial1: Char?,
        fullSorted1: String,
        surname2: String,
        initial2: Char?,
        fullSorted2: String
    ): Boolean {
        if (fullSorted1 == fullSorted2 && fullSorted1.isNotBlank()) return true
        val surnameDist = levenshtein(surname1, surname2)
        val maxLen = maxOf(surname1.length, surname2.length)
        val surnameMatches = surnameDist == 0 ||
            (maxLen >= 4 && surnameDist <= 1) ||
            (maxLen >= 7 && surnameDist <= 2)
        if (!surnameMatches) return false
        if (initial1 == null || initial2 == null) return false
        return initial1 == initial2 ||
            (initial1 == 'd' && initial2 == 'j') || (initial1 == 'j' && initial2 == 'd') ||
            (initial1 == 'g' && initial2 == 'h') || (initial1 == 'h' && initial2 == 'g') ||
            (initial1 == 'k' && initial2 == 'c') || (initial1 == 'c' && initial2 == 'k') ||
            (initial1 == 'y' && initial2 == 'j') || (initial1 == 'j' && initial2 == 'y') ||
            (initial1 == 'f' && initial2 == 'p') || (initial1 == 'p' && initial2 == 'f')
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        if (abs(a.length - b.length) > 3) return abs(a.length - b.length)
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[b.length]
    }

    fun estimateReadingHours(book: BookEntity): Float {
        val words = if (book.estimatedWordCount > 0) {
            book.estimatedWordCount
        } else if (book.fileSize > 0L) {
            // Heuristic: ~1 word per 9 bytes of uncompressed/compressed book file
            val multiplier = if (book.format == BookFormat.EPUB || book.format == BookFormat.FB2_ZIP) 3.2f else 1.0f
            ((book.fileSize * multiplier) / 10f).toInt()
        } else {
            55_000
        }
        return (words / 14_500f).coerceIn(0.4f, 60f) // ~240 WPM
    }

    fun scoreBooksForVibe(
        books: List<BookEntity>,
        query: String = "",
        vibe: ReadingVibe = ReadingVibe.ANY,
        lengthPreference: LengthPreference = LengthPreference.ANY,
        languageCode: String? = null,
        scope: ConciergeScope = ConciergeScope.ALL,
        limit: Int = 20,
        externalRatings: List<ExternalBookRatingEntity> = emptyList()
    ): List<VibeMatch> {
        val ratingProfile = LibraryCuratorEngine.buildRatingTasteProfile(books, externalRatings)
        val folded = foldEditions(books, preferredLanguage = languageCode).map { it.primary }
        val pool = folded.filter { b ->
            val langOk = languageCode.isNullOrBlank() || b.language.equals(languageCode, ignoreCase = true)
            val scopeOk = when (scope) {
                ConciergeScope.UNREAD -> b.readingStatus == ReadingStatus.UNREAD || b.readingStatus == ReadingStatus.WANT_TO_READ
                ConciergeScope.UNREAD_AND_STARTED -> b.readingStatus != ReadingStatus.FINISHED
                ConciergeScope.ALL -> true
            }
            langOk && scopeOk
        }
        if (pool.isEmpty()) return emptyList()

        val expandedTerms = expandBilingualQuery(query, vibe)
        val hasQuery = query.trim().isNotEmpty() || vibe != ReadingVibe.ANY

        val scored = pool.mapNotNull { book ->
            val haystackGenres = book.genres.lowercase(Locale.ROOT)
            val haystackMeta = "${book.title} ${book.seriesName.orEmpty()} ${book.authorNormalized} ${book.originalTitle.orEmpty()}".lowercase(Locale.ROOT)
            val haystackBody = "${book.annotation} ${book.openingSnippet}".lowercase(Locale.ROOT)

            var score = 0f
            val matchedTags = linkedSetOf<String>()

            if (expandedTerms.isNotEmpty()) {
                for ((term, weight) in expandedTerms) {
                    if (term.length < 2) continue
                    var hit = false
                    if (haystackGenres.contains(term)) {
                        score += 5.5f * weight
                        hit = true
                    }
                    if (haystackMeta.contains(term)) {
                        score += 4.0f * weight
                        hit = true
                    }
                    if (haystackBody.contains(term)) {
                        score += 2.6f * weight
                        hit = true
                    }
                    if (hit && matchedTags.size < 3) {
                        matchedTags.add(term)
                    }
                }
            }

            // Length preference scoring
            val hours = estimateReadingHours(book)
            val lengthMatches = when (lengthPreference) {
                LengthPreference.ANY -> true
                LengthPreference.SHORT -> hours <= 4.5f
                LengthPreference.MEDIUM -> hours in 3.5f..11.0f
                LengthPreference.EPIC -> hours >= 9.5f
            }
            if (lengthPreference != LengthPreference.ANY) {
                score += if (lengthMatches) 3.5f else -2.5f
            }

            // Mild curation bonuses for quality metadata / fresh unread picks
            if (!hasQuery) {
                score += 1.0f
                if (book.readingStatus == ReadingStatus.WANT_TO_READ) score += 2.2f
                if (book.readingStatus == ReadingStatus.UNREAD && book.seriesIndex == 1f) score += 1.5f
                if (book.annotation.length > 60) score += 0.8f
                if (!book.coverPath.isNullOrBlank()) score += 0.5f
            } else if (score <= 0.1f && lengthPreference == LengthPreference.ANY) {
                return@mapNotNull null
            }

            // Penalize mid-series sequels (#3, #4...) if user hasn't started them yet
            if (book.readingStatus == ReadingStatus.UNREAD && (book.seriesIndex ?: 1f) > 1.5f) {
                score -= 1.2f
            }

            // Personal star-rating taste boost / avoidance (from both device library & online rated books)
            var ratingReasonTag: String? = null
            if (ratingProfile.totalCount > 0) {
                val surname = extractAuthorSurnameKey(book.authorNormalized)
                val affinity = ratingProfile.authorAffinityBySurname[surname] ?: 0f
                if (affinity >= 5f) {
                    score += if (hasQuery) 1.8f else 2.8f
                    if (book.userRating == 0) ratingReasonTag = "Loved author"
                } else if (affinity <= -5f) {
                    score -= 3.2f
                }
                if (ratingProfile.lovedGenres.any { haystackGenres.contains(it) }) {
                    score += 1.0f
                }
                if (book.userRating in 1..2 && scope != ConciergeScope.ALL) {
                    score -= 4.5f
                }
            }

            val hoursLabel = if (hours < 1f) "<1h read" else "~${hours.roundToInt()}h read"
            val genreLabel = book.genres.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(2).joinToString(" · ")
            val reasonParts = buildList {
                if (ratingReasonTag != null) add(ratingReasonTag)
                if (genreLabel.isNotBlank()) add(genreLabel)
                else if (matchedTags.isNotEmpty()) add("Matches: ${matchedTags.joinToString(", ")}")
                if (!book.seriesName.isNullOrBlank() && book.seriesIndex == 1f) add("Series opener")
                add(hoursLabel)
            }

            VibeMatch(
                book = book,
                score = score,
                reason = reasonParts.joinToString(" · ")
            )
        }

        return scored
            .sortedWith(compareByDescending<VibeMatch> { it.score }.thenByDescending { it.book.annotation.length })
            .take(limit)
    }

    private fun expandBilingualQuery(query: String, vibe: ReadingVibe): List<Pair<String, Float>> {
        val weighted = linkedMapOf<String, Float>()
        fun addTerm(term: String, w: Float) {
            val clean = term.trim().lowercase(Locale.ROOT)
            if (clean.length < 2) return
            val existing = weighted[clean]
            if (existing == null || w > existing) weighted[clean] = w
        }

        // Direct user tokens get highest weight
        val rawTokens = query.lowercase(Locale.ROOT)
            .split(nonWordRegex)
            .filter { it.length >= 2 }

        for (tok in rawTokens) {
            addTerm(tok, 1.5f)
            // Also stem long Cyrillic/English tokens slightly
            if (tok.length >= 6) addTerm(tok.take(tok.length - 1), 1.0f)
            // Expand via bilingual concept dictionary
            for ((ruList, enList) in bilingualConcepts) {
                val hitsRu = ruList.any { tok.startsWith(it) || it.startsWith(tok) }
                val hitsEn = enList.any { tok.startsWith(it) || it.startsWith(tok) }
                if (hitsRu || hitsEn) {
                    ruList.forEach { addTerm(it, 0.85f) }
                    enList.forEach { addTerm(it, 0.85f) }
                }
            }
        }

        // Vibe chip keywords
        vibe.keywords.forEach { addTerm(it, 1.0f) }

        return weighted.entries.map { it.key to it.value }
    }

    /**
     * Optional AI reranker for "What to Read Tonight?": takes top local candidates
     * and returns top 3 with personalized 1-sentence atmospheric pitches.
     */
    suspend fun enhanceTonightsPickWithAi(
        candidates: List<VibeMatch>,
        moodPrompt: String,
        config: AiTranslatorConfig,
        ratingTasteContext: String = ""
    ): List<VibeMatch> {
        if (!config.isConfigured || candidates.isEmpty()) return candidates.take(3)
        val topPool = candidates.take(12)
        val catalogText = topPool.mapIndexed { idx, match ->
            val b = match.book
            val blurb = (b.annotation.ifBlank { b.openingSnippet }).replace('\n', ' ').take(180)
            val ratingTag = if (b.userRating in 1..5) " | Rated ${b.userRating}/5" else ""
            "[$idx] \"${b.title}\" by ${b.authorNormalized} | Lang: ${b.language.uppercase(Locale.ROOT)} | Genres: ${b.genres.ifBlank { "General" }}$ratingTag | ${match.reason} | Blurb: $blurb"
        }.joinToString("\n")

        val systemPrompt = """
            You are a tasteful personal librarian helping a reader choose a book from THEIR OWN library tonight.
            Pick the best 3 books matching the reader's mood AND personal rating taste (if provided, honor their 4-5/5 favorites and avoid 1-2/5 turnoffs).
            Return ONLY valid JSON:
            {"picks":[{"index":0,"pitch":"One vivid, spoiler-free sentence explaining why this fits tonight's mood."}]}
            Write the pitch in natural English. Keep each pitch under 150 characters. Never invent books not in the list.
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("Reader mood: ${moodPrompt.ifBlank { "Something captivating and memorable" }}")
            if (ratingTasteContext.isNotBlank()) {
                appendLine()
                appendLine(ratingTasteContext)
            }
            appendLine()
            appendLine("Library candidates:")
            append(catalogText)
        }

        val result = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.45,
            maxRetries = 1
        )
        val raw = result.getOrNull() ?: return topPool.take(3)
        return parseAiPicks(raw, topPool).ifEmpty { topPool.take(3) }
    }

    internal fun parseAiPicks(rawResponse: String, pool: List<VibeMatch>): List<VibeMatch> {
        return try {
            val cleaned = rawResponse
                .replace(Regex("^```(?:json)?\\s*", RegexOption.MULTILINE), "")
                .replace(Regex("```\\s*$", RegexOption.MULTILINE), "")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start < 0 || end <= start) return emptyList()
            val json = JSONObject(cleaned.substring(start, end + 1))
            val arr = json.optJSONArray("picks") ?: JSONArray()
            val used = HashSet<Int>()
            val out = mutableListOf<VibeMatch>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val idx = obj.optInt("index", -1)
                val pitch = obj.optString("pitch").trim()
                if (idx in pool.indices && used.add(idx)) {
                    out.add(pool[idx].copy(aiPitch = pitch.takeIf { it.isNotBlank() }))
                }
            }
            out.take(3)
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
