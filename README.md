<div align="center">

# BookPhone

**An offline-first Android e-book reader built for massive personal libraries (3,000+ books) and effortless English reading immersion.**

[![Latest Release](https://img.shields.io/github/v/release/WoodyWizard/BookPhone?style=flat-square&color=b85d3b)](https://github.com/WoodyWizard/BookPhone/releases/latest)
[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/WoodyWizard/BookPhone/releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue?style=flat-square)](LICENSE)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-FFDD00?style=flat-square&logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/chamomilewoods)

[Download APK](https://github.com/WoodyWizard/BookPhone/releases/latest) · [Screenshots](#screenshots) · [Features](#features) · [Build from Source](#build-from-source) · [Support](#support)

</div>

---

BookPhone turns a raw folder of thousands of `FB2`, `FB2.ZIP`, `EPUB`, `PDF`, `TXT`, `RTF`, and `HTML` files into a fast, editorial-grade reading library on Android. Read completely offline with instant 1-tap EN-to-RU translation, personal `i+1` vocabulary matching, multi-voice Kokoro-82M neural audiobooks, zero-spoiler AI companion tools, colored margin notes, Obsidian/Anki exports, and conflict-free Syncthing progress sync.

## Screenshots

### Library, Full-Text Search & Series Tracker

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/02_series_tracker.png" width="210" alt="Series Tracker" /><br />
      <sub><b>Series Tracker &amp; Missing Volumes</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/03_series_missing_volume.png" width="210" alt="Series Detail Timeline" /><br />
      <sub><b>Cycle Progress &amp; Ghost Slots</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/04_full_text_search.png" width="210" alt="Full-Text Search" /><br />
      <sub><b>Instant Full-Text Search</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/05_vocab_compass.png" width="210" alt="Vocabulary Compass" /><br />
      <sub><b>Personal i+1 Vocab Compass</b></sub>
    </td>
  </tr>
</table>

### Reading, Multi-Voice Kokoro-82M Audio & Zero-Spoiler Companion

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/06_bilingual_1tap_reader.png" width="210" alt="Bilingual Peek and 1-Tap Translation" /><br />
      <sub><b>1-Tap EN-&gt;RU &amp; Bilingual Peek</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/07_multivoice_kokoro.png" width="210" alt="Multi-Voice Kokoro Playback" /><br />
      <sub><b>Multi-Voice Kokoro-82M Live</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/08_multivoice_cast.png" width="210" alt="Character Voice Casting" /><br />
      <sub><b>Detected Character Casting</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/09_zero_spoiler_chat.png" width="210" alt="Zero-Spoiler Ask Book Chat" /><br />
      <sub><b>Zero-Spoiler Ask Book Chat</b></sub>
    </td>
  </tr>
</table>

### Colored Highlights, Margin Notes, Quote Cards & Sync

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/10_reader_highlights.png" width="210" alt="Colored Highlights and Margin Notes" /><br />
      <sub><b>4 Soft Markers &amp; Margin Notes</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/11_quotes_feed.png" width="210" alt="Global Quotes Feed" /><br />
      <sub><b>Global Quotes Feed (.md / Anki)</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/12_quote_card_studio.png" width="210" alt="Quote Card Studio" /><br />
      <sub><b>Quote Card Studio (1080x1350)</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/14_backup_sync_settings.png" width="210" alt="Backup and Syncthing Sync" /><br />
      <sub><b>1-Tap ZIP &amp; Syncthing Sync</b></sub>
    </td>
  </tr>
</table>

<details>
<summary>More screenshots: Home Dashboard &amp; Midnight Quote Card</summary>
<br />
<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/01_home_dashboard.png" width="220" alt="Home Dashboard" /><br />
      <sub><b>Home Dashboard &amp; Reading Streak</b></sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/13_quote_card_midnight.png" width="220" alt="Midnight Ink Quote Card" /><br />
      <sub><b>Quote Card Studio - Midnight Ink Theme</b></sub>
    </td>
  </tr>
</table>
</details>

---

## Features

### Mega-Library Engine (Built for 3,000+ Books)
- **Wide Format Support:** Native parsers for `FB2`, `FB2.ZIP`, `EPUB`, `PDF` (with both page-rendered and reflow modes), `TXT`, `RTF`, and `HTML`.
- **Fast Indexing & Automatic Organization:** Parallel background indexing with optional Android All Files Access, language buckets (`All` / `English` / `Russian` / `Other` with cross-language series preserved in both), edition folding (`FB2` + `EPUB` + `AI EN`), author alias unification, and duplicate hygiene cleanup.
- **Instant Full-Text Search (SQLite FTS5 / FTS4):** Dedicated WAL search index (`bookphone_fts.db`) lets you search forgotten quotes, character names, or scenes across your entire collection in milliseconds and jump directly to the exact chapter and paragraph.
- **Series Tracker & Missing-Volume Detector:** Overall cycle progress bar (`Read X of Y`), smart next-book CTA (`Continue #1` / `Start #2`), instant offline gap detection (`Missing #2`, `Missing #4`), ghost volume slots in the series timeline, plus optional FantLab / OpenLibrary bibliography radar.
- **Mood & Vibe Search ("Tonight's Pick"):** Offline keyword/vibe matcher + optional AI curator to pick what to read next.

### Distraction-Free Editorial Reader & Bilingual Study
- **4 Reading Themes & Custom Typography:** Warm Paper, Sepia, Night, and AMOLED Black themes, Literata / Georgia / Inter / Dyslexia-friendly fonts, configurable margins and line height, Paged mode with fast page-turn animation, Scroll mode, and Volume-key paging.
- **Instant 1-Tap EN-to-RU Translation (100% Offline):** Bundled 2.7 MB lemmatized English-Russian dictionary with IPA transcription, phrasal verb hints, phrase expansion (`< word >`), double-tap full-sentence translation via offline ML Kit, and SM-2 spaced-repetition flashcards with Anki `.tsv` export.
- **Personal `i+1` Vocabulary Compass:** Computes your active vocabulary size from saved cards, lookup history, and calibrated CEFR baseline (`A2` to `C2`), then profiles your entire English shelf to highlight your ideal `94.5% - 98.5%` comprehension sweet spot.
- **Full-Book AI Translation, Bilingual Curtain & Paragraph Repair:** Connect any OpenAI-compatible API (OpenRouter, DeepSeek, Gemini, OpenCode, OpenAI) to translate Russian books into literary English or adapt English books to B1/B2/C1 while preserving original paragraphs inside a toggleable Press-to-Peek "Original Curtain" and parallel subtitles. Refine any awkward paragraph manually or with AI without modifying the source file.
- **Grammar X-Ray & Contextual Nuance:** Analyze tricky English sentences clause-by-clause (tense, literal vs. natural translation, idioms) on demand.

### Multi-Voice Offline Neural Audiobooks (Kokoro-82M)
- **Studio-Grade Local TTS:** On-demand `~98 MB` Kokoro-82M int8 ONNX voice pack via `sherpa-onnx` with 11 US/UK neural voices, bundled 168k-entry English pronunciation lexicon, gap-free background sentence prefetch, and word-by-word karaoke highlighting.
- **Multi-Voice Dialogue Casting:** Automatically splits quoted dialogue (`"..."`, `“...”`, `«...»`) from narration, attributes speakers via speech verbs and Co-Reader characters, and assigns distinct contrasting Kokoro voices with per-character voice overrides saved per book.
- **Vocab-Aware Pacing & Auto-Duck:** Automatically slows to `0.86x` on sentences containing your learning/looked-up words and pauses cleanly whenever you tap a word to look it up.

### Zero-Spoiler AI Co-Reader
- **Strict Spoiler Watermark:** Every AI feature is strictly bounded by your current `(chapterIndex, charOffset)` and never sees a single word ahead of your reading spot.
- **4-Tab Companion Sheet (`Recap` | `Cast` | `Theories` | `Ask`):** Catch-up briefings ("Previously On..."), interactive character relationship constellation graph with 1-tap jump to first mention, "Did I Call It?" prediction journal, and freeform EN/RU Q&A chat with your book.

### Colored Highlights, Margin Notes, Export & Quote Cards
- **4 Soft Editorial Markers:** Highlight any sentence or full paragraph in Warm Amber, Soft Sage, Slate Sky, or Dusty Rose with clickable margin notes rendered right below the passage.
- **Global Quotes & Notes Feed:** Dedicated `Quotes` tab across all books with instant search, color filters, notes-only toggle, tags, and 1-tap jump straight back to the passage.
- **Obsidian / Notion Markdown & Anki Export:** Export a single book or your entire filtered quote library to `.md` (YAML frontmatter, Book/Chapter headings, blockquotes, margin notes, tags) or Anki-ready UTF-8 `.tsv`.
- **Quote Card Studio (`1080 x 1350` PNG):** Offline Canvas renderer with 4 editorial themes (Warm Paper, Midnight Ink, Sage Folio, Rose Dusk), subtle paper texture, adaptive serif typography, toggleable margin note block, and 1-tap Save PNG or Share.

### 1-Tap Backup & Syncthing Merge Sync
- **Portable ZIP Backup & Two-Way Folder Sync:** Export/restore `bookphone-backup-*.zip` or point BookPhone at any Syncthing / local folder for conflict-free newest-timestamp two-way merging (`bookphone-sync.zip`) across phones and tablets.
- **Cross-Device Matching:** Matches books by content fingerprint and normalized `title|author` across progress, flashcards, lookups, bookmarks, colored quotes, margin notes, paragraph edits, theories, chat history, and character voice casts.

---

## Privacy & Offline-First Guarantee

- Reading, library indexing, full-text search, 1-tap EN-to-RU dictionary, spaced-repetition flashcards, `i+1` Vocabulary Compass, colored highlights, Markdown/Anki export, PNG Quote Cards, and Kokoro-82M neural narration run **100% locally on your device**.
- Cloud AI features (full-book translation, Grammar X-Ray, Zero-Spoiler Companion AI) are **strictly opt-in** using your own API key (BYOK).
- **API keys are never exported** into ZIP backups or Syncthing sync archives.

---

## Download

Grab the latest signed APK from the [Releases](https://github.com/WoodyWizard/BookPhone/releases/latest) page:

- **`BookPhone-v2.3.0-arm64-v8a.apk`** (~65 MB) - recommended for modern 64-bit Android phones and tablets.
- **`BookPhone-v2.3.0-universal.apk`** (~215 MB) - universal build supporting all Android ABIs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`).

---

## Tech Stack & Architecture

- **UI:** Kotlin, Jetpack Compose, Material 3, Navigation Compose, Coil 3
- **Persistence & Search:** Room SQLite (schema v7 with incremental migrations `1 -> 7`), dedicated WAL FTS5/FTS4 full-text index (`bookphone_fts.db`)
- **Offline ML & Audio:** `sherpa-onnx` (Kokoro-82M int8 ONNX TTS + bundled English lexicon), Google ML Kit On-Device Translation, Android `TextToSpeech` fallback
- **Document Parsers:** Custom streaming parsers for `FB2` / `FB2.ZIP`, `EPUB` (with bilingual sidecar support), `PDF` (`PdfRenderer` + PDFBox reflow), `TXT`, `RTF`, `HTML`

```text
app/src/main/java/com/bookphone/app/
├── data/
│   ├── audio/          # Kokoro-82M manager, ImmersionAudioController, DialogueVoiceCaster
│   ├── booktranslate/  # OpenAI-compatible client, full-book EPUB translator & difficulty adapter
│   ├── companion/      # Zero-Spoiler Co-Reader, digests, character lore, free Q&A chat
│   ├── db/             # Room entities, DAOs, BookPhoneDatabase (v7 migrations)
│   ├── lexical/        # Personal i+1 Vocabulary Compass & frequency rank scorer
│   ├── notes/          # 4 highlight markers, Obsidian/Anki QuoteExporter, PNG QuoteCardGenerator
│   ├── parser/         # FB2, EPUB, PDF, TXT, RTF, HTML loaders & metadata normalizer
│   ├── search/         # Dedicated WAL SQLite FTS5/FTS4 full-text search engine
│   ├── smartlib/       # Edition folding, hygiene report, Vibe search, SeriesTrackerEngine
│   ├── sync/           # 1-Tap ZIP Backup & conflict-free Syncthing two-way merge
│   └── translate/      # Offline EN-RU dictionary, lemmatizer, ML Kit, Grammar X-Ray, Paragraph repair
└── ui/
    ├── home/           # Home dashboard, reading streak, Tonight's Pick, i+1 Compass entry
    ├── library/        # Library tabs, FTS search UI, Series tracker, Hygiene & Translation sheets
    ├── notes/          # Global Quotes & Notes feed, Highlight Editor, Quote Card Studio
    ├── reader/         # Paged/Scroll/PDF reader, 1-tap popup, Audio mini-bar, Companion sheets
    ├── settings/       # Themes, folders, Backup & Sync, API config, Kokoro & ML Kit managers
    └── vocab/          # Spaced-repetition flashcards & Grammar archive
```

---

## Build from Source

### Prerequisites
- JDK 17+
- Android SDK (compileSdk 37 / minSdk 26)
- `local.properties` pointing to your Android SDK (`sdk.dir=/path/to/Android/Sdk`)

### Debug Build & Unit Tests
```bash
./gradlew :app:testDebugUnitTest --no-daemon
./gradlew :app:assembleDebug --no-daemon
```

### Signed Release Build
Create a local `keystore.properties` in the project root (already ignored by `.gitignore`):
```properties
storeFile=keystore/your-release.jks
storePassword=your-store-password
keyAlias=your-key-alias
keyPassword=your-key-password
```
Then build ABI-split and universal release APKs:
```bash
./gradlew :app:assembleRelease --no-daemon
```

---

## Support

If BookPhone makes reading and learning English more enjoyable, you can support its development:

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20BookPhone-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/chamomilewoods)

---

## License

Released under the [MIT License](LICENSE).
