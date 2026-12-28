package com.bookphone.app.data.smartlib

import android.content.Context
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.SeriesBibliographyEntity
import com.bookphone.app.data.parser.CoverGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class BookEnrichmentResult(
    val annotation: String,
    val coverPath: String?,
    val genres: String,
    val publicationYear: Int?,
    val originalTitle: String?,
    val source: String
)

data class OnlineBookCandidate(
    val normalizedKey: String,
    val title: String,
    val author: String,
    val year: Int? = null,
    val genres: String = "",
    val language: String = "unknown",
    val coverUrl: String = "",
    val source: String = "OpenLibrary"
)

/**
 * Online metadata & Series Completeness Radar lookup powered by:
 * 1. FantLab Public API (gold standard for Russian & English SFF cycles, volume numbers & novellas)
 * 2. OpenLibrary Public API (broad international coverage, covers, subjects, publication years)
 */
object MetadataEnricher {

    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val USER_AGENT = "BookPhone/3.2 (Android E-Book Reader)"

    fun canonicalExternalKey(title: String, author: String): String {
        val normTitle = LibraryIntelligence.transliterateCyrillicToLatin(title)
            .replace(Regex("[^a-z0-9]+"), "")
            .take(48)
        val normAuthor = LibraryIntelligence.extractAuthorSurnameKey(author)
            .ifBlank {
                LibraryIntelligence.transliterateCyrillicToLatin(author)
                    .replace(Regex("[^a-z0-9]+"), "")
                    .take(24)
            }
        return if (normAuthor.isNotBlank()) "${normAuthor}__${normTitle}" else normTitle
    }

