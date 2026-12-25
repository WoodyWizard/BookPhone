package com.bookphone.app.data.prefs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

enum class ReaderThemeMode {
    WARM_PAPER,
    SEPIA,
    NIGHT_SLATE,
    OLED_BLACK
}

enum class ReaderFontOption(val displayName: String) {
    LITERATA("Literata"),
    MERRIWEATHER("Merriweather"),
    INTER("Inter")
}

enum class AppThemeMode(val displayName: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class WordTierHighlightMode(val label: String) {
    OFF("Off"),
    UNDERLINE("Underline"),
    UNDERLINE_TINT("Wash")
}

data class DailyReadingStats(
    val dateIso: String = "",
    val readingSecondsToday: Int = 0,
    val wordsLookedUpToday: Int = 0,
    val cardsReviewedToday: Int = 0,
    val streakDays: Int = 0
) {
    val readingMinutesToday: Int
        get() = if (readingSecondsToday <= 0) 0 else maxOf(1, readingSecondsToday / 60)
}

data class ReaderSettings(
    val readerTheme: ReaderThemeMode = ReaderThemeMode.WARM_PAPER,
    val font: ReaderFontOption = ReaderFontOption.LITERATA,
    val fontSizeSp: Float = 18.5f,
    val lineHeightMultiplier: Float = 1.52f,
    val horizontalMarginDp: Int = 22,
    val justifyText: Boolean = true,
    val scrollMode: Boolean = false,
    val oneTapTranslateMode: Boolean = true,
    val autoEnableTranslateForEnglish: Boolean = true,
    val autoSaveTranslatedWords: Boolean = false,
    val volumeKeyPaging: Boolean = true,
    val appTheme: AppThemeMode = AppThemeMode.SYSTEM,
    val lastLightReaderTheme: ReaderThemeMode = ReaderThemeMode.WARM_PAPER,
    val lastDarkReaderTheme: ReaderThemeMode = ReaderThemeMode.NIGHT_SLATE,
    val highlightLearningWords: Boolean = true,
    // v2.1 Personal i+1 Vocabulary Compass & Toggleable Bilingual Peek/Edit Mode
    val estimatedVocabSize: Int = 3500,
    val bilingualPeekMode: Boolean = false,
    val bilingualShowAllSubtitles: Boolean = false,
    // v2.2 Multi-Voice Kokoro Casting & Syncthing Folder Sync
    val multiVoiceCasting: Boolean = true,
    val syncFolderUri: String = "",
    val syncFolderName: String = "",
    val lastSyncAt: Long = 0L,
    // v3.0 RPG Word Lookup Tiers, Semantic Character Highlighting & Optional Chapter Cards
    val wordTierMode: WordTierHighlightMode = WordTierHighlightMode.UNDERLINE_TINT,
    val highlightCharacterNames: Boolean = true,
    val showChapterIntroCard: Boolean = false,
    val showChapterDebriefCard: Boolean = false
)

class ReaderPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("bookphone_prefs", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ReaderSettings> = _settings.asStateFlow()

    private val _dailyStats = MutableStateFlow(loadDailyStats())
    val dailyStats: StateFlow<DailyReadingStats> = _dailyStats.asStateFlow()

    private fun todayIso(): String = LocalDate.now().toString()

    private fun loadDailyStats(): DailyReadingStats {
        val today = todayIso()
        val savedDate = prefs.getString("stats_date", "").orEmpty()
        val streak = prefs.getInt("stats_streak", 0)
        if (savedDate == today) {
            return DailyReadingStats(
                dateIso = today,
                readingSecondsToday = prefs.getInt("stats_read_sec", 0),
                wordsLookedUpToday = prefs.getInt("stats_words_today", 0),
                cardsReviewedToday = prefs.getInt("stats_cards_today", 0),
                streakDays = streak
            )
        }
        val yesterday = LocalDate.now().minusDays(1).toString()
        val keptStreak = if (savedDate == yesterday) streak else 0
        return DailyReadingStats(
            dateIso = today,
            readingSecondsToday = 0,
            wordsLookedUpToday = 0,
            cardsReviewedToday = 0,
            streakDays = keptStreak
        )
    }

    private fun mutateDailyStats(transform: (DailyReadingStats) -> DailyReadingStats) {
        val today = todayIso()
        val base = if (_dailyStats.value.dateIso == today) _dailyStats.value else loadDailyStats()
        val hadActivity = base.readingSecondsToday > 0 || base.wordsLookedUpToday > 0 || base.cardsReviewedToday > 0
        var next = transform(base.copy(dateIso = today))
        val hasActivityNow = next.readingSecondsToday > 0 || next.wordsLookedUpToday > 0 || next.cardsReviewedToday > 0
        if (!hadActivity && hasActivityNow) {
            val savedDate = prefs.getString("stats_date", "").orEmpty()
            val yesterday = LocalDate.now().minusDays(1).toString()
            val prevStreak = prefs.getInt("stats_streak", 0)
            val newStreak = if (savedDate == yesterday) prevStreak + 1 else maxOf(1, prevStreak)
            next = next.copy(streakDays = newStreak)
        }
        _dailyStats.value = next
        prefs.edit()
            .putString("stats_date", next.dateIso)
            .putInt("stats_read_sec", next.readingSecondsToday)
            .putInt("stats_words_today", next.wordsLookedUpToday)
            .putInt("stats_cards_today", next.cardsReviewedToday)
            .putInt("stats_streak", next.streakDays)
            .apply()
    }

    fun recordReadingSeconds(deltaSeconds: Int) {
        if (deltaSeconds <= 0) return
        mutateDailyStats { it.copy(readingSecondsToday = it.readingSecondsToday + deltaSeconds) }
    }

    fun recordWordLookupToday() {
        mutateDailyStats { it.copy(wordsLookedUpToday = it.wordsLookedUpToday + 1) }
    }

    fun recordCardReviewedToday() {
        mutateDailyStats { it.copy(cardsReviewedToday = it.cardsReviewedToday + 1) }
    }

    fun toggleAppDarkMode(currentlyDark: Boolean) {
        update { cur ->
            cur.copy(appTheme = if (currentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK)
        }
    }

    private fun load(): ReaderSettings {
        val theme = prefs.getString("reader_theme", ReaderThemeMode.WARM_PAPER.name)
            ?.let { runCatching { ReaderThemeMode.valueOf(it) }.getOrNull() }
            ?: ReaderThemeMode.WARM_PAPER
        val font = prefs.getString("reader_font", ReaderFontOption.LITERATA.name)
            ?.let { runCatching { ReaderFontOption.valueOf(it) }.getOrNull() }
            ?: ReaderFontOption.LITERATA
        val appTheme = prefs.getString("app_theme", AppThemeMode.SYSTEM.name)
            ?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
            ?: AppThemeMode.SYSTEM
        val lastLight = prefs.getString("last_light_reader_theme", ReaderThemeMode.WARM_PAPER.name)
            ?.let { runCatching { ReaderThemeMode.valueOf(it) }.getOrNull() }
            ?: ReaderThemeMode.WARM_PAPER
        val lastDark = prefs.getString("last_dark_reader_theme", ReaderThemeMode.NIGHT_SLATE.name)
            ?.let { runCatching { ReaderThemeMode.valueOf(it) }.getOrNull() }
            ?: ReaderThemeMode.NIGHT_SLATE
        val wordTierMode = prefs.getString("word_tier_mode", WordTierHighlightMode.UNDERLINE_TINT.name)
            ?.let { runCatching { WordTierHighlightMode.valueOf(it) }.getOrNull() }
            ?: WordTierHighlightMode.UNDERLINE_TINT

        return ReaderSettings(
            readerTheme = theme,
            font = font,
            fontSizeSp = prefs.getFloat("font_size_sp", 18.5f).coerceIn(13f, 30f),
            lineHeightMultiplier = prefs.getFloat("line_height_mult", 1.52f).coerceIn(1.2f, 2.1f),
            horizontalMarginDp = prefs.getInt("h_margin_dp", 22).coerceIn(10, 44),
            justifyText = prefs.getBoolean("justify_text", true),
            scrollMode = prefs.getBoolean("scroll_mode", false),
            oneTapTranslateMode = prefs.getBoolean("one_tap_translate", true),
            autoEnableTranslateForEnglish = prefs.getBoolean("auto_translate_en", true),
            autoSaveTranslatedWords = prefs.getBoolean("auto_save_words", false),
            volumeKeyPaging = prefs.getBoolean("volume_paging", true),
            appTheme = appTheme,
            lastLightReaderTheme = lastLight,
            lastDarkReaderTheme = lastDark,
            highlightLearningWords = prefs.getBoolean("highlight_learning_words", true),
            estimatedVocabSize = prefs.getInt("estimated_vocab_size", 3500).coerceIn(800, 20000),
            bilingualPeekMode = prefs.getBoolean("bilingual_peek_mode", false),
            bilingualShowAllSubtitles = prefs.getBoolean("bilingual_show_all", false),
            multiVoiceCasting = prefs.getBoolean("multi_voice_casting", true),
            syncFolderUri = prefs.getString("sync_folder_uri", "").orEmpty(),
            syncFolderName = prefs.getString("sync_folder_name", "").orEmpty(),
            lastSyncAt = prefs.getLong("last_sync_at", 0L),
            wordTierMode = wordTierMode,
            highlightCharacterNames = prefs.getBoolean("highlight_character_names", true),
            showChapterIntroCard = prefs.getBoolean("show_chapter_intro_card", false),
            showChapterDebriefCard = prefs.getBoolean("show_chapter_debrief_card", false)
        )
    }

    fun toggleReaderDarkMode() {
        update { cur ->
            val currentlyDark = cur.readerTheme == ReaderThemeMode.NIGHT_SLATE ||
                cur.readerTheme == ReaderThemeMode.OLED_BLACK
            if (currentlyDark) {
                cur.copy(
                    readerTheme = cur.lastLightReaderTheme,
                    lastDarkReaderTheme = cur.readerTheme
                )
            } else {
                cur.copy(
                    readerTheme = cur.lastDarkReaderTheme,
                    lastLightReaderTheme = cur.readerTheme
                )
            }
        }
    }

    fun update(transform: (ReaderSettings) -> ReaderSettings) {
        val transformed = transform(_settings.value)
        val next = when (transformed.readerTheme) {
            ReaderThemeMode.WARM_PAPER, ReaderThemeMode.SEPIA ->
                transformed.copy(lastLightReaderTheme = transformed.readerTheme)
            ReaderThemeMode.NIGHT_SLATE, ReaderThemeMode.OLED_BLACK ->
                transformed.copy(lastDarkReaderTheme = transformed.readerTheme)
        }
        _settings.value = next
        prefs.edit()
            .putString("reader_theme", next.readerTheme.name)
            .putString("reader_font", next.font.name)
            .putFloat("font_size_sp", next.fontSizeSp)
            .putFloat("line_height_mult", next.lineHeightMultiplier)
            .putInt("h_margin_dp", next.horizontalMarginDp)
            .putBoolean("justify_text", next.justifyText)
            .putBoolean("scroll_mode", next.scrollMode)
            .putBoolean("one_tap_translate", next.oneTapTranslateMode)
            .putBoolean("auto_translate_en", next.autoEnableTranslateForEnglish)
            .putBoolean("auto_save_words", next.autoSaveTranslatedWords)
            .putBoolean("volume_paging", next.volumeKeyPaging)
            .putString("app_theme", next.appTheme.name)
            .putString("last_light_reader_theme", next.lastLightReaderTheme.name)
            .putString("last_dark_reader_theme", next.lastDarkReaderTheme.name)
            .putBoolean("highlight_learning_words", next.highlightLearningWords)
            .putInt("estimated_vocab_size", next.estimatedVocabSize)
            .putBoolean("bilingual_peek_mode", next.bilingualPeekMode)
            .putBoolean("bilingual_show_all", next.bilingualShowAllSubtitles)
            .putBoolean("multi_voice_casting", next.multiVoiceCasting)
            .putString("sync_folder_uri", next.syncFolderUri)
            .putString("sync_folder_name", next.syncFolderName)
            .putLong("last_sync_at", next.lastSyncAt)
            .putString("word_tier_mode", next.wordTierMode.name)
            .putBoolean("highlight_character_names", next.highlightCharacterNames)
            .putBoolean("show_chapter_intro_card", next.showChapterIntroCard)
            .putBoolean("show_chapter_debrief_card", next.showChapterDebriefCard)
            .apply()
    }
}
