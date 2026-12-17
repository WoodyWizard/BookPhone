package com.bookphone.app.data.audio

import com.bookphone.app.data.db.CharacterVoiceCastEntity
import com.bookphone.app.data.db.LoreEntity
import java.util.Locale
import kotlin.math.abs

data class CastUtterance(
    val chapterIndex: Int,
    val blockIndex: Int,
    val startInBlock: Int,
    val endInBlock: Int,
    val text: String,
    val isDialogue: Boolean,
    val speakerKey: String,
    val speakerDisplayName: String
)

/**
 * Multi-Voice Audiobook Casting engine for Kokoro-82M (11 US/UK neural voices).
 * Separates quoted dialogue ("...", “...”, «...») from narration, infers speakers via
 * speech verbs + Co-Reader character lore, and assigns distinct contrasting Kokoro voices.
 */
object DialogueVoiceCaster {

    const val SPEAKER_NARRATOR = "__narrator__"
    const val SPEAKER_FEMALE_GENERIC = "__dialogue_female__"
    const val SPEAKER_MALE_GENERIC = "__dialogue_male__"
    const val SPEAKER_VOICE_A = "__dialogue_a__"
    const val SPEAKER_VOICE_B = "__dialogue_b__"

    private val FEMALE_VOICES = listOf(
        KokoroVoice.AF_BELLA,
        KokoroVoice.AF_SARAH,
        KokoroVoice.BF_EMMA,
        KokoroVoice.AF_NICOLE,
        KokoroVoice.BF_ISABELLA,
        KokoroVoice.AF_SKY,
        KokoroVoice.AF_DEFAULT
    )

    private val MALE_VOICES = listOf(
        KokoroVoice.AM_ADAM,
        KokoroVoice.BM_GEORGE,
        KokoroVoice.AM_MICHAEL,
        KokoroVoice.BM_LEWIS
    )

    private val SPEECH_VERBS = setOf(
        "said", "says", "asked", "asks", "replied", "replies", "whispered", "whispers",
        "murmured", "murmurs", "muttered", "mutters", "shouted", "shouts", "cried", "cries",
        "answered", "answers", "called", "calls", "laughed", "laughs", "sighed", "sighs",
        "snapped", "snaps", "growled", "growls", "added", "adds", "continued", "continues",
        "demanded", "demands", "exclaimed", "exclaims", "spoke", "speaks", "told", "tells",
        "yelled", "yells", "breathed", "breathes", "hissed", "hisses", "grinned", "smiled",
        // Russian speech verbs
        "сказал", "сказала", "говорит", "говорил", "говорила", "спросил", "спросила",
        "ответил", "ответила", "прошептал", "прошептала", "шепнул", "шепнула",
        "пробормотал", "пробормотала", "крикнул", "крикнула", "воскликнул", "воскликнула",
        "добавил", "добавила", "продолжил", "продолжила", "возразил", "возразила",
        "пояснил", "пояснила", "вздохнул", "вздохнула", "усмехнулся", "усмехнулась",
        "рассмеялся", "рассмеялась", "бросил", "бросила", "произнёс", "произнес", "произнесла"
    )

    private val FEMALE_HINTS = setOf(
        "she", "her", "herself", "woman", "girl", "lady", "mother", "mom", "sister",
        "daughter", "wife", "queen", "princess", "aunt", "grandmother", "miss", "mrs", "ms",
        "elena", "anna", "clara", "sarah", "emma", "sophie", "maria", "mary", "helena",
        "alice", "jane", "elizabeth", "kate", "katherine", "julia", "lucy", "claire",
        "olivia", "chloe", "hannah", "rachel", "rebecca", "laura", "lisa", "sophia",
        "nina", "vera", "natasha", "olga", "irina", "svetlana", "katya", "sofia",
        // Russian female hints & feminine past-tense speech verbs
        "она", "её", "ее", "женщина", "девушка", "девочка", "мать", "мама", "сестра", "дочь",
        "жена", "королева", "принцесса", "бабушка", "елена", "анна", "мария", "наташа", "ольга",
        "ирина", "светлана", "катя", "софья", "вера", "нина", "дарья", "татьяна",
        "сказала", "спросила", "ответила", "прошептала", "шепнула", "пробормотала",
        "крикнула", "воскликнула", "добавила", "продолжила", "возразила", "пояснила",
        "вздохнула", "усмехнулась", "рассмеялась", "бросила", "произнесла", "говорила"
    )

