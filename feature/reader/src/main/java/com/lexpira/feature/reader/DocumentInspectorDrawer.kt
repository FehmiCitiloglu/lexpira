package com.lexpira.feature.reader

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.document.DocumentBookmark
import com.lexpira.core.document.DocumentToc
import com.lexpira.core.document.TocEntry
import com.lexpira.core.document.TocSource

enum class InspectorTab {
    TOC,
    PAGES,
    BOOKMARKS,
    ANNOTATIONS,
}

data class PageBadges(
    val hasHighlight: Boolean = false,
    val hasNote: Boolean = false,
    val hasInk: Boolean = false,
    val hasBookmark: Boolean = false,
)

val BOOKMARK_COLORS: List<Int> = listOf(
    0xFFE53935.toInt(), // Crimson
    0xFF1E88E5.toInt(), // Academic Blue
    0xFF43A047.toInt(), // Emerald
    0xFFFB8C00.toInt(), // Amber
    0xFF8E24AA.toInt(), // Plum
    0xFF00897B.toInt(), // Teal
)

/**
 * 4-tab Document Inspector Panel (Contents / Pages / Bookmarks / Marks + Highlight Digest).
 * Renders as a pinnable 340dp side panel on wide tablets or a modal sheet overlay on compact windows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentInspectorDrawer(
    documentTitle: String,
    pageCount: Int,
    currentPageIndex: Int,
    selectedTab: InspectorTab,
    onSelectTab: (InspectorTab) -> Unit,
    toc: DocumentToc?,
    tocLoading: Boolean,
    bookmarks: List<DocumentBookmark>,
    annotations: List<Annotation>,
    pageBadges: Map<Int, PageBadges>,
    thumbnailLoader: suspend (Int) -> Bitmap?,
    isWideLayout: Boolean,
    isPinned: Boolean,
    onTogglePin: () -> Unit,
    onJumpToPage: (pageIndex: Int, offsetFraction: Float, reason: NavJumpReason) -> Unit,
    onAddBookmarkCurrentPage: () -> Unit,
    onUpdateBookmark: (bookmarkId: String, label: String, colorArgb: Int) -> Unit,
    onDeleteBookmark: (bookmarkId: String) -> Unit,
    onDigestCopied: () -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    var showHighlightDigest by remember { mutableStateOf(false) }
    var editingBookmark by remember { mutableStateOf<DocumentBookmark?>(null) }
    var selectedSemanticFilter by remember { mutableStateOf<HighlightSemantic?>(null) }

    val filteredAnnotations = remember(annotations, selectedSemanticFilter) {
        annotations
            .filter { it.deletedAt == null }
            .filter { ann ->
                if (selectedSemanticFilter == null) {
                    true
                } else {
                    val payload = ann.payload as? AnnotationPayload.TextMark
                    payload?.semantic == selectedSemanticFilter
                }
            }
            .sortedWith(
                compareBy<Annotation>(
                    { it.anchors.firstOrNull()?.startPageIndex ?: Int.MAX_VALUE },
                    { it.createdAt },
                ),
            )
    }

    Surface(
        modifier = modifier
            .width(340.dp)
            .fillMaxHeight()
            .semantics { testTag = "document_inspector_drawer" },
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = if (isWideLayout && isPinned) 2.dp else 8.dp,
        shadowElevation = if (isWideLayout && isPinned) 0.dp else 12.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.reader.nav.inspectorTitle,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isWideLayout) {
                    IconButton(onClick = onTogglePin, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Default.PushPin,
                            contentDescription = if (isPinned) strings.reader.nav.inspectorUnpinDesc else strings.reader.nav.inspectorPinDesc,
                            tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Close, contentDescription = strings.common.close, modifier = Modifier.size(18.dp))
                }
            }

            // 4 Tabs
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTab.ordinal,
                edgePadding = 8.dp,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Tab(
                    selected = selectedTab == InspectorTab.TOC,
                    onClick = { onSelectTab(InspectorTab.TOC) },
                    text = { Text(strings.reader.nav.inspectorTabToc, maxLines = 1) },
                    icon = { Icon(Icons.AutoMirrored.Filled.FormatListBulleted, null, Modifier.size(16.dp)) },
                )
                Tab(
                    selected = selectedTab == InspectorTab.PAGES,
                    onClick = { onSelectTab(InspectorTab.PAGES) },
                    text = { Text(strings.reader.nav.inspectorTabPages, maxLines = 1) },
                    icon = { Icon(Icons.Default.GridView, null, Modifier.size(16.dp)) },
                )
                Tab(
                    selected = selectedTab == InspectorTab.BOOKMARKS,
                    onClick = { onSelectTab(InspectorTab.BOOKMARKS) },
                    text = { Text(strings.reader.nav.inspectorTabBookmarks, maxLines = 1) },
                    icon = { Icon(Icons.Default.Bookmark, null, Modifier.size(16.dp)) },
                )
                Tab(
                    selected = selectedTab == InspectorTab.ANNOTATIONS,
                    onClick = { onSelectTab(InspectorTab.ANNOTATIONS) },
                    text = { Text(strings.reader.nav.inspectorTabAnnotations, maxLines = 1) },
                    icon = { Icon(Icons.Default.Highlight, null, Modifier.size(16.dp)) },
                )
            }

            HorizontalDivider()

            when (selectedTab) {
                InspectorTab.TOC -> TocInspectorTab(
                    toc = toc,
                    loading = tocLoading,
                    currentPageIndex = currentPageIndex,
                    onSelectEntry = { entry ->
                        onJumpToPage(entry.pageIndex, 0f, NavJumpReason.TOC)
                        if (!isWideLayout || !isPinned) onClose()
                    },
                )

                InspectorTab.PAGES -> PagesThumbnailTab(
                    pageCount = pageCount,
                    currentPageIndex = currentPageIndex,
                    pageBadges = pageBadges,
                    thumbnailLoader = thumbnailLoader,
                    onSelectPage = { page ->
                        onJumpToPage(page, 0f, NavJumpReason.EXPLICIT_JUMP)
                        if (!isWideLayout || !isPinned) onClose()
                    },
                )

                InspectorTab.BOOKMARKS -> BookmarksInspectorTab(
                    bookmarks = bookmarks,
                    onAddHere = onAddBookmarkCurrentPage,
                    onSelectBookmark = { bm ->
                        onJumpToPage(bm.pageIndex, bm.pageOffsetFraction, NavJumpReason.BOOKMARK)
                        if (!isWideLayout || !isPinned) onClose()
                    },
                    onEditBookmark = { editingBookmark = it },
                    onDeleteBookmark = onDeleteBookmark,
                )

                InspectorTab.ANNOTATIONS -> AnnotationsOutlineTab(
                    documentTitle = documentTitle,
                    annotations = filteredAnnotations,
                    selectedSemantic = selectedSemanticFilter,
                    onSelectSemantic = { selectedSemanticFilter = it },
                    onOpenDigest = { showHighlightDigest = true },
                    onDigestCopied = onDigestCopied,
                    onJumpToAnnotation = { ann ->
                        val page = ann.anchors.firstOrNull()?.startPageIndex ?: 0
                        onJumpToPage(page, 0f, NavJumpReason.EXPLICIT_JUMP)
                        if (!isWideLayout || !isPinned) onClose()
                    },
                )
            }
        }
    }

    editingBookmark?.let { bm ->
        BookmarkEditDialog(
            bookmark = bm,
            onSave = { label, color ->
                onUpdateBookmark(bm.bookmarkId, label, color)
                editingBookmark = null
            },
            onDismiss = { editingBookmark = null },
        )
    }

    if (showHighlightDigest) {
        HighlightDigestDialog(
            documentTitle = documentTitle,
            annotations = filteredAnnotations,
            onJumpToPage = { page ->
                showHighlightDigest = false
                onJumpToPage(page, 0f, NavJumpReason.EXPLICIT_JUMP)
                if (!isWideLayout || !isPinned) onClose()
            },
            onCopied = onDigestCopied,
            onDismiss = { showHighlightDigest = false },
        )
    }
}

@Composable
private fun TocInspectorTab(
    toc: DocumentToc?,
    loading: Boolean,
    currentPageIndex: Int,
    onSelectEntry: (TocEntry) -> Unit,
) {
    val strings = LocalAppStrings.current
    val collapsedIds = remember { mutableStateMapOf<String, Boolean>() }

    if (loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                Text(strings.reader.nav.tocLoading, style = MaterialTheme.typography.bodySmall)
            }
        }
        return
    }

    val entries = toc?.entries.orEmpty()
    if (entries.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = strings.reader.nav.tocEmptyHint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val activeId = remember(entries, currentPageIndex) {
        findActiveTocEntryId(entries, currentPageIndex)
    }
    val visibleRows = remember(entries, collapsedIds.toMap()) {
        flattenVisibleToc(entries, collapsedIds)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        val sourceLabel = when (toc?.source) {
            TocSource.PDF_OUTLINE -> strings.reader.nav.tocSourceOutline
            TocSource.HEURISTIC -> strings.reader.nav.tocSourceHeuristic
            null -> ""
        }
        if (sourceLabel.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(visibleRows, key = { it.id }) { entry ->
                val isActive = entry.id == activeId
                val hasChildren = entry.children.isNotEmpty()
                val isCollapsed = collapsedIds[entry.id] == true
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        Color.Transparent
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectEntry(entry) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = (6 + entry.level.coerceAtMost(4) * 14).dp,
                                end = 10.dp,
                                top = 8.dp,
                                bottom = 8.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasChildren) {
                            IconButton(
                                onClick = { collapsedIds[entry.id] = !isCollapsed },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = if (isCollapsed) {
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight
                                    } else {
                                        Icons.Default.ExpandMore
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = entry.title,
                            style = if (entry.level == 0) {
                                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                            } else {
                                MaterialTheme.typography.bodySmall
                            },
                            color = if (isActive) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${entry.pageIndex + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PagesThumbnailTab(
    pageCount: Int,
    currentPageIndex: Int,
    pageBadges: Map<Int, PageBadges>,
    thumbnailLoader: suspend (Int) -> Bitmap?,
    onSelectPage: (Int) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(pageCount, key = { it }) { pageIndex ->
            PageThumbnailTile(
                pageIndex = pageIndex,
                isCurrent = pageIndex == currentPageIndex,
                badges = pageBadges[pageIndex],
                thumbnailLoader = thumbnailLoader,
                onClick = { onSelectPage(pageIndex) },
            )
        }
    }
}

@Composable
private fun PageThumbnailTile(
    pageIndex: Int,
    isCurrent: Boolean,
    badges: PageBadges?,
    thumbnailLoader: suspend (Int) -> Bitmap?,
    onClick: () -> Unit,
) {
    var bitmap by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pageIndex) {
        bitmap = thumbnailLoader(pageIndex)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White)
                .border(
                    width = if (isCurrent) 2.5.dp else 1.dp,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(8.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            val img = bitmap
            if (img != null && !img.isRecycled) {
                Image(
                    bitmap = img.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = "${pageIndex + 1}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.Gray,
                )
            }

            if (badges != null && (badges.hasHighlight || badges.hasNote || badges.hasInk || badges.hasBookmark)) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (badges.hasBookmark) BadgeDot(Color(0xFFE53935))
                    if (badges.hasHighlight) BadgeDot(Color(0xFFFFB300))
                    if (badges.hasNote) BadgeDot(Color(0xFF1E88E5))
                    if (badges.hasInk) BadgeDot(Color(0xFF8E24AA))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${pageIndex + 1}",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BadgeDot(color: Color) {
    Box(modifier = Modifier.size(6.dp).background(color, CircleShape))
}

@Composable
private fun BookmarksInspectorTab(
    bookmarks: List<DocumentBookmark>,
    onAddHere: () -> Unit,
    onSelectBookmark: (DocumentBookmark) -> Unit,
    onEditBookmark: (DocumentBookmark) -> Unit,
    onDeleteBookmark: (String) -> Unit,
) {
    val strings = LocalAppStrings.current
    Column(modifier = Modifier.fillMaxSize()) {
        FilledTonalButton(
            onClick = onAddHere,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(strings.reader.nav.bookmarkAddHere)
        }
        if (bookmarks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = strings.reader.nav.bookmarkEmptyHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(bookmarks, key = { it.bookmarkId }) { bm ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectBookmark(bm) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .background(Color(bm.colorArgb), CircleShape),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bm.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = strings.common.pageNumber(bm.pageIndex + 1),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { onEditBookmark(bm) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = strings.common.edit, modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = { onDeleteBookmark(bm.bookmarkId) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = strings.common.delete,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnnotationsOutlineTab(
    documentTitle: String,
    annotations: List<Annotation>,
    selectedSemantic: HighlightSemantic?,
    onSelectSemantic: (HighlightSemantic?) -> Unit,
    onOpenDigest: () -> Unit,
    onDigestCopied: () -> Unit,
    onJumpToAnnotation: (Annotation) -> Unit,
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        // Semantic Filter Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = selectedSemantic == null,
                onClick = { onSelectSemantic(null) },
                label = { Text(strings.reader.nav.digestFilterAll, style = MaterialTheme.typography.labelSmall) },
            )
            HighlightSemantic.entries.forEach { sem ->
                FilterChip(
                    selected = selectedSemantic == sem,
                    onClick = { onSelectSemantic(if (selectedSemantic == sem) null else sem) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(Color(sem.defaultArgb.toInt()), CircleShape),
                        )
                    },
                    label = {
                        Text(
                            strings.highlightSemanticLabel(sem.name, sem.defaultLabel),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
            }
        }

        // Digest & Markdown Export Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onOpenDigest,
                enabled = annotations.isNotEmpty(),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.reader.nav.digestToggleBtn, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    val md = buildHighlightDigestMarkdown(documentTitle, annotations)
                    clipboard.setText(AnnotatedString(md))
                    onDigestCopied()
                },
                enabled = annotations.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = strings.reader.nav.digestExportMarkdown, modifier = Modifier.size(16.dp))
            }
        }

        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))

        if (annotations.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = strings.reader.nav.digestEmptyHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(annotations, key = { it.id.value }) { ann ->
                    val page = ann.anchors.firstOrNull()?.startPageIndex ?: 0
                    val quote = ann.anchors.firstOrNull()?.selectedText.orEmpty().trim()
                    val payload = ann.payload as? AnnotationPayload.TextMark
                    val accent = Color(((payload?.colorArgbOverride ?: ann.colorArgb) and 0xFFFFFFFFL).toInt())
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJumpToAnnotation(ann) },
                    ) {
                        Row(modifier = Modifier.padding(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(42.dp)
                                    .background(accent, RoundedCornerShape(2.dp)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = strings.annotationTypeLabel(ann.type.name),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = strings.common.pageNumber(page + 1),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (quote.isNotBlank()) {
                                    Text(
                                        text = "“$quote”",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = FontStyle.Italic,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                ann.content?.takeIf { it.isNotBlank() }?.let { note ->
                                    Text(
                                        text = note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookmarkEditDialog(
    bookmark: DocumentBookmark,
    onSave: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var label by remember(bookmark) { mutableStateOf(bookmark.label) }
    var color by remember(bookmark) { mutableIntStateOf(bookmark.colorArgb) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.reader.nav.bookmarkEditTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(strings.reader.nav.bookmarkLabelHint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BOOKMARK_COLORS.forEach { argb ->
                        val selected = argb == color
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(Color(argb), CircleShape)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape,
                                )
                                .clickable { color = argb },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(label.trim().ifEmpty { bookmark.label }, color) }) {
                Text(strings.common.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )
}

/**
 * Clean distraction-free full-screen reader for "Read Only My Highlights (Highlight Digest)".
 */
