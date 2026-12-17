package com.bookphone.app.data.audio

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Offline Russian speech preprocessor designed specifically to maximize naturalness and stress
 * accuracy in neural Piper VITS (espeak-ng) and System TTS engines:
 *  1. Restores unambiguous Russian 'ё' letters across ~97,500 words (loaded lazily from the
 *     303 KB gzipped asset `ru_yo_map.bin`), fixing the #1 source of Russian stress errors in e-books.
 *  2. Expands common literary Russian abbreviations (`т. е.`, `т. д.`, `стр.`, `г.`, `н. э.`, `им.`).
 *  3. Converts Roman chapter numerals (`Глава IV` -> `Глава четыре`) and Arabic integers
 *     (0..999999, percentages) into clean spoken Russian words.
 *  4. Normalizes typographic dashes, guillemets, and ellipses into natural phrasing pauses.
 */
object RussianTextNormalizer {

    private const val YO_ASSET_NAME = "ru_yo_map.bin"

    @Volatile
    private var yoMap: Map<String, String>? = null
    private val loadLock = Any()

    // Lightweight built-in fallback for pure JVM unit tests or before Context asset load
    private val builtinFallbackYo: Map<String, String> = mapOf(
        "еще" to "ещё", "шел" to "шёл", "пошел" to "пошёл", "пришел" to "пришёл",
        "ушел" to "ушёл", "вошел" to "вошёл", "нашел" to "нашёл", "прошел" to "прошёл",
        "черный" to "чёрный", "черная" to "чёрная", "черное" to "чёрное", "черные" to "чёрные",
        "желтый" to "жёлтый", "зеленый" to "зелёный", "темный" to "тёмный", "темная" to "тёмная",
        "теплый" to "тёплый", "тяжелый" to "тяжёлый", "легкий" to "лёгкий", "далекий" to "далёкий",
        "веселый" to "весёлый", "мертвый" to "мёртвый", "твердый" to "твёрдый", "четкий" to "чёткий",
        "жесткий" to "жёсткий", "ребенок" to "ребёнок", "самолет" to "самолёт", "костер" to "костёр",
        "вперед" to "вперёд", "шепот" to "шёпот", "шепотом" to "шёпотом", "звезды" to "звёзды",
        "слезы" to "слёзы", "идет" to "идёт", "живет" to "живёт", "дает" to "даёт",
        "несет" to "несёт", "ведет" to "ведёт", "зовет" to "зовёт", "ждет" to "ждёт",
        "полет" to "полёт", "счет" to "счёт", "ученый" to "учёный", "причем" to "причём",
        "лед" to "лёд", "мед" to "мёд", "пес" to "пёс", "ее" to "её", "нее" to "неё",
        "свое" to "своё", "мое" to "моё", "твое" to "твоё"
    )

    private val cyrWordRegex = Regex("[А-Яа-яЁё]+")
    private val chapterRomanRegex = Regex("""(?iu)(?<!\p{L})(глава|часть|том|книга|акт|действие)\s+([IVXLCDM]{1,7})(?!\p{L})""")
    private val yearAfterDigitRegex = Regex("""(?<!\d)(\d{3,4})\s*г\.(?=\s|$|[,;!?])""")
    private val yearsAfterDigitRegex = Regex("""(?<!\d)(\d{3,4})\s*гг\.(?=\s|$|[,;!?])""")
    private val percentRegex = Regex("""(?<!\d)(\d{1,3})\s*%""")
    private val intRegex = Regex("""(?<!\d)\d{1,6}(?!\d)""")

    fun warmUp(context: Context) {
        if (yoMap != null) return
        synchronized(loadLock) {
            if (yoMap != null) return
            val map = HashMap<String, String>(110_000)
            runCatching {
                context.assets.open(YO_ASSET_NAME).use { raw ->
                    GZIPInputStream(raw, 32 * 1024).use { gz ->
                        BufferedReader(InputStreamReader(gz, Charsets.UTF_8), 32 * 1024).use { reader ->
                            while (true) {
                                val line = reader.readLine() ?: break
                                val yoWord = line.trim()
                                if (yoWord.length >= 2) {
                                    val eKey = yoWord.replace('ё', 'е')
                                    map[eKey] = yoWord
                                }
                            }
                        }
                    }
                }
            }
            yoMap = if (map.isNotEmpty()) map else builtinFallbackYo
        }
    }