    private val MALE_HINTS = setOf(
        "he", "him", "himself", "man", "boy", "lord", "father", "dad", "brother",
        "son", "husband", "king", "prince", "uncle", "grandfather", "mr", "sir", "captain",
        "stranger", "detective", "doctor", "professor", "inspector", "guard", "soldier",
        "barry", "john", "james", "michael", "david", "peter", "paul", "mark", "luke",
        "thomas", "henry", "george", "william", "richard", "robert", "charles", "alex",
        "alexander", "daniel", "sam", "samuel", "jack", "harry", "arthur", "julian",
        "victor", "ivan", "dmitry", "sergey", "nikolai", "andrei", "alexei", "boris",
        // Russian male hints & masculine past-tense speech verbs
        "он", "его", "мужчина", "парень", "мальчик", "старик", "отец", "папа", "брат", "сын",
        "муж", "король", "князь", "капитан", "доктор", "профессор", "инспектор", "незнакомец",
        "иван", "дмитрий", "сергей", "николай", "андрей", "алексей", "борис", "виктор", "михаил", "пётр", "петр",
        "сказал", "спросил", "ответил", "прошептал", "шепнул", "пробормотал",
        "крикнул", "воскликнул", "добавил", "продолжил", "возразил", "пояснил",
        "вздохнул", "усмехнулся", "рассмеялся", "бросил", "произнёс", "произнес", "говорил"
    )

    private val NON_NAME_WORDS = setOf(
        "the", "this", "that", "these", "those", "there", "then", "when", "while", "after",
        "before", "here", "where", "what", "which", "who", "but", "and", "for", "with",
        "from", "into", "over", "under", "still", "just", "only", "even", "now", "soon",
        "did", "does", "done", "someone", "nobody", "everyone", "stay", "look", "let", "wait",
        "chapter", "part", "book", "prolog", "prologue", "epilogue",
        "глава", "часть", "книга", "пролог", "эпилог", "тихо", "громко", "вдруг", "потом", "затем"
    )

    private val quoteSpanRegex = Regex("""["\u201C\u00AB]([^"\u201D\u00BB]{2,600})["\u201D\u00BB]""")
    private val leadingDashDialogueRegex = Regex("""^\s*[\u2014\u2013\-]\s+""")
    private val inlineDashSeparatorRegex = Regex("""\s+[\u2014\u2013]\s+""")

