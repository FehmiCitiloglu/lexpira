package com.lexpira.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.common.i18n.BackupSyncStrings
import com.lexpira.core.database.entity.SyncPeerStateEntity
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.learning.interoperability.workspace.WorkspaceConflictPolicy
import com.lexpira.core.learning.sync.SyncBackendType
import com.lexpira.core.learning.sync.SyncConflictDecision
import com.lexpira.core.learning.sync.SyncConflictEvent
import com.lexpira.core.learning.sync.SyncRunSummary
import java.text.DateFormat
import java.util.Date

/**
 * Bounded, tablet-ergonomic Backup (`.tomevo-backup`) & Accountless BYOS Sync screen (Phase 9).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BackupAndSyncScreen(
    onBack: () -> Unit,
    viewModel: BackupAndSyncViewModel = hiltViewModel(),
) {
    val strings = LocalAppStrings.current
    val bs = strings.backupSync
    val prefs by viewModel.preferences.collectAsState()
    val state by viewModel.uiState.collectAsState()
    val peers by viewModel.peers.collectAsState()
    val unsyncedCount by viewModel.unsyncedCount.collectAsState()
    val recentRuns by viewModel.recentRuns.collectAsState()
    val recentConflicts by viewModel.recentConflicts.collectAsState()

    var activeTab by rememberSaveable { mutableIntStateOf(0) }
    var confirmReplaceAllDialog by rememberSaveable { mutableStateOf(false) }
    var disconnectConfirmPeerId by rememberSaveable { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) viewModel.exportBackupToUri(uri)
    }

    val openArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.onRestoreArchiveSelected(uri)
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) viewModel.onSafFolderSelected(treeUri)
    }

    if (confirmReplaceAllDialog) {
        AlertDialog(
            onDismissRequest = { confirmReplaceAllDialog = false },
            title = { Text(bs.replaceAllConfirmTitle) },
            text = { Text(bs.replaceAllConfirmBody) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmReplaceAllDialog = false
                        viewModel.executeRestore()
                    },
                ) {
                    Text(bs.executeRestoreBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplaceAllDialog = false }) {
                    Text(strings.common.cancel)
                }
            },
        )
    }

    if (disconnectConfirmPeerId != null) {
        val targetPeerId = disconnectConfirmPeerId!!
        AlertDialog(
            onDismissRequest = { disconnectConfirmPeerId = null },
            title = { Text(bs.disconnectConfirmTitle) },
            text = { Text(bs.disconnectConfirmBody) },
            confirmButton = {
                Button(
                    onClick = {
                        disconnectConfirmPeerId = null
                        viewModel.disconnectPeer(targetPeerId)
                    },
                ) {
                    Text(bs.disconnectTargetBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { disconnectConfirmPeerId = null }) {
                    Text(strings.common.cancel)
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                    }
                },
                title = { Text(bs.title) },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 820.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                PrimaryTabRow(selectedTabIndex = activeTab) {
                    Tab(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        text = { Text(bs.tabBackup) },
                        icon = { Icon(Icons.Filled.SaveAlt, contentDescription = null) },
                    )
                    Tab(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        text = { Text(bs.tabSync) },
                        icon = { Icon(Icons.Filled.CloudSync, contentDescription = null) },
                    )
                }

                // Inline feedback banners (non-intrusive, explicit dismiss)
                state.errorMessage?.let { err ->
                    FeedbackBanner(
                        message = err,
                        isError = true,
                        dismissLabel = strings.common.close,
                        onDismiss = viewModel::clearMessages,
                    )
                }
                state.statusMessage?.let { msg ->
                    FeedbackBanner(
                        message = msg,
                        isError = false,
                        dismissLabel = strings.common.close,
                        onDismiss = viewModel::clearMessages,
                    )
                }

                if (activeTab == 0) {
                    BackupWorkspaceTabContent(
                        bs = bs,
                        state = state,
                        onIncludePdfsChange = viewModel::setIncludePdfs,
                        onEncryptChange = viewModel::setEncryptArchive,
                        onExportPasswordChange = viewModel::setExportPassword,
                        onExportPasswordConfirmChange = viewModel::setExportPasswordConfirm,
                        onExportClick = {
                            exportLauncher.launch(viewModel.suggestedArchiveFileName())
                        },
                        onPolicyChange = viewModel::setConflictPolicy,
                        onSelectArchiveClick = {
                            openArchiveLauncher.launch(arrayOf("*/*"))
                        },
                        onRestorePasswordChange = viewModel::setRestorePassword,
                        onUnlockDryRunClick = viewModel::runDryRunInspection,
                        onExecuteRestoreClick = {
                            if (state.conflictPolicy == WorkspaceConflictPolicy.REPLACE_ALL) {
                                confirmReplaceAllDialog = true
                            } else {
                                viewModel.executeRestore()
                            }
                        },
                    )
                } else {
                    ByosSyncTabContent(
                        bs = bs,
                        locale = strings.locale,
                        state = state,
                        peers = peers,
                        unsyncedCount = unsyncedCount,
                        periodicEnabled = prefs.byosSyncEnabled,
                        periodicIntervalHours = prefs.byosPeriodicIntervalHours,
                        wifiOnly = prefs.byosWifiOnly,
                        recentRuns = recentRuns,
                        recentConflicts = recentConflicts,
                        onSelectBackend = viewModel::setSelectedBackendTab,
                        onChooseSafFolder = { safFolderLauncher.launch(null) },
                        onWebDavUrlChange = viewModel::setWebDavUrl,
                        onWebDavUsernameChange = viewModel::setWebDavUsername,
                        onWebDavPasswordChange = viewModel::setWebDavPassword,
                        onVerifySaveWebDav = viewModel::verifyAndSaveWebDav,
                        onDisconnectPeer = { peerId -> disconnectConfirmPeerId = peerId },
                        onSyncNow = viewModel::syncNow,
                        onPeriodicEnabledChange = viewModel::setPeriodicSyncEnabled,
                        onIntervalHoursChange = viewModel::setPeriodicIntervalHours,
                        onWifiOnlyChange = viewModel::setWifiOnly,
                        onClearLog = viewModel::clearSyncLogs,
                    )
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ContainedSectionCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun FeedbackBanner(
    message: String,
    isError: Boolean,
    dismissLabel: String,
    onDismiss: () -> Unit,
) {
    val container = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val onContainer = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = container,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = onContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(dismissLabel, color = onContainer)
            }
        }
    }
}