    fun normalizeForSpeech(raw: String, context: Context? = null): String {
        if (context != null && yoMap == null) warmUp(context)
        if (raw.isBlank()) return ""

        var text = raw
            .replace('\u00A0', ' ')
            .replace('\u2014', ',')
            .replace('\u2013', ',')
            .replace('\u2026', '.')
            .replace('«', '"')
            .replace('»', '"')
            .replace('\u201C', '"')
            .replace('\u201D', '"')

        // Strip leading dialogue dash/comma artifact so sentence starts crisply
        text = text.replace(Regex("""^\s*[,\-]+\s*"""), "")

        // Expand common Russian book abbreviations before number expansion
        text = text
            .replace(Regex("""(?iu)(?<!\p{L})т\.\s*е\."""), "то есть")
            .replace(Regex("""(?iu)(?<!\p{L})т\.\s*д\."""), "так далее")
            .replace(Regex("""(?iu)(?<!\p{L})т\.\s*п\."""), "тому подобное")
            .replace(Regex("""(?iu)(?<!\p{L})и\s+др\."""), "и другие")
            .replace(Regex("""(?iu)(?<!\p{L})до\s+н\.\s*э\."""), "до нашей эры")
            .replace(Regex("""(?iu)(?<!\p{L})н\.\s*э\."""), "нашей эры")
            .replace(Regex("""(?iu)(?<!\p{L})стр\.\s*"""), "страница ")
            .replace(Regex("""(?iu)(?<!\p{L})им\.\s*"""), "имени ")
            .replace(Regex("""(?iu)(?<!\p{L})см\.\s*"""), "смотри ")

        // Convert Roman chapter numerals ("Глава IV" -> "Глава четыре")
        text = chapterRomanRegex.replace(text) { m ->
            val label = m.groupValues[1]
            val value = romanToInt(m.groupValues[2].uppercase(Locale.ROOT))
            if (value in 1..100) "$label ${numberToRussianWords(value)}" else m.value
        }

        // Convert years ("1994 г." -> "1994 года") and percentages ("15%" -> "пятнадцать процентов")
        text = yearsAfterDigitRegex.replace(text) { m -> "${m.groupValues[1]} годов" }
        text = yearAfterDigitRegex.replace(text) { m -> "${m.groupValues[1]} года" }
        text = percentRegex.replace(text) { m ->
            val n = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            "${numberToRussianWords(n)} ${percentWord(n)}"
        }

        // Convert integers 0..999999 into spoken Russian words
        text = intRegex.replace(text) { m ->
            val n = m.value.toIntOrNull() ?: return@replace m.value
            numberToRussianWords(n)
        }

        // Restore unambiguous 'ё' letters for dramatically cleaner Russian stress in Piper VITS
        text = restoreUnambiguousYo(text)

        val cleaned = text
            .replace(Regex("(?<=\\p{L}),(?=\\p{L})"), ", ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.any { it.isLetterOrDigit() }) cleaned else ""
    }

    fun restoreUnambiguousYo(text: String): String {
        val dict = yoMap ?: builtinFallbackYo
        return cyrWordRegex.replace(text) { match ->
            val word = match.value
            if (word.indexOf('е') < 0 && word.indexOf('Е') < 0) return@replace word
            val lower = word.lowercase(Locale.ROOT)
            val restored = dict[lower] ?: return@replace word
            applyOriginalCase(word, restored)
        }
    }

    private fun applyOriginalCase(original: String, restoredLower: String): String {
        if (original.length != restoredLower.length) return restoredLower
        if (original.all { it.isUpperCase() }) return restoredLower.uppercase(Locale.ROOT)
        if (original.first().isUpperCase()) {
            return restoredLower.replaceFirstChar { it.uppercaseChar() }
        }
        return restoredLower
    }

    private fun romanToInt(roman: String): Int {
        val values = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
        var total = 0
        var prev = 0
        for (i in roman.lastIndex downTo 0) {
            val v = values[roman[i]] ?: return -1
            if (v < prev) total -= v else total += v
            prev = v
        }
        return total
    }

    private fun percentWord(n: Int): String {
        val mod100 = n % 100
        val mod10 = n % 10
        return when {
            mod100 in 11..19 -> "процентов"
            mod10 == 1 -> "процент"
            mod10 in 2..4 -> "процента"
            else -> "процентов"
        }
    }

    fun numberToRussianWords(n: Int): String {
        if (n == 0) return "ноль"
        if (n < 0) return "минус ${numberToRussianWords(-n)}"

        val onesMasc = arrayOf(
            "", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
            "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать",
            "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать"
        )
        val onesFem = arrayOf(
            "", "одна", "две", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
            "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать",
            "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать"
        )
        val tens = arrayOf(
            "", "", "двадцать", "тридцать", "сорок", "пятьдесят",
            "шестьдесят", "семьдесят", "восемьдесят", "девяносто"
        )
        val hundreds = arrayOf(
            "", "сто", "двести", "триста", "четыреста", "пятьсот",
            "шестьсот", "семьсот", "восемьсот", "девятьсот"
        )

        fun tripleToWords(v: Int, feminine: Boolean): String {
            val parts = mutableListOf<String>()
            val h = v / 100
            val rem = v % 100
            if (h > 0) parts.add(hundreds[h])
            if (rem in 1..19) {
                parts.add(if (feminine) onesFem[rem] else onesMasc[rem])
            } else if (rem >= 20) {
                parts.add(tens[rem / 10])
                val u = rem % 10
                if (u > 0) parts.add(if (feminine) onesFem[u] else onesMasc[u])
            }
            return parts.joinToString(" ")
        }

        val thousands = n / 1000
        val rest = n % 1000
        val out = mutableListOf<String>()
        if (thousands > 0) {
            val thWords = if (thousands == 1) "тысяча" else {
                val mod100 = thousands % 100
                val mod10 = thousands % 10
                val unit = when {
                    mod100 in 11..19 -> "тысяч"
                    mod10 == 1 -> "тысяча"
                    mod10 in 2..4 -> "тысячи"
                    else -> "тысяч"
                }
                "${tripleToWords(thousands, feminine = true)} $unit"
            }
            out.add(thWords)
        }
        if (rest > 0) {
            out.add(tripleToWords(rest, feminine = false))
        }
        return out.joinToString(" ")
    }
}