    /**
     * Splits a chapter block into alternating narration and quoted dialogue utterances,
     * attributing speakers cleanly from neighboring speech verbs + Co-Reader character lore.
     */
    fun splitBlockIntoCastUtterances(
        chapterIndex: Int,
        blockIndex: Int,
        rawText: String,
        knownCharacterNames: List<String> = emptyList(),
        previousDialogueSpeaker: Pair<String, String>? = null
    ): Pair<List<CastUtterance>, Pair<String, String>?> {
        if (rawText.isBlank()) return emptyList<CastUtterance>() to previousDialogueSpeaker

        val matches = quoteSpanRegex.findAll(rawText).toList()
        val knownSet = knownCharacterNames
            .flatMap { name ->
                val clean = name.trim()
                val first = clean.substringBefore(' ').trim()
                listOfNotNull(
                    clean.takeIf { it.length >= 2 }?.lowercase(Locale.ROOT)?.let { it to clean },
                    first.takeIf { it.length >= 3 }?.lowercase(Locale.ROOT)?.let { it to clean }
                )
            }
            .toMap()

        if (matches.isEmpty()) {
            // Check Russian / European dash-prefixed dialogue line (e.g. "— Привет, — сказала Елена.")
            val leadDash = leadingDashDialogueRegex.find(rawText)
            if (leadDash != null) {
                return splitRussianDashDialogueBlock(
                    chapterIndex = chapterIndex,
                    blockIndex = blockIndex,
                    rawText = rawText,
                    contentStart = leadDash.range.last + 1,
                    knownSet = knownSet,
                    previousDialogueSpeaker = previousDialogueSpeaker
                )
            }
            val baseSegs = ImmersionAudioController.splitBlockIntoSentences(chapterIndex, blockIndex, rawText)
            val mapped = baseSegs.map { seg ->
                CastUtterance(
                    chapterIndex = seg.chapterIndex,
                    blockIndex = seg.blockIndex,
                    startInBlock = seg.startInBlock,
                    endInBlock = seg.endInBlock,
                    text = seg.text,
                    isDialogue = false,
                    speakerKey = SPEAKER_NARRATOR,
                    speakerDisplayName = "Narrator"
                )
            }
            return mapped to previousDialogueSpeaker
        }

        val result = mutableListOf<CastUtterance>()
        var cursor = 0
        var lastSpeaker = previousDialogueSpeaker

        for (match in matches) {
            val qStart = match.range.first
            val qEnd = match.range.last + 1

            // Preceding narration chunk
            if (qStart > cursor) {
                val narrSlice = rawText.substring(cursor, qStart)
                val trimmed = narrSlice.trim()
                if (trimmed.isNotEmpty() && trimmed.any { it.isLetterOrDigit() }) {
                    val absStart = rawText.indexOf(trimmed, cursor).coerceAtLeast(cursor)
                    val subSegs = ImmersionAudioController.splitBlockIntoSentences(chapterIndex, blockIndex, trimmed)
                    for (sub in subSegs) {
                        result.add(
                            CastUtterance(
                                chapterIndex = chapterIndex,
                                blockIndex = blockIndex,
                                startInBlock = absStart + sub.startInBlock,
                                endInBlock = absStart + sub.endInBlock,
                                text = sub.text,
                                isDialogue = false,
                                speakerKey = SPEAKER_NARRATOR,
                                speakerDisplayName = "Narrator"
                            )
                        )
                    }
                }
            }

            // Determine dialogue speaker from trailing context (preferred) or preceding context
            val beforeCtx = rawText.substring((qStart - 85).coerceAtLeast(0), qStart)
            val afterCtx = rawText.substring(qEnd, (qEnd + 85).coerceAtMost(rawText.length))
            val inferred = inferSpeakerFromContext(afterCtx, beforeCtx, knownSet, lastSpeaker)
            lastSpeaker = inferred

            val quoteBody = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (quoteBody.isNotEmpty() && quoteBody.any { it.isLetterOrDigit() }) {
                val bodyStart = rawText.indexOf(quoteBody, qStart).coerceAtLeast(qStart)
                val subSegs = ImmersionAudioController.splitBlockIntoSentences(chapterIndex, blockIndex, quoteBody)
                for (sub in subSegs) {
                    result.add(
                        CastUtterance(
                            chapterIndex = chapterIndex,
                            blockIndex = blockIndex,
                            startInBlock = bodyStart + sub.startInBlock,
                            endInBlock = bodyStart + sub.endInBlock,
                            text = sub.text,
                            isDialogue = true,
                            speakerKey = inferred.first,
                            speakerDisplayName = inferred.second
                        )
                    )
                }
            }
            cursor = qEnd
        }

        // Trailing narration chunk after the last quote
        if (cursor < rawText.length) {
            val tailSlice = rawText.substring(cursor)
            val trimmed = tailSlice.trim()
            if (trimmed.isNotEmpty() && trimmed.any { it.isLetterOrDigit() }) {
                val absStart = rawText.indexOf(trimmed, cursor).coerceAtLeast(cursor)
                val subSegs = ImmersionAudioController.splitBlockIntoSentences(chapterIndex, blockIndex, trimmed)
                for (sub in subSegs) {
                    result.add(
                        CastUtterance(
                            chapterIndex = chapterIndex,
                            blockIndex = blockIndex,
                            startInBlock = absStart + sub.startInBlock,
                            endInBlock = absStart + sub.endInBlock,
                            text = sub.text,
                            isDialogue = false,
                            speakerKey = SPEAKER_NARRATOR,
                            speakerDisplayName = "Narrator"
                        )
                    )
                }
            }
        }

        return result to lastSpeaker
    }