@Composable
private fun BackupWorkspaceTabContent(
    bs: BackupSyncStrings,
    state: BackupAndSyncFormState,
    onIncludePdfsChange: (Boolean) -> Unit,
    onEncryptChange: (Boolean) -> Unit,
    onExportPasswordChange: (String) -> Unit,
    onExportPasswordConfirmChange: (String) -> Unit,
    onExportClick: () -> Unit,
    onPolicyChange: (WorkspaceConflictPolicy) -> Unit,
    onSelectArchiveClick: () -> Unit,
    onRestorePasswordChange: (String) -> Unit,
    onUnlockDryRunClick: () -> Unit,
    onExecuteRestoreClick: () -> Unit,
) {
    var showExportPwd by rememberSaveable { mutableStateOf(false) }
    var showRestorePwd by rememberSaveable { mutableStateOf(false) }

    // Card 1: Create Backup
    ContainedSectionCard {
        Text(bs.exportCardTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(bs.exportCardSubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(bs.includePdfsTitle, style = MaterialTheme.typography.bodyLarge)
                Text(bs.includePdfsSubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = state.includePdfs, onCheckedChange = onIncludePdfsChange)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(bs.encryptArchiveTitle, style = MaterialTheme.typography.bodyLarge)
                Text(bs.encryptArchiveSubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = state.encryptArchive, onCheckedChange = onEncryptChange)
        }

        if (state.encryptArchive) {
            val transformation = if (showExportPwd) VisualTransformation.None else PasswordVisualTransformation()
            OutlinedTextField(
                value = state.exportPassword,
                onValueChange = onExportPasswordChange,
                label = { Text(bs.passwordLabel) },
                singleLine = true,
                visualTransformation = transformation,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showExportPwd = !showExportPwd }) {
                        Icon(
                            imageVector = if (showExportPwd) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showExportPwd) bs.hidePasswordDesc else bs.showPasswordDesc,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.exportPasswordConfirm,
                onValueChange = onExportPasswordConfirmChange,
                label = { Text(bs.confirmPasswordLabel) },
                singleLine = true,
                visualTransformation = transformation,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Filled.VerifiedUser,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                bs.zeroSecretsNotice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (state.isExporting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(bs.exportingLabel, style = MaterialTheme.typography.labelMedium)
        }

        Button(
            onClick = onExportClick,
            enabled = !state.isExporting && !state.isRestoring,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.SaveAlt, contentDescription = null)
            Spacer(Modifier.padding(horizontal = 4.dp))
            Text(bs.exportBtn)
        }
    }

    // Card 2: Inspect (Dry-Run) & Restore
    ContainedSectionCard {
        Text(bs.restoreCardTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(bs.restoreCardSubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Text(bs.conflictPolicyLabel, style = MaterialTheme.typography.labelLarge)
        Column(modifier = Modifier.selectableGroup()) {
            val options = listOf(
                Triple(WorkspaceConflictPolicy.MERGE_NEWEST, bs.policyMergeNewest, bs.policyMergeNewestDesc),
                Triple(WorkspaceConflictPolicy.SKIP_EXISTING, bs.policySkipExisting, bs.policySkipExistingDesc),
                Triple(WorkspaceConflictPolicy.REPLACE_ALL, bs.policyReplaceAll, bs.policyReplaceAllDesc),
            )
            options.forEach { (policy, label, desc) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = state.conflictPolicy == policy,
                            role = Role.RadioButton,
                            onClick = { onPolicyChange(policy) },
                        )
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = state.conflictPolicy == policy, onClick = null)
                    Column(modifier = Modifier.padding(start = 8.dp)) {
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                        Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onSelectArchiveClick,
            enabled = !state.isInspecting && !state.isRestoring,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.FolderOpen, contentDescription = null)
            Spacer(Modifier.padding(horizontal = 4.dp))
            Text(bs.selectArchiveBtn)
        }

        state.selectedArchiveName?.let { fileName ->
            Text(
                text = fileName,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (state.archiveRequiresPassword && state.dryRunReport == null) {
            HorizontalDivider()
            Text(bs.archivePasswordPromptTitle, style = MaterialTheme.typography.titleSmall)
            Text(bs.archivePasswordPromptBody, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = state.restorePassword,
                onValueChange = onRestorePasswordChange,
                label = { Text(bs.passwordLabel) },
                singleLine = true,
                visualTransformation = if (showRestorePwd) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showRestorePwd = !showRestorePwd }) {
                        Icon(
                            imageVector = if (showRestorePwd) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showRestorePwd) bs.hidePasswordDesc else bs.showPasswordDesc,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = onUnlockDryRunClick,
                enabled = state.restorePassword.isNotEmpty() && !state.isInspecting,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(bs.unlockDryRunBtn)
            }
        }

        if (state.isInspecting || state.isRestoring) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        state.dryRunReport?.let { report ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = bs.dryRunCardTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (report.encrypted) bs.dryRunEncryptedBadge else bs.dryRunUnencryptedBadge,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = if (report.valid) bs.dryRunValidBadge else bs.dryRunInvalidBadge,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (report.valid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    val c = report.counts
                    Text(
                        bs.dryRunSummaryLine(c.documents, c.annotations, c.inkStrokes, c.studyCards, c.reviewEvents),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        bs.dryRunImpactLine(report.wouldInsertCount, report.wouldUpdateCount, report.wouldSkipCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (report.wouldReplaceExistingCount > 0) {
                        Text(
                            bs.dryRunReplaceWarning(report.wouldReplaceExistingCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    report.warnings.forEach { warn ->
                        Text(
                            text = "• $warn",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (report.valid) {
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onExecuteRestoreClick,
                            enabled = !state.isRestoring,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Filled.Restore, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text(bs.executeRestoreBtn)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByosSyncTabContent(
    bs: BackupSyncStrings,
    locale: java.util.Locale,
    state: BackupAndSyncFormState,
    peers: List<SyncPeerStateEntity>,
    unsyncedCount: Int,
    periodicEnabled: Boolean,
    periodicIntervalHours: Int,
    wifiOnly: Boolean,
    recentRuns: List<SyncRunSummary>,
    recentConflicts: List<SyncConflictEvent>,
    onSelectBackend: (SyncBackendType) -> Unit,
    onChooseSafFolder: () -> Unit,
    onWebDavUrlChange: (String) -> Unit,
    onWebDavUsernameChange: (String) -> Unit,
    onWebDavPasswordChange: (String) -> Unit,
    onVerifySaveWebDav: () -> Unit,
    onDisconnectPeer: (String) -> Unit,
    onSyncNow: () -> Unit,
    onPeriodicEnabledChange: (Boolean) -> Unit,
    onIntervalHoursChange: (Int) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onClearLog: () -> Unit,
) {
    var showWebDavPwd by rememberSaveable { mutableStateOf(false) }
    val dateFormatter = remember(locale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
    }

    // Card 1: Configure Sync Destination
    ContainedSectionCard {
        Text(bs.syncTargetCardTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(bs.syncTargetCardSubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = state.selectedBackendTab == SyncBackendType.SAF_FOLDER,
                onClick = { onSelectBackend(SyncBackendType.SAF_FOLDER) },
                label = { Text(bs.backendSafFolder) },
            )
            FilterChip(
                selected = state.selectedBackendTab == SyncBackendType.WEBDAV_HTTPS,
                onClick = { onSelectBackend(SyncBackendType.WEBDAV_HTTPS) },
                label = { Text(bs.backendWebDav) },
            )
        }

        if (state.selectedBackendTab == SyncBackendType.SAF_FOLDER) {
            OutlinedButton(
                onClick = onChooseSafFolder,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(bs.chooseSafFolderBtn)
            }
        } else {
            OutlinedTextField(
                value = state.webDavUrl,
                onValueChange = onWebDavUrlChange,
                label = { Text(bs.webDavUrlLabel) },
                placeholder = { Text(bs.webDavUrlPlaceholder) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.webDavUsername,
                onValueChange = onWebDavUsernameChange,
                label = { Text(bs.webDavUsernameLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.webDavPassword,
                onValueChange = onWebDavPasswordChange,
                label = { Text(bs.webDavPasswordLabel) },
                singleLine = true,
                visualTransformation = if (showWebDavPwd) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showWebDavPwd = !showWebDavPwd }) {
                        Icon(
                            imageVector = if (showWebDavPwd) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showWebDavPwd) bs.hidePasswordDesc else bs.showPasswordDesc,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                bs.webDavHttpsNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.isVerifyingWebDav) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Button(
                onClick = onVerifySaveWebDav,
                enabled = !state.isVerifyingWebDav && state.webDavUrl.isNotBlank() && state.webDavUsername.isNotBlank() && state.webDavPassword.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(bs.verifyAndSaveWebDavBtn)
            }
        }

        if (peers.isNotEmpty()) {
            HorizontalDivider()
            peers.forEach { peer ->
                val statusLabel = when (peer.status) {
                    "OK" -> bs.syncStatusOk
                    "SYNCING" -> bs.syncStatusSyncing
                    "ERROR" -> bs.syncStatusError
                    else -> bs.syncStatusIdle
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (peer.backendType == SyncBackendType.SAF_FOLDER.name) bs.backendSafFolder else bs.backendWebDav,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (peer.backendType == SyncBackendType.SAF_FOLDER.name) {
                                        bs.activeSafFolderLabel(peer.endpointUri)
                                    } else {
                                        peer.endpointUri
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { onDisconnectPeer(peer.peerId) }) {
                                Text(bs.disconnectTargetBtn)
                            }
                        }
                        val lastSyncText = if (peer.lastSyncedAt > 0L) {
                            bs.lastSyncedAt(dateFormatter.format(Date(peer.lastSyncedAt)))
                        } else {
                            bs.lastSyncedNever
                        }
                        Text(
                            text = "$statusLabel · $lastSyncText",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (peer.status == "ERROR") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                        peer.lastError?.let { err ->
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    // Card 2: Sync Now & Periodic Schedule
    ContainedSectionCard {
        Text(bs.syncControlsCardTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(bs.pendingLocalChanges(unsyncedCount), style = MaterialTheme.typography.bodyMedium)

        if (state.isSyncingNow) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Button(
            onClick = onSyncNow,
            enabled = !state.isSyncingNow && peers.isNotEmpty(),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.Sync, contentDescription = null)
            Spacer(Modifier.padding(horizontal = 4.dp))
            Text(bs.syncNowBtn)
        }

        HorizontalDivider()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(bs.periodicSyncTitle, style = MaterialTheme.typography.bodyLarge)
                Text(bs.periodicSyncSubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = periodicEnabled, onCheckedChange = onPeriodicEnabledChange)
        }

        if (periodicEnabled) {
            Text(bs.periodicIntervalLabel, style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(1, 6, 12, 24).forEach { hours ->
                    FilterChip(
                        selected = periodicIntervalHours == hours,
                        onClick = { onIntervalHoursChange(hours) },
                        label = { Text(bs.intervalHoursChip(hours)) },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(bs.wifiOnlyTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(bs.wifiOnlySubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = wifiOnly, onCheckedChange = onWifiOnlyChange)
            }
        }
    }

    // Card 3: Sync & Conflict Diagnostic Log
    ContainedSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                bs.logCardTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (recentRuns.isNotEmpty() || recentConflicts.isNotEmpty()) {
                TextButton(onClick = onClearLog) {
                    Text(bs.clearLogBtn)
                }
            }
        }

        if (recentRuns.isEmpty() && recentConflicts.isEmpty()) {
            Text(
                bs.logEmptyState,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            recentRuns.take(5).forEach { run ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = dateFormatter.format(Date(run.completedAtMillis)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = bs.runSummaryLine(
                            run.pushedDeltas,
                            run.pulledDeltas,
                            run.appliedRemoteChanges,
                            run.replayedFsrsCards,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (recentConflicts.isNotEmpty()) {
                HorizontalDivider()
                recentConflicts.take(10).forEach { ev ->
                    val decisionText = when (ev.decision) {
                        SyncConflictDecision.REMOTE_APPLIED -> bs.conflictRemoteApplied
                        SyncConflictDecision.LOCAL_KEPT_NEWER_HLC -> bs.conflictLocalKept
                        SyncConflictDecision.FSRS_IDEMPOTENT_REPLAY -> bs.conflictFsrsReplayed
                    }
                    Text(
                        text = "${ev.entityType} (${ev.entityId.take(12)}) · $decisionText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
