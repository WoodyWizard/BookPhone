package com.bookphone.app.data.companion

import android.content.Context
import com.bookphone.app.data.booktranslate.OpenAiCompatClient
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.ChapterDigestEntity
import com.bookphone.app.data.db.LoreEntity
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.BookLoader
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.prefs.AiTranslatorConfig
import com.bookphone.app.data.translate.EnglishAiCoach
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
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

enum class BookAnalysisPhase(val label: String) {
    PREPARING("Preparing chapters..."),
    ANALYZING("Analyzing chapters..."),
    OFFLINE_SCAN("Scanning cast offline..."),
    COMPLETED("Analysis complete"),
    FAILED("Analysis failed"),
    CANCELLED("Cancelled")
}

data class BookAnalysisJobState(
    val bookId: Long,
    val bookTitle: String,
    val phase: BookAnalysisPhase = BookAnalysisPhase.PREPARING,
    val currentChapter: Int = 0,
    val totalChapters: Int = 0,
    val currentChapterTitle: String = "",
    val charactersFound: Int = 0,
    val progress: Float = 0f,
    val errorMessage: String? = null,
    val isOfflineOnly: Boolean = false,
    val startedAtMillis: Long = System.currentTimeMillis()
) {
    val isActive: Boolean
        get() = phase == BookAnalysisPhase.PREPARING ||
            phase == BookAnalysisPhase.ANALYZING ||
            phase == BookAnalysisPhase.OFFLINE_SCAN
}

/**
 * Independent Full-Book AI Analysis Engine (paralleling BookTranslationManager).
 * Runs chapter-by-chapter across the entire book, storing:
 *  - Chapter Intro Cards & End-of-Chapter Debriefs (POV, location, time, hook, bullets, cast)
 *  - Canonical Characters with stable semantic color slots, factions, roles
 *  - Immutable per-chapter spoiler-gated snapshots so reading Ch. N NEVER leaks Ch. N+1 facts!
 */