    /**
     * Resolves the Kokoro voice for a given utterance, honoring manual/saved casting first,
     * and otherwise picking a distinct contrasting voice matching inferred gender.
     */
    fun resolveVoice(
        speakerKey: String,
        speakerDisplayName: String,
        narratorVoice: KokoroVoice,
        savedCast: Map<String, CharacterVoiceCastEntity>
    ): KokoroVoice {
        if (speakerKey == SPEAKER_NARRATOR) return narratorVoice
        savedCast[speakerKey]?.let { return KokoroVoice.fromSid(it.voiceSid) }

        val cleanKey = speakerKey.lowercase(Locale.ROOT)
        val gender = inferGender(cleanKey, speakerDisplayName)
        val pool = when (gender) {
            "F" -> FEMALE_VOICES.filter { it != narratorVoice }.ifEmpty { FEMALE_VOICES }
            "M" -> MALE_VOICES.filter { it != narratorVoice }.ifEmpty { MALE_VOICES }
            else -> (MALE_VOICES + FEMALE_VOICES).filter { it != narratorVoice }.ifEmpty { KokoroVoice.entries }
        }
        val hashIdx = abs(cleanKey.hashCode()) % pool.size
        return pool[hashIdx]
    }

    /**
     * Builds default voice casting rows for a book's detected Co-Reader character list
     * so users can inspect & customize voices per character in the Voice Settings sheet.
     */
    fun buildAutoCastForLore(
        bookId: Long,
        loreEntities: List<LoreEntity>,
        narratorVoice: KokoroVoice,
        existingCast: Map<String, CharacterVoiceCastEntity>
    ): List<CharacterVoiceCastEntity> {
        val placeNoise = setOf("harbor", "rock", "pier", "breakwater", "lighthouse", "city", "manor", "tower", "island", "voices")
        val chars = loreEntities
            .filter { ent ->
                if (!ent.category.equals("CHARACTER", ignoreCase = true)) return@filter false
                val tokens = ent.canonicalName.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
                if (tokens.isEmpty()) return@filter false
                if (tokens.size == 1 && (tokens[0] in NON_NAME_WORDS || tokens[0] in placeNoise)) return@filter false
                if (tokens.any { it in placeNoise }) return@filter false
                true
            }
            .distinctBy { normalizeSpeakerKey(it.canonicalName) }
            .take(12)

        val usedSids = HashSet<Int>().apply {
            add(narratorVoice.sid)
            existingCast.values.forEach { add(it.voiceSid) }
        }
        val out = mutableListOf<CharacterVoiceCastEntity>()
        for (c in chars) {
            val key = normalizeSpeakerKey(c.canonicalName)
            val saved = existingCast[key]
            if (saved != null) {
                out.add(saved)
                continue
            }
            val gender = inferGender(key, "${c.canonicalName} ${c.blurbEn} ${c.blurbRu}")
            val basePool = when (gender) {
                "F" -> FEMALE_VOICES
                "M" -> MALE_VOICES
                else -> MALE_VOICES + FEMALE_VOICES
            }
            val chosen = basePool.firstOrNull { it.sid !in usedSids }
                ?: resolveVoice(key, c.canonicalName, narratorVoice, emptyMap())
            usedSids.add(chosen.sid)
            out.add(
                CharacterVoiceCastEntity(
                    bookId = bookId,
                    speakerKey = key,
                    displayName = c.canonicalName,
                    voiceSid = chosen.sid,
                    isManual = false
                )
            )
        }
        // Include any extra manual/detected speakers not in loreEntities
        existingCast.values
            .filter { ex -> out.none { it.speakerKey == ex.speakerKey } && !ex.speakerKey.startsWith("__") }
            .forEach { out.add(it) }
        return out
    }

