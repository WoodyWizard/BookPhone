package com.bookphone.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.BookPhoneApplication
import com.bookphone.app.data.booktranslate.OpenAiCompatClient
import com.bookphone.app.data.prefs.AiProviderPreset
import com.bookphone.app.data.prefs.AppThemeMode
import com.bookphone.app.data.prefs.BookTranslationStyle
import com.bookphone.app.data.translate.MlKitModelState
import com.bookphone.app.ui.library.LibraryViewModel
import com.bookphone.app.ui.reader.KokoroVoicePackCard
import com.bookphone.app.ui.reader.RussianPiperVoicePackCard
import com.bookphone.app.ui.theme.ScanProgressBanner
import com.bookphone.app.ui.theme.pluralBooks
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    libraryViewModel: LibraryViewModel,
    onBack: () -> Unit,
    onPickFolder: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as BookPhoneApplication
    val settings by app.preferences.settings.collectAsStateWithLifecycle()
    val aiConfig by app.aiConfigPreferences.config.collectAsStateWithLifecycle()
    val roots by libraryViewModel.scanRoots.collectAsStateWithLifecycle()
    val scanProgress by libraryViewModel.scanProgress.collectAsStateWithLifecycle()
    val mlKitState by app.translationEngine.mlKitModelState.collectAsStateWithLifecycle()
    val kokoroState by app.kokoroModelManager.state.collectAsStateWithLifecycle()
    val russianPiperState by app.russianPiperModelManager.state.collectAsStateWithLifecycle()
    val audioState by app.immersionAudioController.state.collectAsStateWithLifecycle()
    val ftsProgress by libraryViewModel.fullTextIndexProgress.collectAsStateWithLifecycle()
    val hasFastAccess = libraryViewModel.hasFastFileAccess()
    val scope = rememberCoroutineScope()

    var showApiKey by remember { mutableStateOf(false) }
    var isTestingApi by remember { mutableStateOf(false) }
    var apiStatusMessage by remember { mutableStateOf<String?>(null) }
    var apiStatusError by remember { mutableStateOf(false) }

    var isBackupBusy by remember { mutableStateOf(false) }
    var backupStatusMessage by remember { mutableStateOf<String?>(null) }
    var backupStatusError by remember { mutableStateOf(false) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isBackupBusy = true
                backupStatusMessage = null
                backupStatusError = false
                app.backupSyncManager.exportBackupToUri(uri).onSuccess { msg ->
                    backupStatusMessage = msg
                    backupStatusError = false
                }.onFailure { err ->
                    backupStatusMessage = err.message ?: "Export failed"
                    backupStatusError = true
                }
                isBackupBusy = false
            }
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isBackupBusy = true
                backupStatusMessage = null
                backupStatusError = false
                app.backupSyncManager.restoreAndMergeFromUri(uri).onSuccess { summary ->
                    backupStatusMessage = summary.toStatusLine()
                    backupStatusError = false
                }.onFailure { err ->
                    backupStatusMessage = err.message ?: "Restore failed"
                    backupStatusError = true
                }
                isBackupBusy = false
            }
        }
    }

    val pickSyncFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val folderName = runCatching {
                DocumentFile.fromTreeUri(context, treeUri)?.name
            }.getOrNull().orEmpty().ifBlank { treeUri.lastPathSegment ?: "Sync Folder" }
            app.preferences.update {
                it.copy(syncFolderUri = treeUri.toString(), syncFolderName = folderName)
            }
            scope.launch {
                isBackupBusy = true
                backupStatusMessage = null
                backupStatusError = false
                app.backupSyncManager.syncWithFolderUri(treeUri).onSuccess { summary ->
                    backupStatusMessage = "Synced with \"$folderName\" · ${summary.toStatusLine()}"
                    backupStatusError = false
                }.onFailure { err ->
                    backupStatusMessage = err.message ?: "Folder sync failed"
                    backupStatusError = true
                }
                isBackupBusy = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScanProgressBanner(progress = scanProgress)

            // Section 1: App Appearance (Global System / Light / Dark Theme)
            SettingsCard(title = "App Appearance") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.appTheme == mode,
                            onClick = { app.preferences.update { it.copy(appTheme = mode) } },
                            label = { Text(mode.displayName, maxLines = 1) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }

            // Section 2: Library Folders & Fast Access
            SettingsCard(title = "Library Folders") {
                if (roots.isEmpty()) {
                    Text(
                        text = "No folders selected yet. Add a folder containing your FB2, EPUB, or PDF books.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    roots.forEachIndexed { idx, root ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = root.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${pluralBooks(root.bookCount)} · ${if (root.isContentUri) "SAF" else "Direct access"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { libraryViewModel.removeScanRoot(root.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove folder",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (idx < roots.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onPickFolder,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Folder")
                    }
                    if (roots.isNotEmpty()) {
                        OutlinedButton(
                            onClick = libraryViewModel::rescanAll,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Rescan", modifier = Modifier.size(17.dp))
                        }
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (hasFastAccess) Icons.Rounded.CheckCircle else Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = if (hasFastAccess) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (hasFastAccess) "Fast indexing enabled" else "Fast access for 3,000+ books",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (hasFastAccess) {
                                    "Books are indexed directly from storage without Android SAF delays."
                                } else {
                                    "Granting All Files Access speeds up indexing large libraries by 20-50x."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (!hasFastAccess) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text("Enable in Android Settings")
                        }
                    }
                }
            }

            // Section 2.5: Backup & Sync (ZIP / Local Folder / Syncthing)
            SettingsCard(title = "Backup & Sync (ZIP / Syncthing)") {
                Text(
                    text = "Export or merge reading progress, flashcards, word lookups, bookmarks, paragraph edits, chat history, and voice casts across devices. API keys are never exported.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                            exportBackupLauncher.launch("bookphone-backup-$stamp.zip")
                        },
                        enabled = !isBackupBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isBackupBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(17.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Export ZIP", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            restoreBackupLauncher.launch(arrayOf("application/zip", "application/json", "*/*"))
                        },
                        enabled = !isBackupBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Restore ZIP", maxLines = 1)
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (settings.syncFolderName.isNotBlank()) {
                                "Sync Folder: ${settings.syncFolderName}"
                            } else {
                                "Syncthing / Local Sync Folder"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val syncSub = if (settings.lastSyncAt > 0L) {
                            val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(settings.lastSyncAt))
                            "Last merged: $fmt · Conflict-free newest-wins"
                        } else {
                            "Pick any Syncthing or local folder to two-way merge bookphone-sync.zip"
                        }
                        Text(
                            text = syncSub,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (settings.syncFolderUri.isNotBlank()) {
                        Button(
                            onClick = {
                                val parsed = Uri.parse(settings.syncFolderUri)
                                scope.launch {
                                    isBackupBusy = true
                                    backupStatusMessage = null
                                    backupStatusError = false
                                    app.backupSyncManager.syncWithFolderUri(parsed).onSuccess { summary ->
                                        backupStatusMessage = "Synced · ${summary.toStatusLine()}"
                                        backupStatusError = false
                                    }.onFailure { err ->
                                        backupStatusMessage = err.message ?: "Sync failed"
                                        backupStatusError = true
                                    }
                                    isBackupBusy = false
                                }
                            },
                            enabled = !isBackupBusy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sync Now", maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = { pickSyncFolderLauncher.launch(null) },
                        enabled = !isBackupBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (settings.syncFolderUri.isNotBlank()) "Change Folder" else "Select Sync Folder",
                            maxLines = 1
                        )
                    }
                }

                if (!backupStatusMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = backupStatusMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (backupStatusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                    )
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(10.dp))

                // Full-Text Search (FTS5) Index Maintenance
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FindInPage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Full-Text Search Index (${ftsProgress.engineName})",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = if (ftsProgress.isIndexing) {
                                "Indexing ${ftsProgress.indexedBooks} / ${ftsProgress.totalBooks}: ${ftsProgress.currentTitle}"
                            } else {
                                "${ftsProgress.indexedBooks} / ${ftsProgress.totalBooks} books · ${ftsProgress.totalChunks} passages ready"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (ftsProgress.isIndexing) {
                        OutlinedButton(
                            onClick = libraryViewModel::cancelFullTextIndex,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Stop")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { libraryViewModel.startFullTextIndex(forceRebuild = false) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(if (ftsProgress.indexedBooks > 0) "Update" else "Build")
                        }
                    }
                }
                if (ftsProgress.isIndexing && ftsProgress.totalBooks > 0) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (ftsProgress.indexedBooks.toFloat() / ftsProgress.totalBooks.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                }
            }

            // Section 3: Full-Book AI Translation & Grammar X-Ray API
            SettingsCard(title = "AI Translation & Grammar (API)") {
                Text(
                    text = "Connect OpenCode Go, DeepSeek, OpenAI, or any OpenAI-compatible endpoint for full-book EPUB translation, Grammar X-Ray, and contextual meanings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AiProviderPreset.entries) { preset ->
                        FilterChip(
                            selected = aiConfig.preset == preset,
                            onClick = {
                                app.aiConfigPreferences.selectPreset(preset)
                                apiStatusMessage = null
                            },
                            label = { Text(preset.displayName) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = aiConfig.apiKey,
                    onValueChange = { v -> app.aiConfigPreferences.update { it.copy(apiKey = v) } },
                    label = { Text("API Key (${aiConfig.preset.displayName})") },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle key visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = aiConfig.baseUrl,
                    onValueChange = { v -> app.aiConfigPreferences.update { it.copy(baseUrl = v) } },
                    label = { Text("Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = aiConfig.modelId,
                    onValueChange = { v -> app.aiConfigPreferences.update { it.copy(modelId = v) } },
                    label = { Text("Model ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val quickModels = remember(aiConfig.preset, aiConfig.fetchedModels) {
                    (aiConfig.fetchedModels + aiConfig.preset.suggestedModels).distinct().take(12)
                }
                if (quickModels.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(quickModels) { model ->
                            FilterChip(
                                selected = aiConfig.modelId == model,
                                onClick = { app.aiConfigPreferences.update { it.copy(modelId = model) } },
                                label = { Text(model, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                shape = RoundedCornerShape(8.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                isTestingApi = true
                                apiStatusMessage = null
                                val res = OpenAiCompatClient.fetchModels(aiConfig.baseUrl, aiConfig.apiKey)
                                isTestingApi = false
                                res.onSuccess { models ->
                                    app.aiConfigPreferences.update { it.copy(fetchedModels = models) }
                                    apiStatusError = false
                                    apiStatusMessage = "Loaded ${models.size} models"
                                }.onFailure { err ->
                                    apiStatusError = true
                                    apiStatusMessage = err.message ?: "Failed to load model list"
                                }
                            }
                        },
                        enabled = !isTestingApi && aiConfig.apiKey.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Load Models")
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                isTestingApi = true
                                apiStatusMessage = null
                                val res = OpenAiCompatClient.testConnection(
                                    aiConfig.baseUrl,
                                    aiConfig.apiKey,
                                    aiConfig.modelId
                                )
                                isTestingApi = false
                                res.onSuccess {
                                    apiStatusError = false
                                    apiStatusMessage = "Connection OK (${aiConfig.modelId})"
                                }.onFailure { err ->
                                    apiStatusError = true
                                    apiStatusMessage = err.message ?: "Connection failed"
                                }
                            }
                        },
                        enabled = !isTestingApi && aiConfig.isConfigured,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isTestingApi) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Test")
                        }
                    }
                }

                if (!apiStatusMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = apiStatusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (apiStatusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Default English Style",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.height(6.dp))
                // Horizontal scrolling strip so style labels never truncate on any screen width
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(BookTranslationStyle.entries) { st ->
                        FilterChip(
                            selected = aiConfig.style == st,
                            onClick = { app.aiConfigPreferences.update { it.copy(style = st) } },
                            label = { Text(st.label, maxLines = 1) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }

            // Section 4: Offline Neural Immersion Reading (Kokoro-82M EN + Piper FP16 RU)
            SettingsCard(title = "Offline Neural Voices (Immersion Reading)") {
                KokoroVoicePackCard(
                    kokoroState = kokoroState,
                    palette = null,
                    onDownload = app.kokoroModelManager::startDownload,
                    onCancel = app.kokoroModelManager::cancelDownload,
                    onDelete = app.kokoroModelManager::deleteModel
                )
                Spacer(Modifier.height(10.dp))
                RussianPiperVoicePackCard(
                    packState = russianPiperState,
                    selectedVoice = audioState.russianPiperVoice,
                    palette = null,
                    onSelectVoice = app.immersionAudioController::setRussianPiperVoice,
                    onDownloadVoice = app.russianPiperModelManager::startDownload,
                    onCancelDownload = app.russianPiperModelManager::cancelDownload,
                    onDeleteVoice = { voice ->
                        app.immersionAudioController.releaseRussianPiperVoice(voice)
                        app.russianPiperModelManager.deleteVoice(voice)
                    }
                )
            }

            // Section 5: Offline Instant Dictionary, Definitions & Reading Controls
            SettingsCard(title = "Offline Dictionary & Definitions (EN / RU)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Built-in EN-RU Translation Dictionary", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "63,904 entries with IPA & phrasal verbs · 100% offline (<15 ms)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Built-in EN & RU Explanatory Definitions", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "145k English (WordNet 2026) + 275k Russian (Wiktionary) with stress & synonyms · 100% offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Offline Phrase & Sentence Model (ML Kit)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = when (mlKitState) {
                                MlKitModelState.READY -> "Downloaded · works completely offline"
                                MlKitModelState.DOWNLOADING -> "Downloading language model (~30 MB)..."
                                MlKitModelState.ERROR -> "Download failed. Check your connection and retry."
                                else -> "Not downloaded (~30 MB one-time download)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    when (mlKitState) {
                        MlKitModelState.READY -> Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Ready",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        MlKitModelState.DOWNLOADING -> CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp
                        )
                        else -> OutlinedButton(
                            onClick = { scope.launch { app.translationEngine.downloadOfflineModel(wifiOnly = false) } },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Download")
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(8.dp))

                SettingsSwitchItem(
                    title = "Auto-enable 1-tap translation for English books",
                    checked = settings.autoEnableTranslateForEnglish,
                    onCheckedChange = { c -> app.preferences.update { it.copy(autoEnableTranslateForEnglish = c) } }
                )
                SettingsSwitchItem(
                    title = "Underline looked-up & learning words in text",
                    checked = settings.highlightLearningWords,
                    onCheckedChange = { c -> app.preferences.update { it.copy(highlightLearningWords = c) } }
                )
                SettingsSwitchItem(
                    title = "Auto-save translated words to Flashcards",
                    checked = settings.autoSaveTranslatedWords,
                    onCheckedChange = { c -> app.preferences.update { it.copy(autoSaveTranslatedWords = c) } }
                )
                SettingsSwitchItem(
                    title = "Turn pages with Volume keys",
                    checked = settings.volumeKeyPaging,
                    onCheckedChange = { c -> app.preferences.update { it.copy(volumeKeyPaging = c) } }
                )
                SettingsSwitchItem(
                    title = "Bilingual Peek & Paragraph Edit mode",
                    checked = settings.bilingualPeekMode,
                    onCheckedChange = { c -> app.preferences.update { it.copy(bilingualPeekMode = c) } }
                )
                if (settings.bilingualPeekMode) {
                    SettingsSwitchItem(
                        title = "Show all original subtitles under paragraphs",
                        checked = settings.bilingualShowAllSubtitles,
                        onCheckedChange = { c -> app.preferences.update { it.copy(bilingualShowAllSubtitles = c) } }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingsSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
