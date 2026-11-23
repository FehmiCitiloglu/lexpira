package com.lexpira.feature.annotate.text

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Subject
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.Comment
import com.lexpira.core.annotation.model.CommentStatus
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.designsystem.LocalAppStrings

/** Curated custom accent swatches for highlights, underlines, and strikethroughs. */
val CustomTextMarkColors: List<Long> = listOf(
    0xFFFF6B6BL, // Coral Red
    0xFF26A69AL, // Academic Teal
    0xFF5C6BC0L, // Indigo
    0xFFFFB74DL, // Warm Amber
    0xFFEC407AL, // Rose Magenta
    0xFF66BB6AL, // Sage Green
    0xFF455A64L, // Charcoal Slate
)

/**
 * Contextual annotation toolbar (Phase 3 §10). Appears after a VALID text selection;
 * shows only actions that are implemented and applicable. It is a compact floating
 * card the caller positions near the selection (never over it when avoidable), and it
 * never intercepts ink gestures — it is plain Compose UI shown while the selection is
 * active. Accessibility labels on every action; touch targets >= 48dp.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ContextualAnnotationToolbar(
    onHighlight: (HighlightSemantic) -> Unit,
    onAddNote: () -> Unit,
    onCopy: () -> Unit,
    onAddTag: () -> Unit,
    onUnderline: () -> Unit,
    onStrikethrough: () -> Unit,
    onResearchNote: () -> Unit,
    onExplain: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onDictionary: (() -> Unit)? = null,
    onLocalSummary: (() -> Unit)? = null,
    selectedText: String = "",
    onMarginNote: (() -> Unit)? = null,
    isStudyMode: Boolean = true,
    isExpandingSelection: Boolean = false,
    onExpandNextWord: (() -> Unit)? = null,
    onSelectSentence: (() -> Unit)? = null,
    onSelectParagraph: (() -> Unit)? = null,
    overlappingMarksCount: Int = 0,
    onRemoveMarks: (() -> Unit)? = null,
    aiProviderName: String? = null,
    onTranslate: (() -> Unit)? = null,
    onHighlightCustom: ((Long) -> Unit)? = null,
    onUnderlineWithColor: ((Long) -> Unit)? = null,
    onStrikethroughWithColor: ((Long) -> Unit)? = null,
    onReadAloud: (() -> Unit)? = null,
    onPeekReference: (() -> Unit)? = null,
    onAddToSideNote: (() -> Unit)? = null,
    onSendToMatrix: (() -> Unit)? = null,
    onCreateStudyCard: (() -> Unit)? = null,
) {
    var moreOpen by remember { mutableStateOf(false) }
    var customPaletteOpen by remember { mutableStateOf(false) }
    var selectedCustomColor by remember { mutableLongStateOf(CustomTextMarkColors.first()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val strings = LocalAppStrings.current
    val resolvedProvider = aiProviderName?.takeIf { it.isNotBlank() } ?: strings.aiSettings.builtInEvrenName
    val wordCount = remember(selectedText) {
        selectedText.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 8.dp,
        tonalElevation = 4.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            if (onExpandNextWord != null || onSelectSentence != null || onSelectParagraph != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    if (wordCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = strings.annotate.wordsCountLabel(wordCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (onExpandNextWord != null) {
                        TextButton(
                            onClick = onExpandNextWord,
                            enabled = !isExpandingSelection,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) { Text(strings.annotate.plusWord, style = MaterialTheme.typography.labelMedium) }
                    }
                    if (onSelectSentence != null) {
                        TextButton(
                            onClick = onSelectSentence,
                            enabled = !isExpandingSelection,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) { Text(strings.annotate.sentence, style = MaterialTheme.typography.labelMedium) }
                    }
                    if (onSelectParagraph != null) {
                        TextButton(
                            onClick = onSelectParagraph,
                            enabled = !isExpandingSelection,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) { Text(strings.annotate.paragraph, style = MaterialTheme.typography.labelMedium) }
                    }
                    VerticalDivider(
                        modifier = Modifier
                            .height(20.dp)
                            .padding(horizontal = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    TextButton(
                        onClick = onCopy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = strings.annotate.copySelectedDesc,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(strings.common.copy, style = MaterialTheme.typography.labelMedium)
                    }
                    if (selectedText.isNotBlank()) {
                        IconButton(onClick = {
                            val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, selectedText)
                            }
                            runCatching {
                                context.startActivity(android.content.Intent.createChooser(shareIntent, strings.annotate.shareTextTitle))
                            }
                        }) {
                            Icon(Icons.Default.Share, contentDescription = strings.annotate.shareSelectedDesc)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = strings.annotate.dismissToolbarDesc)
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 3.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                if (onTranslate != null) {
                    AssistChip(
                        onClick = onTranslate,
                        label = { Text(strings.annotate.translateChip, style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Translate,
                                contentDescription = strings.annotate.translateDesc,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                if (onDictionary != null) {
                    AssistChip(
                        onClick = onDictionary,
                        label = { Text(strings.annotate.dictionaryChip, style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.MenuBook,
                                contentDescription = strings.annotate.dictionaryDesc,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                AssistChip(
                    onClick = onExplain,
                    label = { Text(strings.annotate.aiContextChip, style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = strings.annotate.aiExplainDesc(resolvedProvider),
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
                if (onLocalSummary != null) {
                    AssistChip(
                        onClick = onLocalSummary,
                        label = { Text(strings.annotate.summaryChip, style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.Subject,
                                contentDescription = strings.annotate.summarizeDesc,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                if (onReadAloud != null) {
                    AssistChip(
                        onClick = onReadAloud,
                        label = { Text(strings.reader.nav.readAloudFromSelection, style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = strings.reader.nav.readAloudFromSelection,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                if (onPeekReference != null) {
                    AssistChip(
                        onClick = onPeekReference,
                        label = { Text(strings.reader.workspace.peekReferenceChip, style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.MenuBook,
                                contentDescription = strings.reader.workspace.peekReferenceChip,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                if (onAddToSideNote != null) {
                    AssistChip(
                        onClick = onAddToSideNote,
                        label = { Text(strings.reader.workspace.addQuoteToSideNoteChip, style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.NoteAdd,
                                contentDescription = strings.reader.workspace.addQuoteToSideNoteChip,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                if (onCreateStudyCard != null) {
                    AssistChip(
                        onClick = onCreateStudyCard,
                        label = { Text(strings.learning.ecosystem.createFsrsCardAction, style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.School,
                                contentDescription = strings.learning.ecosystem.createFsrsCardAction,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                if (selectedText.isNotBlank()) {
                    TextButton(
                        onClick = {
                            val intent = android.content.Intent(android.content.Intent.ACTION_PROCESS_TEXT).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_PROCESS_TEXT, selectedText)
                                putExtra(android.content.Intent.EXTRA_PROCESS_TEXT_READONLY, true)
                            }
                            runCatching {
                                context.startActivity(
                                    android.content.Intent.createChooser(intent, strings.annotate.galaxyAiChooserTitle),
                                )
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text(strings.annotate.galaxyAiChip, style = MaterialTheme.typography.labelMedium) }
                }
                if (onRemoveMarks != null && overlappingMarksCount > 0) {
                    AssistChip(
                        onClick = onRemoveMarks,
                        label = {
                            Text(
                                if (overlappingMarksCount > 1) {
                                    strings.annotate.removeColorCount(overlappingMarksCount)
                                } else {
                                    strings.annotate.removeColor
                                },
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = strings.annotate.removeHighlightColorDesc,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                if (isStudyMode) {
                    VerticalDivider(
                        modifier = Modifier
                            .height(22.dp)
                            .padding(horizontal = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    HighlightSemantic.entries.forEach { semantic ->
                        AssistChip(
                            onClick = {
                                if (semantic == HighlightSemantic.CUSTOM) {
                                    customPaletteOpen = !customPaletteOpen
                                } else {
                                    onHighlight(semantic)
                                }
                            },
                            label = {
                                Text(
                                    strings.highlightSemanticLabel(semantic.name, semantic.defaultLabel),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            leadingIcon = {
                                if (semantic == HighlightSemantic.CUSTOM) {
                                    Icon(
                                        Icons.Default.Palette,
                                        contentDescription = strings.reader.customColorLabel,
                                        tint = Color(selectedCustomColor.toInt()),
                                        modifier = Modifier.size(15.dp),
                                    )
                                } else {
                                    Box(
                                        Modifier
                                            .size(12.dp)
                                            .background(
                                                Color(semantic.defaultArgb.toInt()),
                                                CircleShape,
                                            )
                                            .border(
                                                width = 0.75.dp,
                                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                                shape = CircleShape,
                                            ),
                                    )
                                }
                            },
                        )
                    }
                    TextButton(
                        onClick = {
                            if (customPaletteOpen && onUnderlineWithColor != null) {
                                onUnderlineWithColor(selectedCustomColor)
                            } else {
                                onUnderline()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text(strings.annotate.underline, style = MaterialTheme.typography.labelMedium) }
                    TextButton(
                        onClick = {
                            if (customPaletteOpen && onStrikethroughWithColor != null) {
                                onStrikethroughWithColor(selectedCustomColor)
                            } else {
                                onStrikethrough()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text(strings.annotate.strikethrough, style = MaterialTheme.typography.labelMedium) }
                    IconButton(onClick = onAddNote) {
                        Icon(Icons.Default.AddComment, contentDescription = strings.annotate.addCommentDesc)
                    }
                    IconButton(onClick = onAddTag) {
                        Icon(Icons.AutoMirrored.Filled.Label, contentDescription = strings.annotate.addTagDesc)
                    }
                    Box {
                        IconButton(onClick = { moreOpen = true }) {
                            Icon(Icons.Default.MoreHoriz, contentDescription = strings.annotate.moreActionsDesc)
                        }
                        DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                            if (onMarginNote != null) {
                                DropdownMenuItem(
                                    text = { Text(strings.annotate.addMarginNote) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null) },
                                    onClick = { moreOpen = false; onMarginNote() },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(strings.annotate.createResearchNote) },
                                leadingIcon = { Icon(Icons.Default.BookmarkAdd, contentDescription = null) },
                                onClick = { moreOpen = false; onResearchNote() },
                            )
                            if (onSendToMatrix != null) {
                                DropdownMenuItem(
                                    text = { Text(strings.annotate.sendToMatrix) },
                                    leadingIcon = { Icon(Icons.Default.TableChart, contentDescription = null) },
                                    onClick = { moreOpen = false; onSendToMatrix() },
                                )
                            }
                            if (onCreateStudyCard != null) {
                                DropdownMenuItem(
                                    text = { Text(strings.learning.ecosystem.createFsrsCardAction) },
                                    leadingIcon = { Icon(Icons.Default.School, contentDescription = null) },
                                    onClick = { moreOpen = false; onCreateStudyCard() },
                                )
                            }
                        }
                    }
                }
                if (onExpandNextWord == null && onSelectSentence == null && onSelectParagraph == null) {
                    IconButton(onClick = onCopy) {
                        Icon(Icons.Default.ContentCopy, contentDescription = strings.annotate.copySelectedDesc)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = strings.annotate.dismissToolbarDesc)
                    }
                }
            }
            if (isStudyMode && customPaletteOpen) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 3.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 2.dp),
                ) {
                    CustomTextMarkColors.forEach { argb ->
                        val isSelected = argb == selectedCustomColor
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(argb.toInt()), CircleShape)
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape,
                                )
                                .clickable { selectedCustomColor = argb },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            if (onHighlightCustom != null) {
                                onHighlightCustom(selectedCustomColor)
                            } else {
                                onHighlight(HighlightSemantic.CUSTOM)
                            }
                            customPaletteOpen = false
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) { Text(strings.annotate.labelHighlight, style = MaterialTheme.typography.labelSmall) }
                    TextButton(
                        onClick = {
                            if (onUnderlineWithColor != null) onUnderlineWithColor(selectedCustomColor) else onUnderline()
                            customPaletteOpen = false
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text(strings.annotate.underline, style = MaterialTheme.typography.labelSmall) }
                    TextButton(
                        onClick = {
                            if (onStrikethroughWithColor != null) onStrikethroughWithColor(selectedCustomColor) else onStrikethrough()
                            customPaletteOpen = false
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text(strings.annotate.strikethrough, style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
    }
}

/**
 * Medium-style comment composer: shows the immutable selected passage above the note
 * field. Opened as a bottom sheet so it never permanently obstructs the passage.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CommentComposerSheet(
    selectedQuote: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var body by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(strings.annotate.commentOnPassageTitle, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            QuoteBlock(quote = selectedQuote)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = body,
                onValueChange = { if (it.length <= 20_000) body = it },
                modifier = Modifier.fillMaxWidth().height(140.dp),
                placeholder = { Text(strings.annotate.commentPlaceholder) },
                supportingText = { Text("${body.length} / 20000") },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
                FilledTonalButton(
                    onClick = { onSave(body) },
                    enabled = body.isNotBlank(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(strings.annotate.saveComment)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Quick margin-note composer attached directly to the active text selection. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MarginNoteComposerSheet(
    selectedQuote: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var body by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(strings.reader.marginNoteTitle, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            QuoteBlock(quote = selectedQuote)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = body,
                onValueChange = { if (it.length <= 20_000) body = it },
                modifier = Modifier.fillMaxWidth().height(130.dp),
                placeholder = { Text(strings.reader.marginNotePlaceholder) },
                supportingText = { Text("${body.length} / 20000") },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
                FilledTonalButton(
                    onClick = { onSave(body) },
                    enabled = body.isNotBlank(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(strings.reader.saveMarginNote)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Real quick tag picker for tagging a selected passage or existing annotation. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickTagPickerSheet(
    selectedQuote: String,
    tags: List<Tag>,
    attachedTagIds: Set<String>,
    onToggleTag: (Tag, Boolean) -> Unit,
    onCreateAndAttachTag: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var newTagName by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(strings.reader.quickTagPickerTitle, style = MaterialTheme.typography.titleMedium)
            if (selectedQuote.isNotBlank()) {
                QuoteBlock(quote = selectedQuote)
            }
            if (tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tags.forEach { tag ->
                        val isAttached = tag.id.value in attachedTagIds
                        FilterChip(
                            selected = isAttached,
                            onClick = { onToggleTag(tag, !isAttached) },
                            label = { Text(tag.name) },
                            leadingIcon = if (isAttached) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = newTagName,
                    onValueChange = { newTagName = it },
                    modifier = Modifier.weight(1f),
                    label = { Text(strings.reader.quickTagCreateHint) },
                    singleLine = true,
                )
                FilledTonalButton(
                    onClick = {
                        val trimmed = newTagName.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreateAndAttachTag(trimmed)
                            newTagName = ""
                        }
                    },
                    enabled = newTagName.isNotBlank(),
                ) {
                    Icon(Icons.Default.Add, contentDescription = strings.research.createTagDesc)
                }
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss) { Text(strings.common.done) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Immutable source quote rendering (blockquote style). */
@Composable
fun QuoteBlock(quote: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = quote,
            style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(12.dp),
        )
    }
}