@Composable
fun HighlightDigestDialog(
    documentTitle: String,
    annotations: List<Annotation>,
    onJumpToPage: (Int) -> Unit,
    onCopied: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(strings.reader.nav.digestTitle, style = MaterialTheme.typography.titleLarge)
                        Text(
                            documentTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(buildHighlightDigestMarkdown(documentTitle, annotations)))
                            onCopied()
                        },
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.reader.nav.digestExportMarkdown)
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = strings.common.close)
                    }
                }
                HorizontalDivider()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    annotations.forEach { ann ->
                        val page = ann.anchors.firstOrNull()?.startPageIndex ?: 0
                        val quote = ann.anchors.firstOrNull()?.selectedText.orEmpty().trim()
                        val payload = ann.payload as? AnnotationPayload.TextMark
                        val accent = Color(((payload?.colorArgbOverride ?: ann.colorArgb) and 0xFFFFFFFFL).toInt())
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJumpToPage(page) },
                        ) {
                            Row(modifier = Modifier.padding(14.dp)) {
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .height(48.dp)
                                        .background(accent, RoundedCornerShape(2.dp)),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "${strings.common.pageNumber(page + 1)} · ${strings.annotationTypeLabel(ann.type.name)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    if (quote.isNotBlank()) {
                                        Text(
                                            text = "“$quote”",
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                    }
                                    ann.content?.takeIf { it.isNotBlank() }?.let { body ->
                                        Text(
                                            text = body,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun flattenVisibleToc(
    entries: List<TocEntry>,
    collapsedIds: Map<String, Boolean>,
): List<TocEntry> {
    val out = mutableListOf<TocEntry>()
    fun visit(list: List<TocEntry>) {
        for (entry in list) {
            out += entry
            if (entry.children.isNotEmpty() && collapsedIds[entry.id] != true) {
                visit(entry.children)
            }
        }
    }
    visit(entries)
    return out
}

internal fun findActiveTocEntryId(entries: List<TocEntry>, currentPageIndex: Int): String? {
    var bestId: String? = null
    var bestPage = -1
    fun visit(list: List<TocEntry>) {
        for (e in list) {
            if (e.pageIndex <= currentPageIndex && e.pageIndex >= bestPage) {
                bestPage = e.pageIndex
                bestId = e.id
            }
            visit(e.children)
        }
    }
    visit(entries)
    return bestId
}

internal fun findActiveTocTitle(entries: List<TocEntry>, currentPageIndex: Int): String? {
    var bestTitle: String? = null
    var bestPage = -1
    fun visit(list: List<TocEntry>) {
        for (e in list) {
            if (e.pageIndex <= currentPageIndex && e.pageIndex >= bestPage) {
                bestPage = e.pageIndex
                bestTitle = e.title
            }
            visit(e.children)
        }
    }
    visit(entries)
    return bestTitle
}

internal fun buildHighlightDigestMarkdown(
    documentTitle: String,
    annotations: List<Annotation>,
): String = buildString {
    appendLine("# $documentTitle — Highlight Digest")
    appendLine()
    annotations.forEach { ann ->
        val page = (ann.anchors.firstOrNull()?.startPageIndex ?: 0) + 1
        val quote = ann.anchors.firstOrNull()?.selectedText.orEmpty().trim()
        val note = ann.content.orEmpty().trim()
        val sem = (ann.payload as? AnnotationPayload.TextMark)?.semantic?.defaultLabel
        val headingTag = listOfNotNull("p.$page", sem ?: ann.type.name.lowercase().replace('_', ' ')).joinToString(" · ")
        appendLine("## $headingTag")
        if (quote.isNotBlank()) {
            appendLine("> $quote")
        }
        if (note.isNotBlank()) {
            appendLine()
            appendLine(note)
        }
        appendLine()
    }
}.trimEnd()
