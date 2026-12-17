package com.bookphone.app

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.ui.library.LibraryViewModel
import com.bookphone.app.ui.navigation.BookPhoneAppHost
import com.bookphone.app.ui.theme.BookPhoneTheme

class MainActivity : ComponentActivity() {

    private val libraryViewModel: LibraryViewModel by viewModels()
    private val volumePageSignal = mutableIntStateOf(0)
    private var readerActive = false

    private val pickFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            libraryViewModel.handlePickedTreeUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Debug-only automation hook to scan a local directory path directly
        if (BuildConfig.DEBUG) {
            intent?.getStringExtra("scan_dir")?.takeIf { it.isNotBlank() }?.let { dirPath ->
                libraryViewModel.addAndScanDirectPath(dirPath)
            }
        }

        val app = application as BookPhoneApplication
        setContent {
            val settings by app.preferences.settings.collectAsStateWithLifecycle()
            BookPhoneTheme(appThemeMode = settings.appTheme) {
                BookPhoneAppHost(
                    libraryViewModel = libraryViewModel,
                    volumePageSignal = volumePageSignal.intValue,
                    onPickFolder = { pickFolderLauncher.launch(null) },
                    onReaderActiveChanged = { active -> readerActive = active }
                )
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val app = application as BookPhoneApplication
        if (readerActive && app.preferences.settings.value.volumeKeyPaging && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    volumePageSignal.intValue += 1
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    volumePageSignal.intValue -= 1
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