    fun normalizeSpeakerKey(name: String): String {
        return name.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{Nd}]+"), "_")
            .trim('_')
            .ifBlank { SPEAKER_VOICE_A }
    }

    private fun inferSpeakerFromContext(
        afterCtx: String,
        beforeCtx: String,
        knownCharacters: Map<String, String>,
        previousSpeaker: Pair<String, String>?
    ): Pair<String, String> {
        // 1. Check for a known Co-Reader character name near a speech verb right after or before the quote
        extractAttributedSpeaker(afterCtx, knownCharacters)?.let { return it }
        extractAttributedSpeaker(beforeCtx, knownCharacters)?.let { return it }

        // 2. Check for gendered pronouns / speech verbs right next to the quote
        val nearAfter = afterCtx.take(55).lowercase(Locale.ROOT)
        val nearBefore = beforeCtx.takeLast(55).lowercase(Locale.ROOT)
        val afterWords = Regex("[a-zа-яё']+").findAll(nearAfter).map { it.value }.toList()
        val beforeWords = Regex("[a-zа-яё']+").findAll(nearBefore).map { it.value }.toList()
        val combinedNear = afterWords.take(7) + beforeWords.takeLast(7)

        val hasSpeechVerb = combinedNear.any { it in SPEECH_VERBS }
        if (hasSpeechVerb || combinedNear.isNotEmpty()) {
            if (combinedNear.any { it in FEMALE_HINTS }) {
                return SPEAKER_FEMALE_GENERIC to "Female Voice"
            }
            if (combinedNear.any { it in MALE_HINTS }) {
                return SPEAKER_MALE_GENERIC to "Male Voice"
            }
        }

        // 3. Alternating dialogue turn heuristic when two characters trade unattributed lines
        return when (previousSpeaker?.first) {
            SPEAKER_VOICE_A -> SPEAKER_VOICE_B to "Speaker B"
            SPEAKER_VOICE_B -> SPEAKER_VOICE_A to "Speaker A"
            SPEAKER_FEMALE_GENERIC -> SPEAKER_MALE_GENERIC to "Speaker B"
            SPEAKER_MALE_GENERIC -> SPEAKER_FEMALE_GENERIC to "Speaker A"
            null -> SPEAKER_VOICE_A to "Dialogue"
            else -> SPEAKER_VOICE_B to "Speaker B"
        }
    }

    private fun extractAttributedSpeaker(
        context: String,
        knownCharacters: Map<String, String>
    ): Pair<String, String>? {
        val trimmed = context.trim()
        if (trimmed.isEmpty()) return null

        // Priority 1: Explicit speech verb attribution ("Elena murmured", "сказала Елена")
        val words = Regex("[A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё'-]*").findAll(trimmed).map { it.value }.toList()
        for (i in words.indices) {
            val wLow = words[i].lowercase(Locale.ROOT)
            if (wLow in SPEECH_VERBS) {
                val before = words.getOrNull(i - 1)
                val before2 = words.getOrNull(i - 2)
                val after = words.getOrNull(i + 1)
                val candidate = when {
                    before != null && before[0].isUpperCase() && before.lowercase(Locale.ROOT) !in NON_NAME_WORDS -> {
                        if (before2 != null && before2[0].isUpperCase() && before2.lowercase(Locale.ROOT) in setOf("captain", "doctor", "professor", "inspector", "lord", "lady", "sir", "mr", "mrs", "ms", "miss")) {
                            "$before2 $before"
                        } else {
                            before
                        }
                    }
                    after != null && after[0].isUpperCase() && after.lowercase(Locale.ROOT) !in NON_NAME_WORDS -> after
                    before != null && before.lowercase(Locale.ROOT) in setOf("stranger", "woman", "man", "captain", "girl", "boy", "doctor") ->
                        before.replaceFirstChar { it.uppercaseChar() }
                    else -> null
                }
                if (candidate != null) {
                    val canonical = knownCharacters[candidate.lowercase(Locale.ROOT)] ?: candidate
                    return normalizeSpeakerKey(canonical) to canonical
                }
            }
        }

        // Priority 2: Known Co-Reader character name appearing directly in the nearby clause
        val lower = trimmed.lowercase(Locale.ROOT)
        for ((k, canonical) in knownCharacters) {
            if (k in NON_NAME_WORDS) continue
            if (Regex("\\b${Regex.escape(k)}\\b").containsMatchIn(lower)) {
                return normalizeSpeakerKey(canonical) to canonical
            }
        }
        return null
    }

    fun inferGender(key: String, hintText: String): String {
        val tokens = Regex("[a-zа-яё]+").findAll(hintText.lowercase(Locale.ROOT)).map { it.value }.toList()
        val keyParts = key.split('_')
        if (key == SPEAKER_FEMALE_GENERIC || keyParts.any { it in FEMALE_HINTS } || tokens.any { it in FEMALE_HINTS }) {
            return "F"
        }
        if (key == SPEAKER_MALE_GENERIC || keyParts.any { it in MALE_HINTS } || tokens.any { it in MALE_HINTS }) {
            return "M"
        }
        val first = keyParts.firstOrNull().orEmpty()
        if (first.length >= 4 && (first.endsWith("a") || first.endsWith("ia") || first.endsWith("ina") || first.endsWith("а") || first.endsWith("я"))) {
            return "F"
        }
        return "U"
    }

    /**
     * Parses classic Russian dash-prefixed dialogue paragraphs:
     *   "— Вы слышали звон? — тихо спросила Елена. — Кто-то отвечает с маяка."
     * separating quoted speech turns from narrator attribution clauses cleanly.
     */
    private fun splitRussianDashDialogueBlock(
        chapterIndex: Int,
        blockIndex: Int,
        rawText: String,
        contentStart: Int,
        knownSet: Map<String, String>,
        previousDialogueSpeaker: Pair<String, String>?
    ): Pair<List<CastUtterance>, Pair<String, String>?> {
        val body = rawText.substring(contentStart)
        val sepMatches = inlineDashSeparatorRegex.findAll(body).toList()
        val spans = mutableListOf<IntRange>()
        var s = 0
        for (m in sepMatches) {
            spans.add(s until m.range.first)
            s = m.range.last + 1
        }
        if (s < body.length) spans.add(s until body.length)

        // Identify which span (usually index 1) is narrator attribution (starts lowercase or contains speech verb)
        var attributionSpanIdx = -1
        for (i in 1 until spans.size) {
            val part = body.substring(spans[i]).trim()
            if (part.isEmpty()) continue
            val lowWords = Regex("[a-zа-яё]+").findAll(part.lowercase(Locale.ROOT)).map { it.value }.toList()
            val startsLower = part.first().isLowerCase()
            val hasSpeechVerb = lowWords.take(5).any { it in SPEECH_VERBS }
            if (startsLower || hasSpeechVerb) {
                attributionSpanIdx = i
                break
            }
        }

        val attrCtx = if (attributionSpanIdx >= 0) body.substring(spans[attributionSpanIdx]) else ""
        val inferred = inferSpeakerFromContext(attrCtx, "", knownSet, previousDialogueSpeaker)

        val out = mutableListOf<CastUtterance>()
        for ((idx, range) in spans.withIndex()) {
            val rawPart = body.substring(range)
            val trimmed = rawPart.trim()
            if (trimmed.isEmpty() || !trimmed.any { it.isLetterOrDigit() }) continue
            val absStart = contentStart + range.first + rawPart.indexOf(trimmed).coerceAtLeast(0)
            val isNarratorPart = (idx == attributionSpanIdx)
            val subSegs = ImmersionAudioController.splitBlockIntoSentences(chapterIndex, blockIndex, trimmed)
            for (sub in subSegs) {
                out.add(
                    CastUtterance(
                        chapterIndex = chapterIndex,
                        blockIndex = blockIndex,
                        startInBlock = absStart + sub.startInBlock,
                        endInBlock = absStart + sub.endInBlock,
                        text = sub.text,
                        isDialogue = !isNarratorPart,
                        speakerKey = if (isNarratorPart) SPEAKER_NARRATOR else inferred.first,
                        speakerDisplayName = if (isNarratorPart) "Narrator" else inferred.second
                    )
                )
            }
        }
        return out to inferred
    }
}
