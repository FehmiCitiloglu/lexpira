package com.lexpira.feature.annotate.text

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.Comment
import com.lexpira.core.annotation.model.CommentStatus
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.HighlightSemantic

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
) {
    var moreOpen by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val wordCount = remember(selectedText) {
        selectedText.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 6.dp,
        tonalElevation = 4.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            if (onExpandNextWord != null || onSelectSentence != null || onSelectParagraph != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    if (wordCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "$wordCount kelime",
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
                        ) { Text("+Kelime", style = MaterialTheme.typography.labelMedium) }
                    }
                    if (onSelectSentence != null) {
                        TextButton(
                            onClick = onSelectSentence,
                            enabled = !isExpandingSelection,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) { Text("Cümle", style = MaterialTheme.typography.labelMedium) }
                    }
                    if (onSelectParagraph != null) {
                        TextButton(
                            onClick = onSelectParagraph,
                            enabled = !isExpandingSelection,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) { Text("Paragraf", style = MaterialTheme.typography.labelMedium) }
                    }
                    VerticalDivider(modifier = Modifier.height(20.dp).padding(horizontal = 2.dp))
                    TextButton(
                        onClick = onCopy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy selected text")
                        Spacer(Modifier.width(4.dp))
                        Text("Kopyala", style = MaterialTheme.typography.labelMedium)
                    }
                    if (selectedText.isNotBlank()) {
                        IconButton(
                            onClick = {
                                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, selectedText)
                                }
                                runCatching {
                                    context.startActivity(android.content.Intent.createChooser(shareIntent, "Metni paylaş"))
                                }
                            },
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Share selected text")
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss annotation toolbar")
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                if (onDictionary != null) {
                    AssistChip(
                        onClick = onDictionary,
                        label = { Text("Sözlük", style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = { Icon(Icons.Default.Translate, contentDescription = "Look up selection in dictionary") },
                    )
                }
                TextButton(
                    onClick = onExplain,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) { Text("AI Bağlam") }
                if (onLocalSummary != null) {
                    TextButton(
                        onClick = onLocalSummary,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text("Özet") }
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
                                    android.content.Intent.createChooser(intent, "Galaxy AI / Çeviri / Sistem"),
                                )
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text("Galaxy AI") }
                }
                if (onRemoveMarks != null && overlappingMarksCount > 0) {
                    AssistChip(
                        onClick = onRemoveMarks,
                        label = {
                            Text(
                                if (overlappingMarksCount > 1) {
                                    "Rengi Kaldır ($overlappingMarksCount)"
                                } else {
                                    "Rengi Kaldır"
                                },
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Remove highlight color",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                    )
                }
                if (isStudyMode) {
                    HighlightSemantic.entries.take(5).forEach { semantic ->
                        AssistChip(
                            onClick = { onHighlight(semantic) },
                            label = { Text(semantic.defaultLabel, style = MaterialTheme.typography.labelMedium) },
                            leadingIcon = {
                                androidx.compose.foundation.layout.Box(
                                    Modifier
                                        .width(14.dp)
                                        .height(14.dp)
                                        .background(
                                            Color(semantic.defaultArgb.toInt()),
                                            RoundedCornerShape(4.dp),
                                        )
                                )
                            },
                        )
                    }
                    TextButton(
                        onClick = onUnderline,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text("Alt Çizgi") }
                    TextButton(
                        onClick = onStrikethrough,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) { Text("Üstü Çiz") }
                    IconButton(onClick = onAddNote) {
                        Icon(Icons.Default.Add, contentDescription = "Add comment to selection")
                    }
                    IconButton(onClick = onAddTag) {
                        Icon(Icons.Default.Label, contentDescription = "Add tag to selection")
                    }
                    IconButton(onClick = { moreOpen = true }) {
                        Icon(Icons.Default.MoreHoriz, contentDescription = "More annotation actions")
                    }
                }
                if (onExpandNextWord == null && onSelectSentence == null && onSelectParagraph == null) {
                    IconButton(onClick = onCopy) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy selected text")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss annotation toolbar")
                    }
                }
                if (isStudyMode) {
                    DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                        if (onLocalSummary != null) DropdownMenuItem(
                            text = { Text("Summarize on device…") },
                            onClick = { moreOpen = false; onLocalSummary() },
                        )
                        if (onMarginNote != null) DropdownMenuItem(
                            text = { Text("Add margin note") },
                            onClick = { moreOpen = false; onMarginNote() },
                        )
                        DropdownMenuItem(
                            text = { Text("Underline") },
                            onClick = { moreOpen = false; onUnderline() },
                        )
                        DropdownMenuItem(
                            text = { Text("Strikethrough") },
                            onClick = { moreOpen = false; onStrikethrough() },
                        )
                        DropdownMenuItem(
                            text = { Text("Create research note") },
                            onClick = { moreOpen = false; onResearchNote() },
                        )
                        DropdownMenuItem(
                            text = { Text("Explain with EVREN") },
                            onClick = { moreOpen = false; onExplain() },
                        )
                    }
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
    var body by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text("Comment on passage", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            QuoteBlock(quote = selectedQuote)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = body,
                onValueChange = { if (it.length <= 20_000) body = it },
                modifier = Modifier.fillMaxWidth().height(140.dp),
                placeholder = { Text("Write your comment…") },
                supportingText = { Text("${body.length} / 20000") },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                FilledTonalButton(
                    onClick = { onSave(body) },
                    enabled = body.isNotBlank(),
                ) {
                    Icon(Icons.Default.Send, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Save comment")
                }
            }
            Spacer(Modifier.height(24.dp))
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
    var replyBody by remember { mutableStateOf("") }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Comment thread", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onCopyQuote) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy source quote")
                }
                IconButton(onClick = onNavigateToSource) {
                    Icon(Icons.Default.Edit, contentDescription = "Navigate to source passage")
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close comment thread")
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
                    placeholder = { Text("Reply…") },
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
                    Icon(Icons.Default.Send, contentDescription = "Send reply")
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
                    "Comment deleted",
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
                    TextButton(onClick = { onEdit(editBody); editing = false }) { Text("Save") }
                    TextButton(onClick = { editBody = comment.body; editing = false }) { Text("Cancel") }
                }
            } else {
                Text(comment.body, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (comment.status == CommentStatus.ACTIVE) {
            IconButton(onClick = { editing = true }) {
                Icon(Icons.Default.Edit, contentDescription = "Edit comment")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete comment")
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
