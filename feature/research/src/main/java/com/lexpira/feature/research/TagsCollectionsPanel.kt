package com.lexpira.feature.research

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.designsystem.LocalAppStrings

/** Fixed recolor palette for tags (matches the annotate module's swatches). */
internal val TAG_COLOR_PALETTE: List<Long> = listOf(
    0xFF1B2A4A, 0xFFB3261E, 0xFF1F6F43, 0xFF274C77,
    0xFF7A3E9D, 0xFF3A3A3A, 0xFFFFE066, 0xFFE8871E,
)

/**
 * Reusable tag + collection management panel used by both the research notebook
 * and the note editor.
 *
 * Tags: create (the repository dedups normalized names), rename, recolor from
 * [TAG_COLOR_PALETTE], delete behind a confirmation dialog, and attach/detach to
 * the current note via [onToggleTag] (chips show their attached state).
 * Collections: create, rename, delete (confirmed), add/remove the current note
 * via [onToggleCollection], and — when [onFilterByCollection] is provided —
 * filter the notebook to that collection's members.
 *
 * All icon buttons carry contentDescription and a 48dp touch target.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TagsCollectionsPanel(
    allTags: List<Tag>,
    attachedTagIds: Set<TagId>,
    allCollections: List<Collection>,
    memberCollectionIds: Set<CollectionId>,
    onCreateTag: (name: String, colorArgb: Long?) -> Unit,
    onToggleTag: (TagId) -> Unit,
    onRenameTag: (TagId, newName: String) -> Unit,
    onRecolorTag: (TagId, colorArgb: Long?) -> Unit,
    onDeleteTag: (TagId) -> Unit,
    onCreateCollection: (name: String) -> Unit,
    onToggleCollection: (CollectionId) -> Unit,
    onRenameCollection: (CollectionId, newName: String) -> Unit,
    onDeleteCollection: (CollectionId) -> Unit,
    modifier: Modifier = Modifier,
    onFilterByCollection: ((CollectionId) -> Unit)? = null,
) {
    val strings = LocalAppStrings.current
    var newTagName by remember { mutableStateOf("") }
    var newCollectionName by remember { mutableStateOf("") }
    var renameTagTarget by remember { mutableStateOf<Tag?>(null) }
    var recolorTagTarget by remember { mutableStateOf<Tag?>(null) }
    var deleteTagTarget by remember { mutableStateOf<Tag?>(null) }
    var renameCollectionTarget by remember { mutableStateOf<Collection?>(null) }
    var deleteCollectionTarget by remember { mutableStateOf<Collection?>(null) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(strings.research.tagsTitle, style = MaterialTheme.typography.titleSmall)

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (tag in allTags) {
                val attached = attachedTagIds.contains(tag.id)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = attached,
                        onClick = { onToggleTag(tag.id) },
                        label = { Text(tag.name) },
                    )
                    TagMenuButton(
                        tag = tag,
                        onRename = { renameTagTarget = tag },
                        onRecolor = { recolorTagTarget = tag },
                        onDelete = { deleteTagTarget = tag },
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newTagName,
                onValueChange = { newTagName = it },
                singleLine = true,
                label = { Text(strings.research.newTagLabel) },
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val name = newTagName.trim()
                    if (name.isNotEmpty()) {
                        onCreateTag(name, null)
                        newTagName = ""
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = strings.research.createTagDesc },
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
            }
        }

        Text(strings.research.collectionsTitle, style = MaterialTheme.typography.titleSmall)

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (collection in allCollections) {
                val member = memberCollectionIds.contains(collection.id)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = member,
                        onClick = { onToggleCollection(collection.id) },
                        label = { Text(collection.name) },
                    )
                    if (onFilterByCollection != null) {
                        IconButton(
                            onClick = { onFilterByCollection(collection.id) },
                            modifier = Modifier
                                .size(48.dp)
                                .semantics {
                                    contentDescription = strings.research.filterByCollectionDesc(collection.name)
                                },
                        ) {
                            Icon(Icons.Default.FilterList, contentDescription = null)
                        }
                    }
                    CollectionMenuButton(
                        collection = collection,
                        onRename = { renameCollectionTarget = collection },
                        onDelete = { deleteCollectionTarget = collection },
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newCollectionName,
                onValueChange = { newCollectionName = it },
                singleLine = true,
                label = { Text(strings.research.newCollectionLabel) },
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val name = newCollectionName.trim()
                    if (name.isNotEmpty()) {
                        onCreateCollection(name)
                        newCollectionName = ""
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = strings.research.createCollectionDesc },
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
            }
        }
    }

    renameTagTarget?.let { tag ->
        RenameDialog(
            title = strings.research.renameTagTitle,
            initial = tag.name,
            onConfirm = { newName ->
                onRenameTag(tag.id, newName)
                renameTagTarget = null
            },
            onDismiss = { renameTagTarget = null },
        )
    }

    recolorTagTarget?.let { tag ->
        RecolorDialog(
            title = strings.research.colorForTagTitle(tag.name),
            current = tag.colorArgb,
            onPick = { color ->
                onRecolorTag(tag.id, color)
                recolorTagTarget = null
            },
            onDismiss = { recolorTagTarget = null },
        )
    }

    deleteTagTarget?.let { tag ->
        ConfirmDialog(
            title = strings.research.deleteTagTitle(tag.name),
            text = strings.research.deleteTagText,
            onConfirm = {
                onDeleteTag(tag.id)
                deleteTagTarget = null
            },
            onDismiss = { deleteTagTarget = null },
        )
    }

    renameCollectionTarget?.let { collection ->
        RenameDialog(
            title = strings.research.renameCollectionTitle,
            initial = collection.name,
            onConfirm = { newName ->
                onRenameCollection(collection.id, newName)
                renameCollectionTarget = null
            },
            onDismiss = { renameCollectionTarget = null },
        )
    }

    deleteCollectionTarget?.let { collection ->
        ConfirmDialog(
            title = strings.research.deleteCollectionTitle(collection.name),
            text = strings.research.deleteCollectionText,
            onConfirm = {
                onDeleteCollection(collection.id)
                deleteCollectionTarget = null
            },
            onDismiss = { deleteCollectionTarget = null },
        )
    }
}

@Composable
private fun TagMenuButton(
    tag: Tag,
    onRename: () -> Unit,
    onRecolor: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier
                .size(48.dp)
                .semantics { contentDescription = strings.research.tagOptionsDesc(tag.name) },
        ) {
            Icon(Icons.Default.MoreVert, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(strings.research.renameAction) },
                onClick = {
                    expanded = false
                    onRename()
                },
            )
            DropdownMenuItem(
                text = { Text(strings.research.changeColorAction) },
                onClick = {
                    expanded = false
                    onRecolor()
                },
            )
            DropdownMenuItem(
                text = { Text(strings.common.delete) },
                onClick = {
                    expanded = false
                    onDelete()
                },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
            )
        }
    }
}

@Composable
private fun CollectionMenuButton(
    collection: Collection,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier
                .size(48.dp)
                .semantics { contentDescription = strings.research.collectionOptionsDesc(collection.name) },
        ) {
            Icon(Icons.Default.MoreVert, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(strings.research.renameAction) },
                onClick = {
                    expanded = false
                    onRename()
                },
            )
            DropdownMenuItem(
                text = { Text(strings.common.delete) },
                onClick = {
                    expanded = false
                    onDelete()
                },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
            )
        }
    }
}

@Composable
private fun RenameDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value.trim()) },
                enabled = value.trim().isNotEmpty(),
            ) { Text(strings.research.renameAction) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecolorDialog(
    title: String,
    current: Long?,
    onPick: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TAG_COLOR_PALETTE.forEach { argb ->
                    val selected = argb == current
                    OutlinedButton(
                        onClick = { onPick(argb) },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = strings.research.tagColorDesc(argb.toString(16)) },
                    ) {
                        Icon(
                            imageVector = if (selected) Icons.Default.Check else Icons.Default.Add,
                            contentDescription = null,
                            tint = Color(argb),
                        )
                    }
                }
                TextButton(onClick = { onPick(null) }) { Text(strings.research.noColorAction) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.done) }
        },
    )
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(strings.common.delete) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}