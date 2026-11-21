package com.lexpira.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lexpira.core.common.i18n.SupportedLanguage
import com.lexpira.core.common.i18n.SupportedLanguages
import com.lexpira.core.common.preferences.AppLanguage
import java.util.Locale

/**
 * Compact interactive pill showing a selected language (or "Auto") with a subtle dropdown affordance.
 */
@Composable
fun LanguageSelectorPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = Icons.Default.Language,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            },
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = if (highlighted) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

/**
 * Searchable Material 3 language selector sheet supporting curated global/academic
 * languages, quick-access presets, optional automatic/source-matching mode, and
 * custom BCP-47 tags.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageSelectorSheet(
    title: String,
    selectedCode: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    allowAuto: Boolean = true,
    autoOptionTitle: String? = null,
    autoOptionSubtitle: String? = null,
    quickLanguageCodes: List<String> = listOf("tr", "en", "de", "fr", "es", "it", "ru", "ar"),
    appLanguage: AppLanguage = AppLanguage.SYSTEM,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        LanguagePickerContent(
            title = title,
            selectedCode = selectedCode,
            onSelect = onSelect,
            onDismiss = onDismiss,
            subtitle = subtitle,
            allowAuto = allowAuto,
            autoOptionTitle = autoOptionTitle,
            autoOptionSubtitle = autoOptionSubtitle,
            quickLanguageCodes = quickLanguageCodes,
            appLanguage = appLanguage,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
        )
    }
}

/**
 * Dialog-hosted variant of [LanguageSelectorSheet] ideal for stacking above an already
 * open ModalBottomSheet (such as DictionarySheet) or floating card overlays.
 */
@Composable
fun LanguageSelectorDialog(
    title: String,
    selectedCode: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    allowAuto: Boolean = true,
    autoOptionTitle: String? = null,
    autoOptionSubtitle: String? = null,
    quickLanguageCodes: List<String> = listOf("tr", "en", "de", "fr", "es", "it", "ru", "ar"),
    appLanguage: AppLanguage = AppLanguage.SYSTEM,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .padding(horizontal = 20.dp, vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 8.dp,
            shadowElevation = 16.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        ) {
            LanguagePickerContent(
                title = title,
                selectedCode = selectedCode,
                onSelect = onSelect,
                onDismiss = onDismiss,
                subtitle = subtitle,
                allowAuto = allowAuto,
                autoOptionTitle = autoOptionTitle,
                autoOptionSubtitle = autoOptionSubtitle,
                quickLanguageCodes = quickLanguageCodes,
                appLanguage = appLanguage,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguagePickerContent(
    title: String,
    selectedCode: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String?,
    allowAuto: Boolean,
    autoOptionTitle: String?,
    autoOptionSubtitle: String?,
    quickLanguageCodes: List<String>,
    appLanguage: AppLanguage,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    var searchQuery by remember { mutableStateOf("") }
    var customCode by remember { mutableStateOf("") }

    val normalizedSelected = remember(selectedCode) {
        SupportedLanguages.normalizeTag(selectedCode)?.substringBefore('-')
            ?: selectedCode?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() && it != "auto" }
    }
    val filteredLanguages = remember(searchQuery) { SupportedLanguages.search(searchQuery) }
    val quickPresets = remember(quickLanguageCodes) {
        quickLanguageCodes.mapNotNull { SupportedLanguages.find(it) }.distinctBy { it.code }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title.ifBlank { strings.reader.languagePickerTitle },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close)
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(strings.reader.languagePickerSearchHint) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = strings.common.close,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (allowAuto && searchQuery.isBlank()) {
                val isAutoSelected = normalizedSelected == null
                Surface(
                    onClick = {
                        onSelect(null)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isAutoSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        width = if (isAutoSelected) 1.5.dp else 1.dp,
                        color = if (isAutoSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier
                                    .padding(6.dp)
                                    .size(16.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = autoOptionTitle ?: strings.aiSettings.responseLanguageAuto,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = autoOptionSubtitle ?: strings.reader.languagePickerAutoSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isAutoSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            if (searchQuery.isBlank() && quickPresets.isNotEmpty()) {
                Text(
                    text = strings.reader.languagePickerPinnedTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    quickPresets.forEach { lang ->
                        val selected = normalizedSelected == lang.code
                        FilterChip(
                            selected = selected,
                            onClick = {
                                onSelect(lang.code)
                                onDismiss()
                            },
                            label = {
                                Text("${lang.badgeCode()} · ${lang.nativeName}")
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
            }

            Text(
                text = strings.reader.languagePickerAllTitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 310.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (filteredLanguages.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.reader.languagePickerEmpty,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(filteredLanguages, key = { it.code }) { lang ->
                        LanguagePickerRow(
                            language = lang,
                            selected = normalizedSelected == lang.code,
                            appLanguage = appLanguage,
                            onClick = {
                                onSelect(lang.code)
                                onDismiss()
                            },
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = customCode,
                    onValueChange = { customCode = it },
                    label = { Text(strings.reader.languagePickerCustomLabel) },
                    placeholder = { Text("de, fr, grc, pt-BR") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        val norm = SupportedLanguages.normalizeTag(customCode)
                            ?: customCode.trim().lowercase(Locale.ROOT).takeIf { it.length in 2..12 }
                        if (norm != null) {
                            onSelect(norm)
                            onDismiss()
                        }
                    },
                    enabled = customCode.trim().length >= 2,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Text(strings.reader.languagePickerCustomApply)
                }
            }
        }
}

@Composable
private fun LanguagePickerRow(
    language: SupportedLanguage,
    selected: Boolean,
    appLanguage: AppLanguage,
    onClick: () -> Unit,
) {
    val localized = language.localizedName(appLanguage)
    val showSecondary = !localized.equals(language.nativeName, ignoreCase = true)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = language.badgeCode(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = language.nativeName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showSecondary) {
                    Text(
                        text = localized,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
