package com.bookphone.app

import android.app.Application
import com.bookphone.app.data.audio.ImmersionAudioController
import com.bookphone.app.data.audio.KokoroModelManager
import com.bookphone.app.data.audio.RussianIpaG2p
import com.bookphone.app.data.audio.RussianPiperModelManager
import com.bookphone.app.data.audio.RussianTextNormalizer
import com.bookphone.app.data.booktranslate.BookTranslationManager
import com.bookphone.app.data.companion.BookAnalysisManager
import com.bookphone.app.data.companion.SpoilerFreeCompanion
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.lexical.LexicalCompassEngine
import com.bookphone.app.data.prefs.AiConfigPreferences
import com.bookphone.app.data.prefs.ReaderPreferences
import com.bookphone.app.data.scanner.LibraryScanner
import com.bookphone.app.data.search.FullTextSearchEngine
import com.bookphone.app.data.smartlib.LibraryCuratorEngine
import com.bookphone.app.data.sync.BackupSyncManager
import com.bookphone.app.data.translate.EnglishAiCoach
import com.bookphone.app.data.translate.MlKitTranslator
import com.bookphone.app.data.translate.OfflineDefinitionsDictionary
import com.bookphone.app.data.translate.OfflineDictionary
import com.bookphone.app.data.translate.ParagraphRepairService
import com.bookphone.app.data.translate.PassageSimplifier
import com.bookphone.app.data.translate.TranslationEngine
import com.bookphone.app.data.translate.TtsSpeaker
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BookPhoneApplication : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: BookPhoneDatabase by lazy { BookPhoneDatabase.getInstance(this) }
    val preferences: ReaderPreferences by lazy { ReaderPreferences(this) }
    val aiConfigPreferences: AiConfigPreferences by lazy { AiConfigPreferences(this) }
    val scanner: LibraryScanner by lazy { LibraryScanner(this, database) }
    val offlineDictionary: OfflineDictionary by lazy { OfflineDictionary(this) }
    val offlineDefinitionsDictionary: OfflineDefinitionsDictionary by lazy { OfflineDefinitionsDictionary(this) }
    val mlKitTranslator: MlKitTranslator by lazy { MlKitTranslator() }
    val translationEngine: TranslationEngine by lazy {
        TranslationEngine(offlineDictionary, offlineDefinitionsDictionary, mlKitTranslator)
    }
    val englishAiCoach: EnglishAiCoach by lazy { EnglishAiCoach(database) }
    val passageSimplifier: PassageSimplifier by lazy { PassageSimplifier(database) }
    val paragraphRepairService: ParagraphRepairService by lazy { ParagraphRepairService(database) }
    val spoilerFreeCompanion: SpoilerFreeCompanion by lazy { SpoilerFreeCompanion(database) }
    val bookAnalysisManager: BookAnalysisManager by lazy {
        BookAnalysisManager(this, database, appScope)
    }
    val libraryCuratorEngine: LibraryCuratorEngine by lazy {
        LibraryCuratorEngine(database)
    }
    val lexicalCompassEngine: LexicalCompassEngine by lazy {
        LexicalCompassEngine(this, database, appScope)
    }
    val fullTextSearchEngine: FullTextSearchEngine by lazy {
        FullTextSearchEngine(this, appScope)
    }
    val backupSyncManager: BackupSyncManager by lazy {
        BackupSyncManager(this, database, preferences)
    }
    val kokoroModelManager: KokoroModelManager by lazy { KokoroModelManager(this, appScope) }
    val russianPiperModelManager: RussianPiperModelManager by lazy { RussianPiperModelManager(this, appScope) }
    val immersionAudioController: ImmersionAudioController by lazy {
        ImmersionAudioController(
            context = this,
            kokoroManager = kokoroModelManager,
            russianPiperManager = russianPiperModelManager,
            database = database,
            preferences = preferences,
            appScope = appScope
        )
    }
    val bookTranslationManager: BookTranslationManager by lazy {
        BookTranslationManager(this, database, appScope)
    }
    val ttsSpeaker: TtsSpeaker by lazy { TtsSpeaker(this) }

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        appScope.launch(Dispatchers.IO) {
            translationEngine.warmUp()
            RussianTextNormalizer.warmUp(applicationContext)
            RussianIpaG2p.warmUp(applicationContext)
        }
    }

    override fun onTerminate() {
        immersionAudioController.release()
        ttsSpeaker.shutdown()
        super.onTerminate()
    }
}
