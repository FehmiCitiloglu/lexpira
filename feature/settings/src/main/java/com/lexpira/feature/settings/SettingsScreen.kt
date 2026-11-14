package com.lexpira.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

/**
 * Settings: reading appearance defaults, document storage, privacy controls and
 * the stylus diagnostics entry point. Every control changes real persisted state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenStylusDiagnostics: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenAbout: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.preferences.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Settings") },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .selectableGroup()
                .padding(horizontal = 20.dp),
        ) {
            SectionTitle("Reading appearance")
            androidx.compose.material3.TextButton(onClick = onOpenAbout) { Text("Privacy, AI disclosure & third-party licenses") }
            Text(
                "Default appearance for new documents. Documents can override it individually.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            SettingsViewModel.APPEARANCES.forEach { appearance ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = prefs.globalAppearanceId == appearance.id, role = Role.RadioButton,
                            onClick = { viewModel.setGlobalAppearance(appearance.id) })
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = prefs.globalAppearanceId == appearance.id,
                        onClick = null,
                    )
                    Text(appearance.displayName, style = MaterialTheme.typography.bodyLarge)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle("Documents")
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Copy imported PDFs into Lexpira storage", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Recommended: reading keeps working if the original file moves or its permission is revoked.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    modifier = Modifier.semantics { contentDescription = "Copy imported PDFs into Lexpira storage" },
                    checked = prefs.copyImportedDocuments,
                    onCheckedChange = viewModel::setCopyImportedDocuments,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle("Privacy")
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("S Pen hover word preview", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Shows the word under the stylus. Runs fully on-device — no network requests.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = prefs.hoverPreviewEnabled,
                    modifier = Modifier.semantics { contentDescription = "Show S Pen hover word previews" },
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
                    Text("AI provider & cloud processing", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Configure EVREN, credentials, models and what may be sent.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("Open", style = MaterialTheme.typography.labelLarge)
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            SectionTitle("Input devices")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStylusDiagnostics)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Stylus diagnostics", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Shows capabilities and events actually observed on this device.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("Open", style = MaterialTheme.typography.labelLarge)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}