    /**
     * Searches books online (FantLab for Cyrillic / Russian queries + OpenLibrary globally)
     * so users can rate any book they read outside BookPhone to train their Taste DNA & AI Curator.
     */
    suspend fun searchBooksOnline(query: String): Result<List<OnlineBookCandidate>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            return@withContext Result.failure(IllegalArgumentException("Enter at least 2 characters to search."))
        }
        val hasCyrillic = trimmed.any { it in '\u0400'..'\u04FF' }
        val results = LinkedHashMap<String, OnlineBookCandidate>()

        fun addAllUnique(list: List<OnlineBookCandidate>) {
            for (cand in list) {
                if (cand.title.isBlank() || cand.normalizedKey.isBlank()) continue
                results.putIfAbsent(cand.normalizedKey, cand)
            }
        }

        var lastError: Throwable? = null
        if (hasCyrillic) {
            runCatching { searchFantLabBooks(trimmed) }
                .onSuccess { addAllUnique(it) }
                .onFailure { lastError = it }
            if (results.size < 8) {
                runCatching { searchOpenLibraryBooks(trimmed) }
                    .onSuccess { addAllUnique(it) }
                    .onFailure { if (lastError == null) lastError = it }
            }
        } else {
            runCatching { searchOpenLibraryBooks(trimmed) }
                .onSuccess { addAllUnique(it) }
                .onFailure { lastError = it }
        }

        if (results.isEmpty() && lastError != null) {
            return@withContext Result.failure(
                IllegalStateException("Online search failed. Check your internet connection or add the book manually.")
            )
        }
        Result.success(results.values.take(16))
    }

    internal fun parseOpenLibrarySearchJson(body: String): List<OnlineBookCandidate> {
        val json = JSONObject(body)
        val docs = json.optJSONArray("docs") ?: return emptyList()
        val out = mutableListOf<OnlineBookCandidate>()
        for (i in 0 until minOf(docs.length(), 16)) {
            val doc = docs.optJSONObject(i) ?: continue
            val title = doc.optString("title").trim()
            if (title.isBlank()) continue
            val author = doc.optJSONArray("author_name")?.optString(0)?.trim().orEmpty()
                .ifBlank { "Unknown Author" }
            val year = doc.optInt("first_publish_year", 0).takeIf { it in 1400..2100 }
            val coverId = doc.optInt("cover_i", 0)
            val coverUrl = if (coverId > 0) "https://covers.openlibrary.org/b/id/$coverId-M.jpg" else ""
            val genres = doc.optJSONArray("subject")?.let { arr ->
                (0 until minOf(arr.length(), 14))
                    .mapNotNull { arr.optString(it)?.trim() }
                    .filter { s -> isCleanGenreSubject(s) }
                    .distinctBy { it.lowercase(Locale.ROOT) }
                    .take(4)
                    .joinToString(", ")
            }.orEmpty()
            val lang = doc.optJSONArray("language")?.let { arr ->
                var chosen = "unknown"
                for (l in 0 until minOf(arr.length(), 5)) {
                    val code = arr.optString(l).lowercase(Locale.ROOT)
                    if (code == "eng") {
                        chosen = "en"
                        break
                    }
                    if (code == "rus") chosen = "ru"
                }
                chosen
            } ?: "unknown"
            val key = canonicalExternalKey(title, author)
            if (key.isNotBlank()) {
                out.add(
                    OnlineBookCandidate(
                        normalizedKey = key,
                        title = title,
                        author = author,
                        year = year,
                        genres = genres,
                        language = lang,
                        coverUrl = coverUrl,
                        source = "OpenLibrary"
                    )
                )
            }
        }
        return out
    }

    internal fun parseFantLabSearchJson(body: String): List<OnlineBookCandidate> {
        val arr = parseJsonArrayOrField(body, "matches")
        val out = mutableListOf<OnlineBookCandidate>()
        for (i in 0 until minOf(arr.length(), 16)) {
            val item = arr.optJSONObject(i) ?: continue
            val typeName = item.optString("work_type_name").lowercase(Locale.ROOT)
            if (typeName.contains("антолог") || typeName.contains("сборник") || typeName.contains("журнал")) continue
            val titleRu = item.optString("rusname").trim()
            val titleOrig = item.optString("name").trim()
            val title = titleRu.ifBlank { titleOrig }
            if (title.isBlank()) continue
            val author = item.optString("fullname").trim()
                .ifBlank { item.optString("autor_rusname").trim() }
                .ifBlank { item.optString("autor_name").trim() }
                .ifBlank { "Unknown Author" }
            val year = item.optInt("year", 0).takeIf { it in 1400..2100 }
            val picRel = item.optString("pic_edition_id").trim().takeIf { it.isNotBlank() && it != "0" }
            val coverUrl = if (picRel != null) "https://data.fantlab.ru/images/editions/small/$picRel" else ""
            val key = canonicalExternalKey(title, author)
            if (key.isNotBlank()) {
                out.add(
                    OnlineBookCandidate(
                        normalizedKey = key,
                        title = title,
                        author = author,
                        year = year,
                        genres = typeName.replaceFirstChar { it.uppercase() }.takeIf { it.isNotBlank() }.orEmpty(),
                        language = if (titleRu.isNotBlank()) "ru" else "en",
                        coverUrl = coverUrl,
                        source = "FantLab"
                    )
                )
            }
        }
        return out
    }

    private fun isCleanGenreSubject(raw: String): Boolean {
        if (raw.length !in 3..26) return false
        if (raw.contains('(') || raw.contains(')') || raw.contains(':') || raw.contains("--")) return false
        val low = raw.lowercase(Locale.ROOT)
        if (low.startsWith("nyt") || low.contains("daisy") || low.contains("accessible") ||
            low.contains("large type") || low.contains("reading level") || low.contains("bestseller") ||
            low.contains("award") || low.contains("translation") || low.contains("in literature") ||
            low.contains("open library") || low.contains("internet archive")
        ) return false
        return true
    }

    private fun searchOpenLibraryBooks(query: String): List<OnlineBookCandidate> {
        val q = URLEncoder.encode(query, "UTF-8")
        val body = httpGet(
            "https://openlibrary.org/search.json?q=$q&limit=14&fields=title,author_name,first_publish_year,cover_i,subject,language"
        ) ?: error("OpenLibrary unavailable")
        return parseOpenLibrarySearchJson(body)
    }

    private fun searchFantLabBooks(query: String): List<OnlineBookCandidate> {
        val q = URLEncoder.encode(query, "UTF-8")
        val body = httpGet("https://api.fantlab.ru/search-works?q=$q&onlymatches=1") ?: error("FantLab unavailable")
        return parseFantLabSearchJson(body)
    }

    suspend fun fetchSeriesBibliography(
        seriesName: String,
        authorName: String
    ): Result<List<SeriesBibliographyEntity>> = withContext(Dispatchers.IO) {
        val seriesKey = LibraryIntelligence.canonicalSeriesKey(seriesName, authorName)
        if (seriesName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Empty series name"))
        }

        // 1. Try FantLab first (best cycle ordering for RU/EN fantasy & sci-fi)
        val fantLabResult = runCatching { queryFantLabCycle(seriesName, authorName, seriesKey) }.getOrNull()
        if (!fantLabResult.isNullOrEmpty()) {
            return@withContext Result.success(fantLabResult)
        }

        // 2. Fallback to OpenLibrary search
        val openLibResult = runCatching { queryOpenLibrarySeries(seriesName, authorName, seriesKey) }.getOrNull()
        if (!openLibResult.isNullOrEmpty()) {
            return@withContext Result.success(openLibResult)
        }

        Result.failure(IllegalStateException("No cycle bibliography found online for \"$seriesName\""))
    }

    suspend fun enrichBook(
        context: Context,
        book: BookEntity
    ): Result<BookEnrichmentResult> = withContext(Dispatchers.IO) {
        // Try OpenLibrary first for English/international books, FantLab first for Russian books
        val preferFantLab = book.language.equals("ru", ignoreCase = true)
        val first = if (preferFantLab) {
            runCatching { enrichFromFantLab(context, book) }.getOrNull()
        } else {
            runCatching { enrichFromOpenLibrary(context, book) }.getOrNull()
        }
        if (first != null && hasUsefulData(first)) {
            return@withContext Result.success(first)
        }

        val second = if (preferFantLab) {
            runCatching { enrichFromOpenLibrary(context, book) }.getOrNull()
        } else {
            runCatching { enrichFromFantLab(context, book) }.getOrNull()
        }
        if (second != null && hasUsefulData(second)) {
            return@withContext Result.success(second)
        }

        Result.failure(IllegalStateException("Could not find online metadata for \"${book.title}\""))
    }

    private fun hasUsefulData(res: BookEnrichmentResult): Boolean {
        return res.annotation.isNotBlank() ||
            !res.coverPath.isNullOrBlank() ||
            res.genres.isNotBlank() ||
            res.publicationYear != null ||
            !res.originalTitle.isNullOrBlank()
    }

    private fun queryFantLabCycle(
        seriesName: String,
        authorName: String,
        seriesKey: String
    ): List<SeriesBibliographyEntity> {
        val surname = authorName.trim().substringAfterLast(' ')
        val q = URLEncoder.encode("$seriesName $surname".trim(), "UTF-8")
        val searchBody = httpGet("https://api.fantlab.ru/search-works?q=$q&onlymatches=1") ?: return emptyList()
        val searchArr = parseJsonArrayOrField(searchBody, "matches")
        if (searchArr.length() == 0) return emptyList()

        // Prefer cycle/series type entry
        var bestCycleId: Int? = null
        val targetNorm = LibraryIntelligence.transliterateCyrillicToLatin(seriesName).lowercase(Locale.ROOT)
        for (i in 0 until minOf(searchArr.length(), 10)) {
            val item = searchArr.optJSONObject(i) ?: continue
            val workId = item.optInt("work_id", -1).takeIf { it > 0 } ?: continue
            val typeName = item.optString("work_type_name").lowercase(Locale.ROOT)
            val nameRu = item.optString("rusname")
            val nameOrig = item.optString("name")
            val isCycle = typeName.contains("цикл") || typeName.contains("сери") || typeName.contains("cycle") ||
                item.optInt("work_type_id", -1) == 4
            if (isCycle) {
                bestCycleId = workId
                val matchText = LibraryIntelligence.transliterateCyrillicToLatin("$nameRu $nameOrig").lowercase(Locale.ROOT)
                if (matchText.contains(targetNorm.take(6))) break
            }
        }
        val cycleId = bestCycleId ?: return emptyList()

        val detailBody = httpGet("https://api.fantlab.ru/work/$cycleId") ?: return emptyList()
        val detail = JSONObject(detailBody)
        val children = detail.optJSONArray("children") ?: return emptyList()

        val entries = mutableListOf<SeriesBibliographyEntity>()
        var nextOrder = 1f
        for (i in 0 until children.length()) {
            val child = children.optJSONObject(i) ?: continue
            val titleRu = child.optString("work_name").trim()
            val titleEn = child.optString("work_name_orig").trim()
            if (titleRu.isBlank() && titleEn.isBlank()) continue

            val typeStr = child.optString("work_type").lowercase(Locale.ROOT)
            // Skip nested anthology/misc unless it's a novel/novella/story
            if (typeStr.contains("антолог") || typeStr.contains("сборник")) continue
            val isNovella = typeStr.contains("повест") || typeStr.contains("рассказ") || typeStr.contains("novella")
            val year = child.optInt("work_year", 0).takeIf { it in 1400..2100 }
            val explicitIdx = child.optString("number").replace(',', '.').toFloatOrNull()
            val orderIndex = explicitIdx ?: if (isNovella && nextOrder > 1f) {
                (nextOrder - 0.5f)
            } else {
                val assigned = nextOrder
                nextOrder += 1f
                assigned
            }

            entries.add(
                SeriesBibliographyEntity(
                    seriesKey = seriesKey,
                    orderIndex = orderIndex,
                    titleRu = titleRu,
                    titleEn = titleEn,
                    year = year,
                    isNovella = isNovella,
                    source = "FantLab"
                )
            )
        }
        return entries.distinctBy { it.orderIndex }.sortedBy { it.orderIndex }
    }

    private fun queryOpenLibrarySeries(
        seriesName: String,
        authorName: String,
        seriesKey: String
    ): List<SeriesBibliographyEntity> {
        val q = URLEncoder.encode("$seriesName $authorName".trim(), "UTF-8")
        val body = httpGet("https://openlibrary.org/search.json?q=$q&limit=18&fields=title,author_name,first_publish_year")
            ?: return emptyList()
        val json = JSONObject(body)
        val docs = json.optJSONArray("docs") ?: return emptyList()
        if (docs.length() == 0) return emptyList()

        val surnameKey = LibraryIntelligence.extractAuthorSurnameKey(authorName)
        val candidates = mutableListOf<Pair<Int?, String>>()
        val seenTitles = HashSet<String>()

        for (i in 0 until docs.length()) {
            val doc = docs.optJSONObject(i) ?: continue
            val title = doc.optString("title").trim()
            if (title.isBlank()) continue
            val authorsArr = doc.optJSONArray("author_name")
            if (surnameKey.length >= 3 && authorsArr != null && authorsArr.length() > 0) {
                var authorMatch = false
                for (a in 0 until authorsArr.length()) {
                    val key = LibraryIntelligence.extractAuthorSurnameKey(authorsArr.optString(a))
                    if (key == surnameKey || LibraryIntelligence.levenshtein(key, surnameKey) <= 1) {
                        authorMatch = true
                        break
                    }
                }
                if (!authorMatch) continue
            }
            val normT = title.lowercase(Locale.ROOT).replace(Regex("[^a-zа-я0-9]"), "")
            if (normT.isBlank() || !seenTitles.add(normT)) continue
            val year = doc.optInt("first_publish_year", 0).takeIf { it in 1400..2100 }
            candidates.add(year to title)
        }

        val sorted = candidates.sortedWith(compareBy<Pair<Int?, String>> { it.first ?: 9999 }.thenBy { it.second })
        return sorted.take(12).mapIndexed { idx, (year, title) ->
            SeriesBibliographyEntity(
                seriesKey = seriesKey,
                orderIndex = (idx + 1).toFloat(),
                titleRu = "",
                titleEn = title,
                year = year,
                isNovella = false,
                source = "OpenLibrary"
            )
        }
    }

    private fun enrichFromOpenLibrary(context: Context, book: BookEntity): BookEnrichmentResult? {
        val titleQ = URLEncoder.encode(book.originalTitle?.takeIf { it.isNotBlank() } ?: book.title, "UTF-8")
        val authorQ = URLEncoder.encode(book.authorNormalized, "UTF-8")
        val body = httpGet(
            "https://openlibrary.org/search.json?title=$titleQ&author=$authorQ&limit=4&fields=key,title,first_publish_year,cover_i,subject"
        ) ?: return null
        val json = JSONObject(body)
        val docs = json.optJSONArray("docs") ?: return null
        val doc = docs.optJSONObject(0) ?: return null

        val year = doc.optInt("first_publish_year", 0).takeIf { it in 1400..2100 }
        val workKey = doc.optString("key").trim()
        val origTitle = doc.optString("title").trim().takeIf { it.isNotBlank() }
        val subjects = doc.optJSONArray("subject")?.let { arr ->
            (0 until minOf(arr.length(), 5))
                .mapNotNull { arr.optString(it)?.trim()?.takeIf { s -> s.length in 2..28 } }
                .distinct()
                .joinToString(", ")
        }.orEmpty()

        var annotation = ""
        if (workKey.startsWith("/works/")) {
            val workBody = httpGet("https://openlibrary.org$workKey.json")
            if (workBody != null) {
                val workJson = JSONObject(workBody)
                val desc = workJson.opt("description")
                annotation = when (desc) {
                    is String -> desc.trim()
                    is JSONObject -> desc.optString("value").trim()
                    else -> ""
                }.take(1600)
            }
        }

        var savedCover: String? = null
        if (book.coverPath.isNullOrBlank()) {
            val coverId = doc.optInt("cover_i", 0)
            if (coverId > 0) {
                val bytes = httpGetBytes("https://covers.openlibrary.org/b/id/$coverId-L.jpg")
                if (bytes != null && bytes.size > 2048) {
                    savedCover = CoverGenerator.saveCoverThumbnail(context, "ol_${book.id}_$coverId", bytes)
                }
            }
        }

        return BookEnrichmentResult(
            annotation = annotation,
            coverPath = savedCover,
            genres = subjects,
            publicationYear = year,
            originalTitle = origTitle,
            source = "OpenLibrary"
        )
    }

    private fun enrichFromFantLab(context: Context, book: BookEntity): BookEnrichmentResult? {
        val surname = book.authorNormalized.substringAfterLast(' ')
        val q = URLEncoder.encode("${book.title} $surname".trim(), "UTF-8")
        val body = httpGet("https://api.fantlab.ru/search-works?q=$q&onlymatches=1") ?: return null
        val arr = parseJsonArrayOrField(body, "matches")
        val first = arr.optJSONObject(0) ?: return null
        val workId = first.optInt("work_id", -1).takeIf { it > 0 } ?: return null

        val detailBody = httpGet("https://api.fantlab.ru/work/$workId") ?: return null
        val detail = JSONObject(detailBody)
        val annotation = detail.optString("work_description").trim().take(1600)
        val year = detail.optInt("work_year", 0).takeIf { it in 1400..2100 }
        val origTitle = detail.optString("work_name_orig").trim().takeIf { it.isNotBlank() }

        val genresList = mutableListOf<String>()
        val classificatory = detail.optJSONObject("classificatory")
        val genreGroups = classificatory?.optJSONArray("genre_group")
        if (genreGroups != null) {
            for (g in 0 until minOf(genreGroups.length(), 2)) {
                val grp = genreGroups.optJSONObject(g) ?: continue
                val genreItems = grp.optJSONArray("genre") ?: continue
                for (j in 0 until minOf(genreItems.length(), 4)) {
                    val label = genreItems.optJSONObject(j)?.optString("label")?.trim().orEmpty()
                    if (label.isNotBlank()) genresList.add(label)
                }
            }
        }

        var savedCover: String? = null
        if (book.coverPath.isNullOrBlank()) {
            val imgRel = detail.optString("image").trim()
            if (imgRel.isNotBlank()) {
                val imgUrl = if (imgRel.startsWith("http")) imgRel else "https://fantlab.ru$imgRel"
                val bytes = httpGetBytes(imgUrl)
                if (bytes != null && bytes.size > 2048) {
                    savedCover = CoverGenerator.saveCoverThumbnail(context, "fl_${book.id}_$workId", bytes)
                }
            }
        }

        return BookEnrichmentResult(
            annotation = annotation,
            coverPath = savedCover,
            genres = genresList.distinct().take(5).joinToString(", "),
            publicationYear = year,
            originalTitle = origTitle,
            source = "FantLab"
        )
    }

    private fun parseJsonArrayOrField(body: String, field: String): JSONArray {
        val trimmed = body.trim()
        return if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else if (trimmed.startsWith("{")) {
            JSONObject(trimmed).optJSONArray(field) ?: JSONArray()
        } else {
            JSONArray()
        }
    }

    private fun httpGet(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetBytes(urlStr: String): ByteArray? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
