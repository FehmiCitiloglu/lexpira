package com.lexpira.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.common.preferences.UserPreferencesStore
import com.lexpira.core.database.dao.SyncDao
import com.lexpira.core.database.entity.SyncPeerStateEntity
import com.lexpira.core.learning.interoperability.workspace.UnifiedWorkspaceBackupService
import com.lexpira.core.learning.interoperability.workspace.WorkspaceConflictPolicy
import com.lexpira.core.learning.interoperability.workspace.WorkspaceDryRunReport
import com.lexpira.core.learning.interoperability.workspace.WorkspaceExportSummary
import com.lexpira.core.learning.interoperability.workspace.WorkspaceRestoreSummary
import com.lexpira.core.learning.sync.ByosSyncScheduler
import com.lexpira.core.learning.sync.SyncBackendType
import com.lexpira.core.learning.sync.SyncConflictEvent
import com.lexpira.core.learning.sync.SyncEngine
import com.lexpira.core.learning.sync.SyncRunSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

data class BackupAndSyncFormState(
    val includePdfs: Boolean = false,
    val encryptArchive: Boolean = false,
    val exportPassword: String = "",
    val exportPasswordConfirm: String = "",
    val isExporting: Boolean = false,
    val lastExportSummary: WorkspaceExportSummary? = null,
    val conflictPolicy: WorkspaceConflictPolicy = WorkspaceConflictPolicy.MERGE_NEWEST,
    val selectedArchiveUri: Uri? = null,
    val selectedArchiveName: String? = null,
    val archiveRequiresPassword: Boolean = false,
    val restorePassword: String = "",
    val isInspecting: Boolean = false,
    val isRestoring: Boolean = false,
    val dryRunReport: WorkspaceDryRunReport? = null,
    val lastRestoreSummary: WorkspaceRestoreSummary? = null,
    val selectedBackendTab: SyncBackendType = SyncBackendType.SAF_FOLDER,
    val webDavUrl: String = "",
    val webDavUsername: String = "",
    val webDavPassword: String = "",
    val isVerifyingWebDav: Boolean = false,
    val isSyncingNow: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class BackupAndSyncViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backupService: UnifiedWorkspaceBackupService,
    private val syncEngine: SyncEngine,
    private val syncDao: SyncDao,
    private val syncScheduler: ByosSyncScheduler,
    private val preferencesStore: UserPreferencesStore,
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = preferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val peers: StateFlow<List<SyncPeerStateEntity>> = syncDao.observePeers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val unsyncedCount: StateFlow<Int> = syncDao.observeUnsyncedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val recentRuns: StateFlow<List<SyncRunSummary>> = syncEngine.recentRuns
    val recentConflicts: StateFlow<List<SyncConflictEvent>> = syncEngine.recentConflicts

    private val _uiState = MutableStateFlow(BackupAndSyncFormState())
    val uiState: StateFlow<BackupAndSyncFormState> = _uiState.asStateFlow()

    fun suggestedArchiveFileName(): String =
        "tomevo-backup-${LocalDate.now()}.tomevo-backup"

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun setIncludePdfs(include: Boolean) {
        _uiState.update { it.copy(includePdfs = include) }
    }

    fun setEncryptArchive(encrypt: Boolean) {
        _uiState.update {
            it.copy(
                encryptArchive = encrypt,
                exportPassword = if (encrypt) it.exportPassword else "",
                exportPasswordConfirm = if (encrypt) it.exportPasswordConfirm else "",
            )
        }
    }

    fun setExportPassword(value: String) {
        _uiState.update { it.copy(exportPassword = value) }
    }

    fun setExportPasswordConfirm(value: String) {
        _uiState.update { it.copy(exportPasswordConfirm = value) }
    }

    fun setConflictPolicy(policy: WorkspaceConflictPolicy) {
        _uiState.update { it.copy(conflictPolicy = policy) }
        val currentUri = _uiState.value.selectedArchiveUri
        if (currentUri != null && (!_uiState.value.archiveRequiresPassword || _uiState.value.restorePassword.isNotEmpty())) {
            runDryRunInspection()
        }
    }

    fun setRestorePassword(value: String) {
        _uiState.update { it.copy(restorePassword = value) }
    }

    fun setSelectedBackendTab(type: SyncBackendType) {
        _uiState.update { it.copy(selectedBackendTab = type) }
    }

    fun setWebDavUrl(value: String) {
        _uiState.update { it.copy(webDavUrl = value) }
    }

    fun setWebDavUsername(value: String) {
        _uiState.update { it.copy(webDavUsername = value) }
    }

    fun setWebDavPassword(value: String) {
        _uiState.update { it.copy(webDavPassword = value) }
    }

    fun clearSyncLogs() {
        syncEngine.clearDiagnosticLogs()
    }

    // ---- Backup Export & Restore Actions ---------------------------------------

    fun exportBackupToUri(destinationUri: Uri) {
        viewModelScope.launch {
            val strings = currentStrings()
            val state = _uiState.value
            if (state.encryptArchive) {
                if (state.exportPassword.length < 6) {
                    _uiState.update { it.copy(errorMessage = strings.backupSync.msgPasswordTooShort) }
                    return@launch
                }
                if (state.exportPassword != state.exportPasswordConfirm) {
                    _uiState.update { it.copy(errorMessage = strings.backupSync.msgPasswordMismatch) }
                    return@launch
                }
            }

            _uiState.update { it.copy(isExporting = true, errorMessage = null, statusMessage = null) }
            val passwordChars = if (state.encryptArchive) state.exportPassword.toCharArray() else null
            val result = withContext(Dispatchers.IO) {
                val outStream = context.contentResolver.openOutputStream(destinationUri)
                if (outStream == null) {
                    AppResult.Err(com.lexpira.core.common.AppError.Storage("Could not open selected destination."))
                } else {
                    outStream.use { stream ->
                        backupService.exportBackupToStream(
                            outputStream = stream,
                            includePdfs = state.includePdfs,
                            password = passwordChars,
                        )
                    }
                }
            }
            passwordChars?.fill('\u0000')

            when (result) {
                is AppResult.Ok -> {
                    val summary = result.value
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            lastExportSummary = summary,
                            exportPassword = "",
                            exportPasswordConfirm = "",
                            statusMessage = strings.backupSync.msgBackupExported(
                                summary.counts.documents,
                                summary.counts.studyCards,
                            ),
                        )
                    }
                }
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            errorMessage = strings.formatAppError(result.error, strings.backupSync.dryRunInvalidBadge),
                        )
                    }
                }
            }
        }
    }

    fun onRestoreArchiveSelected(uri: Uri) {
        viewModelScope.launch {
            val strings = currentStrings()
            val name = queryDisplayName(uri)
            _uiState.update {
                it.copy(
                    selectedArchiveUri = uri,
                    selectedArchiveName = name,
                    archiveRequiresPassword = false,
                    restorePassword = "",
                    dryRunReport = null,
                    lastRestoreSummary = null,
                    isInspecting = true,
                    errorMessage = null,
                    statusMessage = null,
                )
            }

            val headerRes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use(backupService::inspectArchiveHeader)
                    ?: AppResult.Err(com.lexpira.core.common.AppError.Storage("Cannot read selected backup file."))
            }
            when (headerRes) {
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(
                            isInspecting = false,
                            errorMessage = strings.formatAppError(headerRes.error, strings.backupSync.dryRunInvalidBadge),
                        )
                    }
                }
                is AppResult.Ok -> {
                    if (headerRes.value.encrypted) {
                        _uiState.update {
                            it.copy(
                                isInspecting = false,
                                archiveRequiresPassword = true,
                            )
                        }
                    } else {
                        runDryRunInspection()
                    }
                }
            }
        }
    }

    fun runDryRunInspection() {
        val uri = _uiState.value.selectedArchiveUri ?: return
        viewModelScope.launch {
            val strings = currentStrings()
            val state = _uiState.value
            val pwd = state.restorePassword.takeIf { state.archiveRequiresPassword && it.isNotEmpty() }?.toCharArray()
            _uiState.update { it.copy(isInspecting = true, errorMessage = null) }

            val reportRes = withContext(Dispatchers.IO) {
                val tempCopy = copyUriToTempCache(uri)
                    ?: return@withContext AppResult.Err(com.lexpira.core.common.AppError.Storage("Cannot open selected archive."))
                try {
                    backupService.dryRunRestore(
                        archiveFile = tempCopy,
                        policy = state.conflictPolicy,
                        password = pwd,
                    )
                } finally {
                    tempCopy.delete()
                }
            }
            pwd?.fill('\u0000')

            when (reportRes) {
                is AppResult.Ok -> {
                    _uiState.update {
                        it.copy(
                            isInspecting = false,
                            dryRunReport = reportRes.value,
                            errorMessage = if (reportRes.value.valid) null else reportRes.value.errors.joinToString("\n"),
                        )
                    }
                }
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(
                            isInspecting = false,
                            dryRunReport = null,
                            errorMessage = strings.formatAppError(reportRes.error, strings.backupSync.dryRunInvalidBadge),
                        )
                    }
                }
            }
        }
    }

    fun executeRestore() {
        val uri = _uiState.value.selectedArchiveUri ?: return
        viewModelScope.launch {
            val strings = currentStrings()
            val state = _uiState.value
            val pwd = state.restorePassword.takeIf { state.archiveRequiresPassword && it.isNotEmpty() }?.toCharArray()
            _uiState.update { it.copy(isRestoring = true, errorMessage = null, statusMessage = null) }

            val restoreRes = withContext(Dispatchers.IO) {
                val tempCopy = copyUriToTempCache(uri)
                    ?: return@withContext AppResult.Err(com.lexpira.core.common.AppError.Storage("Cannot open selected archive."))
                try {
                    backupService.restoreFromFile(
                        archiveFile = tempCopy,
                        policy = state.conflictPolicy,
                        password = pwd,
                    )
                } finally {
                    tempCopy.delete()
                }
            }
            pwd?.fill('\u0000')

            when (restoreRes) {
                is AppResult.Ok -> {
                    val s = restoreRes.value
                    _uiState.update {
                        it.copy(
                            isRestoring = false,
                            lastRestoreSummary = s,
                            restorePassword = "",
                            statusMessage = strings.backupSync.msgWorkspaceRestored(
                                s.restoredDocuments,
                                s.restoredAnnotations,
                                s.restoredStudyCards,
                            ),
                        )
                    }
                }
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(
                            isRestoring = false,
                            errorMessage = strings.formatAppError(restoreRes.error, strings.backupSync.dryRunInvalidBadge),
                        )
                    }
                }
            }
        }
    }

    // ---- BYOS Accountless Sync Actions -----------------------------------------

    fun onSafFolderSelected(treeUri: Uri) {
        viewModelScope.launch {
            val strings = currentStrings()
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            when (val res = syncEngine.configureSafPeer(treeUri.toString())) {
                is AppResult.Ok -> {
                    val prefs = preferencesStore.preferences.first()
                    syncScheduler.refreshSchedule(
                        enabled = prefs.byosSyncEnabled,
                        intervalHours = prefs.byosPeriodicIntervalHours,
                        wifiOnly = prefs.byosWifiOnly,
                    )
                    _uiState.update {
                        it.copy(statusMessage = strings.backupSync.msgSafFolderConnected, errorMessage = null)
                    }
                }
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(errorMessage = strings.formatAppError(res.error, strings.backupSync.syncStatusError))
                    }
                }
            }
        }
    }

    fun verifyAndSaveWebDav() {
        viewModelScope.launch {
            val strings = currentStrings()
            val state = _uiState.value
            _uiState.update { it.copy(isVerifyingWebDav = true, errorMessage = null, statusMessage = null) }

            val configRes = syncEngine.configureWebDavPeer(
                collectionUrl = state.webDavUrl,
                username = state.webDavUsername,
                password = state.webDavPassword,
            )
            if (configRes is AppResult.Err) {
                _uiState.update {
                    it.copy(
                        isVerifyingWebDav = false,
                        errorMessage = strings.formatAppError(configRes.error, strings.backupSync.syncStatusError),
                    )
                }
                return@launch
            }
            val peer = (configRes as AppResult.Ok).value
            when (val verifyRes = syncEngine.verifyPeerConnection(peer.peerId)) {
                is AppResult.Ok -> {
                    val prefs = preferencesStore.preferences.first()
                    syncScheduler.refreshSchedule(
                        enabled = prefs.byosSyncEnabled,
                        intervalHours = prefs.byosPeriodicIntervalHours,
                        wifiOnly = prefs.byosWifiOnly,
                    )
                    _uiState.update {
                        it.copy(
                            isVerifyingWebDav = false,
                            webDavPassword = "",
                            statusMessage = strings.backupSync.msgWebDavConnected,
                        )
                    }
                }
                is AppResult.Err -> {
                    syncEngine.removePeer(peer.peerId)
                    _uiState.update {
                        it.copy(
                            isVerifyingWebDav = false,
                            errorMessage = strings.formatAppError(verifyRes.error, strings.backupSync.syncStatusError),
                        )
                    }
                }
            }
        }
    }

    fun disconnectPeer(peerId: String) {
        viewModelScope.launch {
            syncEngine.removePeer(peerId)
            val prefs = preferencesStore.preferences.first()
            syncScheduler.refreshSchedule(
                enabled = prefs.byosSyncEnabled,
                intervalHours = prefs.byosPeriodicIntervalHours,
                wifiOnly = prefs.byosWifiOnly,
            )
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            val strings = currentStrings()
            if (syncDao.allPeers().isEmpty()) {
                _uiState.update { it.copy(errorMessage = strings.backupSync.msgNoSyncTargetConfigured) }
                return@launch
            }
            _uiState.update { it.copy(isSyncingNow = true, errorMessage = null, statusMessage = null) }
            when (val res = syncEngine.syncAllConfiguredPeers()) {
                is AppResult.Ok -> {
                    val summaries = res.value
                    val pushed = summaries.sumOf { it.pushedDeltas }
                    val applied = summaries.sumOf { it.appliedRemoteChanges }
                    val replayed = summaries.sumOf { it.replayedFsrsCards }
                    _uiState.update {
                        it.copy(
                            isSyncingNow = false,
                            statusMessage = strings.backupSync.msgSyncCompleted(pushed, applied, replayed),
                        )
                    }
                }
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(
                            isSyncingNow = false,
                            errorMessage = strings.formatAppError(res.error, strings.backupSync.syncStatusError),
                        )
                    }
                }
            }
        }
    }

    fun setPeriodicSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setByosSyncEnabled(enabled)
            val prefs = preferencesStore.preferences.first()
            syncScheduler.refreshSchedule(
                enabled = enabled,
                intervalHours = prefs.byosPeriodicIntervalHours,
                wifiOnly = prefs.byosWifiOnly,
            )
        }
    }

    fun setPeriodicIntervalHours(hours: Int) {
        viewModelScope.launch {
            preferencesStore.setByosPeriodicIntervalHours(hours)
            val prefs = preferencesStore.preferences.first()
            syncScheduler.refreshSchedule(
                enabled = prefs.byosSyncEnabled,
                intervalHours = hours,
                wifiOnly = prefs.byosWifiOnly,
            )
        }
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch {
            preferencesStore.setByosWifiOnly(wifiOnly)
            val prefs = preferencesStore.preferences.first()
            syncScheduler.refreshSchedule(
                enabled = prefs.byosSyncEnabled,
                intervalHours = prefs.byosPeriodicIntervalHours,
                wifiOnly = wifiOnly,
            )
        }
    }

    private suspend fun currentStrings(): AppStrings {
        val lang = preferencesStore.preferences.first().appLanguage
        return AppStrings.forLanguage(lang)
    }

    private fun copyUriToTempCache(uri: Uri): File? = runCatching {
        val dir = File(context.cacheDir, "tomevo_backup_staging").apply { mkdirs() }
        val temp = File(dir, "inspect-${UUID.randomUUID()}.tomevo-backup")
        context.contentResolver.openInputStream(uri)?.use { input ->
            temp.outputStream().use { out -> input.copyTo(out) }
            temp
        }
    }.getOrNull()

    private fun queryDisplayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "backup.tomevo-backup"
    }.getOrDefault("backup.tomevo-backup")
}