class BookAnalysisManager(
    private val context: Context,
    private val database: BookPhoneDatabase,
    private val appScope: CoroutineScope
) {
    private val companionDao = database.companionDao()
    private val _jobs = MutableStateFlow<Map<Long, BookAnalysisJobState>>(emptyMap())
    val jobs: StateFlow<Map<Long, BookAnalysisJobState>> = _jobs.asStateFlow()

    private val runningJobs = mutableMapOf<Long, Job>()

    fun startFullBookAnalysis(
        book: BookEntity,
        config: AiTranslatorConfig,
        forceRebuild: Boolean = false
    ) {
        if (runningJobs[book.id]?.isActive == true) return

        val job = appScope.launch(Dispatchers.IO) {
            try {
                updateJob(
                    BookAnalysisJobState(
                        bookId = book.id,
                        bookTitle = book.title,
                        phase = BookAnalysisPhase.PREPARING
                    )
                )

                val doc = BookLoader.loadDocument(context, book)
                val totalChapters = doc.chapters.size.coerceAtLeast(1)

                if (forceRebuild) {
                    companionDao.clearDigestsForBook(book.id)
                    companionDao.clearLoreForBook(book.id)
                }

                // If no AI key configured, still deliver a fast 100% offline cast & chapter index scan!
                if (!config.isConfigured) {
                    runOfflineAnalysisInternal(book, doc)
                    return@launch
                }

                val existingDigests = companionDao.getAllDigestsSync(book.id).associateBy { it.chapterIndex }
                val existingLore = companionDao.getAllLoreForBookSync(book.id)
                var nextColorSlot = existingLore.size

                for (chIdx in doc.chapters.indices) {
                    coroutineContext.ensureActive()
                    val chapter = doc.chapters[chIdx]
                    val slice = extractChapterText(chapter)
                    if (slice.length < 60) continue

                    val hash = shortHash(slice)
                    val prevDigest = existingDigests[chIdx]
                    val alreadyRich = prevDigest != null &&
                        prevDigest.contentHash == hash &&
                        prevDigest.sceneHook.isNotBlank()

                    val knownEntities = companionDao.getAllLoreForBookSync(book.id)
                    updateJob(
                        BookAnalysisJobState(
                            bookId = book.id,
                            bookTitle = book.title,
                            phase = BookAnalysisPhase.ANALYZING,
                            currentChapter = chIdx + 1,
                            totalChapters = totalChapters,
                            currentChapterTitle = chapter.title.ifBlank { "Chapter ${chIdx + 1}" },
                            charactersFound = knownEntities.size,
                            progress = (chIdx.toFloat() / totalChapters.toFloat()).coerceIn(0.02f, 0.99f)
                        )
                    )

                    if (alreadyRich) continue

                    val knownNames = knownEntities
                        .filter { it.category.equals("CHARACTER", ignoreCase = true) }
                        .map { it.canonicalName }
                        .take(30)

                    val aiResult = analyzeChapterWithAi(
                        book = book,
                        chapterIndex = chIdx,
                        chapterTitle = chapter.title.ifBlank { "Chapter ${chIdx + 1}" },
                        chapterText = slice.take(8500),
                        knownNames = knownNames,
                        config = config
                    )

                    val parsed = aiResult.getOrElse { err ->
                        throw err
                    }

                    val presentNames = (parsed.presentCharacters + parsed.entities.filter {
                        it.category.equals("CHARACTER", ignoreCase = true)
                    }.map { it.canonicalName }).distinct().take(16)

                    companionDao.upsertDigest(
                        ChapterDigestEntity(
                            bookId = book.id,
                            chapterIndex = chIdx,
                            contentHash = hash,
                            summaryRu = parsed.summaryRu,
                            summaryEn = parsed.summaryEn,
                            endSceneState = parsed.endSceneState,
                            loreDeltasJson = parsed.rawEntitiesJson,
                            mysteriesJson = parsed.rawMysteriesJson,
                            chapterTitle = chapter.title.ifBlank { "Chapter ${chIdx + 1}" },
                            povCharacter = parsed.povCharacter,
                            settingLocation = parsed.settingLocation,
                            settingTime = parsed.settingTime,
                            sceneHook = parsed.sceneHook.ifBlank { parsed.summaryRu.take(140) },
                            debriefBulletsJson = JSONArray(parsed.debriefBullets).toString(),
                            presentCharactersJson = JSONArray(presentNames).toString()
                        )
                    )

                    for (ent in parsed.entities) {
                        val prev = companionDao.findLoreByName(book.id, ent.canonicalName)
                        val assignedSlot = if (prev != null && prev.colorSlot >= 0) {
                            prev.colorSlot
                        } else {
                            (nextColorSlot++ % 8)
                        }
                        val firstMention = if (prev != null && prev.firstChapter <= chIdx) {
                            prev.firstChapter to prev.firstCharOffset
                        } else {
                            findFirstMentionInChapter(chapter, listOf(ent.canonicalName) + ent.aliases)
                                ?.let { chIdx to it }
                                ?: (chIdx to 0)
                        }
                        val mergedAliases = (SpoilerFreeCompanion.parseStringArray(prev?.aliasesJson) + ent.aliases)
                            .map { it.trim() }
                            .filter { it.isNotEmpty() && !it.equals(ent.canonicalName, ignoreCase = true) }
                            .distinct()
                            .take(8)
                        val mergedEdges = mergeEdges(SpoilerFreeCompanion.parseEdges(prev?.edgesJson), ent.edges)
                        val updatedSnapshots = appendChapterSnapshot(
                            existingJson = prev?.chapterSnapshotsJson.orEmpty(),
                            chapterIndex = chIdx,
                            blurbRu = ent.blurbRu,
                            blurbEn = ent.blurbEn,
                            status = ent.statusTag,
                            edges = ent.edges
                        )

                        companionDao.upsertLore(
                            LoreEntity(
                                id = prev?.id ?: 0L,
                                bookId = book.id,
                                canonicalName = prev?.canonicalName ?: ent.canonicalName,
                                aliasesJson = JSONArray(mergedAliases).toString(),
                                category = prev?.category?.ifBlank { ent.category } ?: ent.category,
                                firstChapter = minOf(prev?.firstChapter ?: firstMention.first, firstMention.first),
                                firstCharOffset = if (prev != null && prev.firstChapter <= firstMention.first) {
                                    prev.firstCharOffset
                                } else {
                                    firstMention.second
                                },
                                blurbRu = ent.blurbRu.ifBlank { prev?.blurbRu.orEmpty() },
                                blurbEn = ent.blurbEn.ifBlank { prev?.blurbEn.orEmpty() },
                                statusTag = ent.statusTag.ifBlank { prev?.statusTag.orEmpty() },
                                edgesJson = encodeEdges(mergedEdges),
                                upToChapter = maxOf(prev?.upToChapter ?: 0, chIdx),
                                colorSlot = assignedSlot,
                                faction = ent.faction.ifBlank { prev?.faction.orEmpty() },
                                roleTag = ent.roleTag.ifBlank { prev?.roleTag.orEmpty() },
                                chapterSnapshotsJson = updatedSnapshots
                            )
                        )
                    }
                }

                val finalCast = companionDao.getAllLoreForBookSync(book.id).size
                updateJob(
                    BookAnalysisJobState(
                        bookId = book.id,
                        bookTitle = book.title,
                        phase = BookAnalysisPhase.COMPLETED,
                        currentChapter = totalChapters,
                        totalChapters = totalChapters,
                        charactersFound = finalCast,
                        progress = 1f
                    )
                )
            } catch (_: CancellationException) {
                updateJob(
                    _jobs.value[book.id]?.copy(phase = BookAnalysisPhase.CANCELLED)
                        ?: BookAnalysisJobState(book.id, book.title, phase = BookAnalysisPhase.CANCELLED)
                )
            } catch (t: Throwable) {
                updateJob(
                    (_jobs.value[book.id] ?: BookAnalysisJobState(book.id, book.title)).copy(
                        phase = BookAnalysisPhase.FAILED,
                        errorMessage = t.message ?: "Book analysis failed"
                    )
                )
            } finally {
                runningJobs.remove(book.id)
            }
        }
        runningJobs[book.id] = job
    }

    fun cancelAnalysis(bookId: Long) {
        runningJobs[bookId]?.cancel()
        runningJobs.remove(bookId)
    }

    fun dismissJob(bookId: Long) {
        _jobs.update { it - bookId }
    }

    private suspend fun runOfflineAnalysisInternal(book: BookEntity, doc: BookDocument) {
        val total = doc.chapters.size.coerceAtLeast(1)
        updateJob(
            BookAnalysisJobState(
                bookId = book.id,
                bookTitle = book.title,
                phase = BookAnalysisPhase.OFFLINE_SCAN,
                totalChapters = total,
                isOfflineOnly = true
            )
        )

        val localCast = extractOfflineCast(book.id, doc)
        localCast.forEachIndexed { idx, ent ->
            val prev = companionDao.findLoreByName(book.id, ent.canonicalName)
            companionDao.upsertLore(
                ent.copy(
                    id = prev?.id ?: 0L,
                    colorSlot = if (prev != null && prev.colorSlot >= 0) prev.colorSlot else (idx % 8)
                )
            )
        }

        val castNames = localCast.map { it.canonicalName }
        doc.chapters.forEachIndexed { chIdx, chapter ->
            val text = extractChapterText(chapter)
            val present = castNames.filter { name ->
                text.contains(name, ignoreCase = false)
            }.take(10)
            val firstSentence = text.split(Regex("(?<=[.!?])\\s+"))
                .firstOrNull { it.length > 24 }
                ?.take(140)
                .orEmpty()
            val prev = companionDao.getDigestsUpTo(book.id, chIdx).lastOrNull { it.chapterIndex == chIdx }
            if (prev == null || prev.sceneHook.isBlank()) {
                companionDao.upsertDigest(
                    ChapterDigestEntity(
                        bookId = book.id,
                        chapterIndex = chIdx,
                        contentHash = shortHash(text),
                        summaryRu = prev?.summaryRu.orEmpty(),
                        summaryEn = prev?.summaryEn.orEmpty(),
                        endSceneState = prev?.endSceneState.orEmpty(),
                        chapterTitle = chapter.title.ifBlank { "Chapter ${chIdx + 1}" },
                        povCharacter = present.firstOrNull().orEmpty(),
                        sceneHook = firstSentence,
                        presentCharactersJson = JSONArray(present).toString()
                    )
                )
            }
        }

        updateJob(
            BookAnalysisJobState(
                bookId = book.id,
                bookTitle = book.title,
                phase = BookAnalysisPhase.COMPLETED,
                currentChapter = total,
                totalChapters = total,
                charactersFound = localCast.size,
                progress = 1f,
                isOfflineOnly = true
            )
        )
    }

    private data class ParsedChapterAnalysis(
        val summaryRu: String,
        val summaryEn: String,
        val endSceneState: String,
        val povCharacter: String,
        val settingLocation: String,
        val settingTime: String,
        val sceneHook: String,
        val debriefBullets: List<String>,
        val presentCharacters: List<String>,
        val entities: List<ParsedCharacter>,
        val rawEntitiesJson: String,
        val rawMysteriesJson: String
    )

    private data class ParsedCharacter(
        val canonicalName: String,
        val aliases: List<String>,
        val category: String,
        val faction: String,
        val roleTag: String,
        val blurbRu: String,
        val blurbEn: String,
        val statusTag: String,
        val edges: List<LoreEdge>
    )

    private suspend fun analyzeChapterWithAi(
        book: BookEntity,
        chapterIndex: Int,
        chapterTitle: String,
        chapterText: String,
        knownNames: List<String>,
        config: AiTranslatorConfig
    ): Result<ParsedChapterAnalysis> {
        val systemPrompt = """
            You are a literary analyst indexing one chapter of "${book.title}" by ${book.authorNormalized}.
            CRITICAL: Describe ONLY events, traits, and relationships directly shown in THIS chapter. Do NOT mention anything outside this excerpt.
            Reuse canonical character names from known_characters when referring to the same person.
            Return ONLY valid JSON:
            {
              "pov": "POV character name or empty string",
              "location": "short setting/location (2-5 words)",
              "time_label": "short time/date marker if clear, else empty",
              "scene_hook": "1 vivid spoiler-safe Russian sentence capturing what happens in this chapter",
              "summary_ru": "2-3 sentences in Russian summarizing this chapter",
              "summary_en": "2 sentences in English summarizing this chapter",
              "end_scene_state": "1 short phrase of where the chapter ends",
              "debrief_bullets": ["short key shift 1 in Russian", "key shift 2", "key shift 3"],
              "present_characters": ["Canonical Name 1", "Canonical Name 2"],
              "characters": [
                {
                  "name": "Canonical Name",
                  "aliases": ["Nickname"],
                  "category": "CHARACTER",
                  "faction": "faction/family/group or empty",
                  "role": "Protagonist|Ally|Rival|Antagonist|Mentor|Supporting",
                  "blurb_ru": "1 concise Russian sentence of who they are up to this chapter",
                  "blurb_en": "1 concise English sentence",
                  "status": "Active|Missing|Injured|Allied|Suspect|Deceased",
                  "edges": [{"target": "Other Canonical Name", "relation": "ally / sister / rival / employer"}]
                }
              ],
              "mysteries": [
                {"question": "short unanswered question in Russian", "status": "OPEN"}
              ]
            }
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("Chapter ${chapterIndex + 1}: $chapterTitle")
            if (knownNames.isNotEmpty()) {
                appendLine("known_characters: ${knownNames.joinToString(", ")}")
            }
            appendLine()
            append(chapterText)
        }

        val rawRes = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.18
        )

        return rawRes.map { rawText -> parseChapterAnalysisJson(rawText) }
    }

    private fun extractOfflineCast(bookId: Long, doc: BookDocument): List<LoreEntity> {
        val stopWords = setOf(
            "The", "And", "But", "For", "Nor", "Yet", "She", "His", "Her", "They", "Then", "When",
            "Where", "While", "After", "Before", "There", "Here", "This", "That", "What", "Chapter",
            "Part", "Book", "Prologue", "Epilogue", "Section", "Monday", "Tuesday", "Wednesday",
            "Thursday", "Friday", "Saturday", "Sunday", "January", "February", "March", "April",
            "June", "July", "August", "September", "October", "November", "December",
            "Глава", "Часть", "Книга", "Пролог", "Эпилог", "Когда", "Потом", "Тогда", "Однако",
            "После", "Перед", "Здесь", "Там", "Этот", "Она", "Они", "Его"
        )
        val regex = Regex("\\b([A-ZА-ЯЁ][a-zа-яё]{2,}(?:\\s+[A-ZА-ЯЁ][a-zа-яё]{2,})?)\\b")
        val counts = HashMap<String, Int>()
        val firstPos = HashMap<String, Pair<Int, Int>>()
        val chapterPresence = HashMap<String, MutableSet<Int>>()

        doc.chapters.forEachIndexed { chIdx, chapter ->
            var charCursor = 0
            for (blk in chapter.blocks) {
                val txt = when (blk) {
                    is DocBlock.Paragraph -> blk.text
                    is DocBlock.Quote -> blk.text
                    else -> ""
                }
                if (txt.isNotEmpty()) {
                    regex.findAll(txt).forEach { m ->
                        val cand = m.value.trim()
                        if (cand !in stopWords && !cand.startsWith("The ")) {
                            // Ignore sentence-initial single words unless they repeat
                            val atSentenceStart = m.range.first == 0 ||
                                (m.range.first >= 2 && txt[m.range.first - 2] in ".!?\"«")
                            if (!atSentenceStart || cand.contains(' ')) {
                                counts[cand] = (counts[cand] ?: 0) + 1
                                firstPos.putIfAbsent(cand, chIdx to (charCursor + m.range.first))
                                chapterPresence.getOrPut(cand) { LinkedHashSet() }.add(chIdx)
                            }
                        }
                    }
                    charCursor += txt.length + 1
                }
            }
        }

        val topNames = counts.entries
            .filter { it.value >= 2 }
            .sortedByDescending { it.value }
            .take(18)
            .map { it.key }

        return topNames.mapIndexed { idx, name ->
            val fp = firstPos[name] ?: (0 to 0)
            val myChapters = chapterPresence[name].orEmpty()
            val coEdges = topNames.filter { other ->
                other != name && (chapterPresence[other].orEmpty().intersect(myChapters).isNotEmpty())
            }.take(3).map { LoreEdge(it, "shares scene") }

            LoreEntity(
                bookId = bookId,
                canonicalName = name,
                aliasesJson = "[]",
                category = "CHARACTER",
                firstChapter = fp.first,
                firstCharOffset = fp.second,
                blurbRu = "Упоминается ${counts[name] ?: 1} раз(а), начиная с главы ${fp.first + 1}.",
                blurbEn = "Appears ${counts[name] ?: 1} times starting in Ch. ${fp.first + 1}.",
                statusTag = "Active",
                edgesJson = encodeEdges(coEdges),
                upToChapter = doc.chapters.lastIndex.coerceAtLeast(0),
                colorSlot = idx % 8,
                roleTag = if (idx < 3) "Main Cast" else "Cast"
            )
        }
    }

    private fun extractChapterText(chapter: com.bookphone.app.data.parser.BookChapter): String {
        val sb = StringBuilder()
        for (blk in chapter.blocks) {
            val txt = when (blk) {
                is DocBlock.Heading -> blk.text
                is DocBlock.Paragraph -> blk.text
                is DocBlock.Quote -> blk.text
                is DocBlock.Poem -> blk.lines.joinToString("\n")
                else -> ""
            }
            if (txt.isNotBlank()) {
                sb.append(txt).append("\n\n")
            }
        }
        return sb.toString().trim()
    }

    private fun findFirstMentionInChapter(
        chapter: com.bookphone.app.data.parser.BookChapter,
        names: List<String>
    ): Int? {
        val cleanNames = names.map { it.trim() }.filter { it.length >= 3 }
        if (cleanNames.isEmpty()) return null
        var cursor = 0
        for (blk in chapter.blocks) {
            val txt = when (blk) {
                is DocBlock.Paragraph -> blk.text
                is DocBlock.Quote -> blk.text
                is DocBlock.Heading -> blk.text
                else -> ""
            }
            for (n in cleanNames) {
                val idx = txt.indexOf(n, ignoreCase = true)
                if (idx >= 0) return cursor + idx
            }
            cursor += txt.length + 1
        }
        return null
    }

    private fun updateJob(state: BookAnalysisJobState) {
        _jobs.update { it + (state.bookId to state) }
    }

    companion object {

        internal fun appendChapterSnapshot(
            existingJson: String,
            chapterIndex: Int,
            blurbRu: String,
            blurbEn: String,
            status: String,
            edges: List<LoreEdge>
        ): String {
            val list = mutableListOf<JSONObject>()
            if (existingJson.isNotBlank() && existingJson != "[]") {
                runCatching {
                    val arr = JSONArray(existingJson)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        if (obj.optInt("chapter", -1) != chapterIndex) {
                            list.add(obj)
                        }
                    }
                }
            }
            val snap = JSONObject().apply {
                put("chapter", chapterIndex)
                put("blurbRu", blurbRu)
                put("blurbEn", blurbEn)
                put("status", status)
                put("edges", JSONArray().apply {
                    edges.forEach { e ->
                        put(JSONObject().put("target", e.target).put("relation", e.relation))
                    }
                })
            }
            list.add(snap)
            list.sortBy { it.optInt("chapter", 0) }
            val out = JSONArray()
            list.forEach { out.put(it) }
            return out.toString()
        }

        private fun parseChapterAnalysisJson(rawText: String): ParsedChapterAnalysis {
            val jsonStr = EnglishAiCoach.extractJsonObject(rawText)
            if (jsonStr != null) {
                try {
                    val obj = JSONObject(jsonStr)
                    val bullets = mutableListOf<String>()
                    obj.optJSONArray("debrief_bullets")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val b = arr.optString(i).trim()
                            if (b.isNotEmpty()) bullets.add(b)
                        }
                    }
                    val present = mutableListOf<String>()
                    obj.optJSONArray("present_characters")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val p = arr.optString(i).trim()
                            if (p.isNotEmpty()) present.add(p)
                        }
                    }
                    val charsArr = obj.optJSONArray("characters") ?: obj.optJSONArray("entities") ?: JSONArray()
                    val parsedChars = mutableListOf<ParsedCharacter>()
                    for (i in 0 until charsArr.length()) {
                        val c = charsArr.optJSONObject(i) ?: continue
                        val name = c.optString("name").trim()
                        if (name.length < 2) continue
                        val aliases = mutableListOf<String>()
                        c.optJSONArray("aliases")?.let { a ->
                            for (j in 0 until a.length()) {
                                val al = a.optString(j).trim()
                                if (al.isNotEmpty()) aliases.add(al)
                            }
                        }
                        val edges = mutableListOf<LoreEdge>()
                        c.optJSONArray("edges")?.let { ea ->
                            for (j in 0 until ea.length()) {
                                val eo = ea.optJSONObject(j) ?: continue
                                val t = eo.optString("target").trim()
                                val r = eo.optString("relation").trim()
                                if (t.isNotEmpty() && r.isNotEmpty()) edges.add(LoreEdge(t, r))
                            }
                        }
                        parsedChars.add(
                            ParsedCharacter(
                                canonicalName = name,
                                aliases = aliases,
                                category = c.optString("category", "CHARACTER").uppercase(Locale.ROOT)
                                    .takeIf { it in setOf("CHARACTER", "PLACE", "FACTION") } ?: "CHARACTER",
                                faction = c.optString("faction").trim(),
                                roleTag = c.optString("role").trim(),
                                blurbRu = c.optString("blurb_ru").trim(),
                                blurbEn = c.optString("blurb_en").trim(),
                                statusTag = c.optString("status").trim(),
                                edges = edges
                            )
                        )
                    }
                    val mysArr = obj.optJSONArray("mysteries") ?: JSONArray()
                    return ParsedChapterAnalysis(
                        summaryRu = obj.optString("summary_ru").trim(),
                        summaryEn = obj.optString("summary_en").trim(),
                        endSceneState = obj.optString("end_scene_state").trim(),
                        povCharacter = obj.optString("pov").trim(),
                        settingLocation = obj.optString("location").trim(),
                        settingTime = obj.optString("time_label").trim(),
                        sceneHook = obj.optString("scene_hook").trim(),
                        debriefBullets = bullets.take(4),
                        presentCharacters = present.take(16),
                        entities = parsedChars,
                        rawEntitiesJson = charsArr.toString(),
                        rawMysteriesJson = mysArr.toString()
                    )
                } catch (_: Throwable) {
                }
            }
            return ParsedChapterAnalysis(
                summaryRu = rawText.trim().take(300),
                summaryEn = "",
                endSceneState = "",
                povCharacter = "",
                settingLocation = "",
                settingTime = "",
                sceneHook = rawText.trim().take(140),
                debriefBullets = emptyList(),
                presentCharacters = emptyList(),
                entities = emptyList(),
                rawEntitiesJson = "[]",
                rawMysteriesJson = "[]"
            )
        }

        private fun mergeEdges(existing: List<LoreEdge>, incoming: List<LoreEdge>): List<LoreEdge> {
            val byTarget = LinkedHashMap<String, LoreEdge>()
            for (e in existing) byTarget[e.target.lowercase(Locale.ROOT)] = e
            for (e in incoming) byTarget[e.target.lowercase(Locale.ROOT)] = e
            return byTarget.values.take(12).toList()
        }

        private fun encodeEdges(edges: List<LoreEdge>): String {
            val arr = JSONArray()
            edges.forEach { e ->
                arr.put(JSONObject().put("target", e.target).put("relation", e.relation))
            }
            return arr.toString()
        }

        private fun shortHash(text: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            return bytes.take(10).joinToString("") { "%02x".format(it) }
        }
    }
}
