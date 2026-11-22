package com.lexpira.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.LocalAppStrings

/**
 * Settings: reading appearance defaults, document storage, privacy controls and
 * the stylus diagnostics entry point. Every control changes real persisted state.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenStylusDiagnostics: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenAbout: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsState()
    val strings = LocalAppStrings.current

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.common.back)
                    }
                },
                title = { Text(strings.settings.title) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            SectionTitle(strings.settings.languageSection)
            Text(strings.settings.languageTitle, style = MaterialTheme.typography.bodyLarge)
            Text(strings.settings.languageSubtitle, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppLanguage.entries.forEach { option ->
                    FilterChip(
                        selected = prefs.appLanguage == option,
                        onClick = { viewModel.setAppLanguage(option) },
                        label = { Text(strings.languageOptionLabel(option)) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.readingAppearanceSection)
            Text(
                strings.settings.readingAppearanceHint,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            Column(modifier = Modifier.selectableGroup()) {
                SettingsViewModel.APPEARANCES.forEach { appearance ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = prefs.globalAppearanceId == appearance.id,
                                role = Role.RadioButton,
                                onClick = { viewModel.setGlobalAppearance(appearance.id) },
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = prefs.globalAppearanceId == appearance.id,
                            onClick = null,
                        )
                        Text(
                            strings.appearanceName(appearance.id, appearance.displayName),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.documentsSection)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.copyImportedTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.settings.copyImportedSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    modifier = Modifier.semantics { contentDescription = strings.settings.copyImportedTitle },
                    checked = prefs.copyImportedDocuments,
                    onCheckedChange = viewModel::setCopyImportedDocuments,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.privacySection)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.hoverPreviewTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.settings.hoverPreviewSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = prefs.hoverPreviewEnabled,
                    modifier = Modifier.semantics { contentDescription = strings.settings.hoverPreviewDesc },
                    onCheckedChange = viewModel::setHoverPreviewEnabled,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAiSettings)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.aiProviderTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.settings.aiProviderSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(strings.common.open, style = MaterialTheme.typography.labelLarge)
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.inputDevicesSection)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStylusDiagnostics)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.settings.stylusDiagnosticsTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        strings.settings.stylusDiagnosticsSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(strings.common.open, style = MaterialTheme.typography.labelLarge)
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle(strings.settings.aboutSection)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAbout)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    strings.settings.privacyAiDisclosureBtn,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(strings.common.open, style = MaterialTheme.typography.labelLarge)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}