/**
 * Comment thread viewer with local replies, edit/delete of own comments, copy-quote
 * and navigate-to-source actions. Parent-child structure is rendered as an indented
 * thread; deleted comments show a tombstone (data preserved).
 */
@Composable
fun CommentThreadCard(
    thread: CommentThread,
    onReply: (String) -> Unit,
    onEditComment: (id: String, beforeBody: String, afterBody: String) -> Unit,
    onDeleteComment: (id: String, bodyBefore: String) -> Unit,
    onCopyQuote: () -> Unit,
    onNavigateToSource: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    var replyBody by remember { mutableStateOf("") }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(strings.annotate.commentThreadTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onCopyQuote) {
                    Icon(Icons.Default.ContentCopy, contentDescription = strings.annotate.copySourceQuoteDesc)
                }
                IconButton(onClick = onNavigateToSource) {
                    Icon(Icons.Default.Edit, contentDescription = strings.annotate.navigateToSourceDesc)
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = strings.annotate.closeCommentThreadDesc)
                }
            }
            thread.comments.sortedBy { it.createdAt }.forEach { comment ->
                CommentRow(
                    comment = comment,
                    depth = comment.depthIn(thread),
                    onEdit = { after -> onEditComment(comment.id.value, comment.body, after) },
                    onDelete = { onDeleteComment(comment.id.value, comment.body) },
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = replyBody,
                    onValueChange = { replyBody = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(strings.annotate.replyPlaceholder) },
                    singleLine = true,
                )
                IconButton(
                    onClick = {
                        if (replyBody.isNotBlank()) {
                            onReply(replyBody)
                            replyBody = ""
                        }
                    },
                    enabled = replyBody.isNotBlank(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = strings.annotate.sendReplyDesc)
                }
            }
        }
    }
}

