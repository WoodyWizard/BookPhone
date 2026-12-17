package com.bookphone.app.data.translate

import java.util.Locale

/**
 * Lightweight, zero-dependency Russian word lemmatizer for 1-tap offline dictionary lookups.
 * Normalizes 'ё' -> 'е' and generates ordered candidate lemmas across noun/adjective declensions,
 * verb conjugations, past tense, and participles so inflected literary forms resolve cleanly
 * against the offline Wiktionary definitions SQLite table.
 */
object RussianLemmatizer {

    fun isCyrillicWord(raw: String): Boolean {
        var cyr = 0
        var lat = 0
        for (ch in raw) {
            when {
                ch in '\u0400'..'\u04FF' -> cyr++
                ch in 'A'..'Z' || ch in 'a'..'z' -> lat++
            }
        }
        return cyr > 0 && cyr >= lat
    }

    fun cleanAndNormalize(raw: String): String {
        return raw
            .replace("\u0301", "")
            .trim { ch -> !ch.isLetter() && ch != '-' }
            .trim('-')
            .lowercase(Locale.ROOT)
            .replace('ё', 'е')
    }

    fun candidates(rawWord: String): List<String> {
        val w = cleanAndNormalize(rawWord)
        if (w.isEmpty()) return emptyList()

        val out = LinkedHashSet<String>()
        out.add(w)
        if (w.length <= 2) return out.toList()

        // Strip reflexive verb postfix (-ся / -сь) early to try both reflexive and base forms
        val isReflexive = (w.endsWith("ся") || w.endsWith("сь")) && w.length >= 5
        val core = if (isReflexive) w.dropLast(2) else w
        val reflSuffix = if (isReflexive) "ся" else ""

        // 1. Long adjective / participle / plural noun endings (ordered longest -> shortest)
        val adjEndings = listOf(
            "овавший", "евавший", "ивший", "авший", "явший", "евший", "вший",
            "ующий", "ющий", "ащий", "ящий", "ущий",
            "ованный", "еванный", "енный", "анный", "янный", "нный",
            "ейший", "айший",
            "ыми", "ими", "ого", "его", "ому", "ему", "ых", "их", "ым", "им",
            "ую", "юю", "ой", "ей", "ая", "яя", "ое", "ее", "ые", "ие"
        )
        for (end in adjEndings) {
            if (core.endsWith(end) && core.length - end.length >= 3) {
                val stem = core.dropLast(end.length)
                if (end.endsWith("ший") || end.endsWith("щий") || end.endsWith("нный")) {
                    // Participles -> try adjective lemma + parent verb infinitive
                    out.add(stem + end)
                    out.add(stem + "ать" + reflSuffix)
                    out.add(stem + "ять" + reflSuffix)
                    out.add(stem + "ить" + reflSuffix)
                    out.add(stem + "еть" + reflSuffix)
                    out.add(stem + "овать" + reflSuffix)
                    out.add(stem + "ть" + reflSuffix)
                }
                out.add(stem + "ый")
                out.add(stem + "ий")
                out.add(stem + "ой")
            }
        }

        // 2. Noun declension endings (plural & oblique cases)
        val nounEndings = listOf(
            "иями", "иями", "иях", "иям", "ией", "ией", "ию", "ии", "ий",
            "ами", "ями", "ах", "ях", "ам", "ям", "ов", "ев", "ей", "ом", "ем", "ой", "ей",
            "а", "я", "у", "ю", "е", "и", "ы", "о"
        )
        for (end in nounEndings) {
            if (w.endsWith(end) && w.length - end.length >= 3) {
                val stem = w.dropLast(end.length)
                if (end.startsWith("и")) {
                    out.add(stem + "ия")
                    out.add(stem + "ие")
                    out.add(stem + "ий")
                }
                out.add(stem)
                out.add(stem + "а")
                out.add(stem + "я")
                out.add(stem + "о")
                out.add(stem + "е")
                out.add(stem + "ь")
                out.add(stem + "й")
                // Common fleeting vowel restoration (e.g. "камня" -> "камень", "костра" -> "костер", "сна" -> "сон")
                if (stem.length >= 3) {
                    val last = stem.last()
                    val prev = stem[stem.length - 2]
                    if (isConsonant(last) && isConsonant(prev)) {
                        out.add(stem.dropLast(1) + "е" + last)
                        out.add(stem.dropLast(1) + "о" + last)
                        out.add(stem.dropLast(1) + "е" + last + "ь")
                    }
                }
            }
        }

        // 3. Verb conjugations (present/future, past tense, gerunds, imperative)
        val verbEndings = listOf(
            "овали", "овала", "овало", "овал", "евали", "евала", "евал",
            "уют", "ют", "ут", "ат", "ят",
            "ишь", "ешь", "ете", "ите", "ем", "им",
            "ет", "ит",
            "али", "ала", "ало", "ал",
            "яли", "яла", "яло", "ял",
            "или", "ила", "ило", "ил",
            "ели", "ела", "ело", "ел",
            "ли", "ла", "ло", "л",
            "вши", "вшись", "ав", "яв", "ив"
        )
        for (end in verbEndings) {
            if (core.endsWith(end) && core.length - end.length >= 2) {
                val stem = core.dropLast(end.length)
                when {
                    end.startsWith("ов") -> out.add(stem + "овать" + reflSuffix)
                    end.startsWith("ев") -> out.add(stem + "евать" + reflSuffix)
                    end.startsWith("у") -> {
                        out.add(stem + "овать" + reflSuffix)
                        out.add(stem + "ать" + reflSuffix)
                    }
                    end.startsWith("а") -> out.add(stem + "ать" + reflSuffix)
                    end.startsWith("я") -> out.add(stem + "ять" + reflSuffix)
                    end.startsWith("и") -> {
                        out.add(stem + "ить" + reflSuffix)
                        out.add(stem + "еть" + reflSuffix)
                        out.add(stem + "ать" + reflSuffix)
                    }
                    end.startsWith("е") -> {
                        out.add(stem + "еть" + reflSuffix)
                        out.add(stem + "ать" + reflSuffix)
                        out.add(stem + "ять" + reflSuffix)
                        out.add(stem + "ить" + reflSuffix)
                    }
                    else -> {
                        out.add(stem + "ть" + reflSuffix)
                        out.add(stem + "ать" + reflSuffix)
                        out.add(stem + "ить" + reflSuffix)
                        out.add(stem + "еть" + reflSuffix)
                        out.add(stem + "ять" + reflSuffix)
                    }
                }
            }
        }

        // 4. Short adjectives (e.g., "эфемерен" -> "эфемерный", "прекрасна" -> "прекрасный")
        if (w.endsWith("ен") && w.length >= 5) {
            val base = w.dropLast(2)
            out.add(base + "ный")
            out.add(base + "енный")
        }
        if ((w.endsWith("на") || w.endsWith("но") || w.endsWith("ны")) && w.length >= 5) {
            out.add(w.dropLast(1) + "ый")
        }

        return out.toList()
    }

    private fun isConsonant(ch: Char): Boolean {
        return ch in "бвгджзйклмнпрстфхцчшщ"
    }
}