@Composable
private fun CommentRow(
    comment: Comment,
    depth: Int,
    onEdit: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var editing by remember { mutableStateOf(false) }
    var editBody by remember { mutableStateOf(comment.body) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = (depth * 16).dp, top = 4.dp, bottom = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            if (comment.status == CommentStatus.DELETED) {
                Text(
                    strings.annotate.commentDeletedPlaceholder,
                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.outline,
                )
            } else if (editing) {
                OutlinedTextField(
                    value = editBody,
                    onValueChange = { editBody = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row {
                    TextButton(onClick = { onEdit(editBody); editing = false }) { Text(strings.common.save) }
                    TextButton(onClick = { editBody = comment.body; editing = false }) { Text(strings.common.cancel) }
                }
            } else {
                Text(comment.body, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (comment.status == CommentStatus.ACTIVE) {
            IconButton(onClick = { editing = true }) {
                Icon(Icons.Default.Edit, contentDescription = strings.annotate.editCommentDesc)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = strings.annotate.deleteCommentDesc)
            }
        }
    }
}

/** Depth of a comment within its thread (root = 0), used for indentation. */
private fun Comment.depthIn(thread: CommentThread): Int {
    var depth = 0
    var current = this
    val byId = thread.comments.associateBy { it.id }
    while (current.parentCommentId != null && depth < 16) {
        current = byId[current.parentCommentId] ?: break
        depth++
    }
    return depth
}
