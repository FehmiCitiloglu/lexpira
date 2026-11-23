package com.lexpira.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lexpira.core.common.AppResult
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.document.LibraryDocument
import com.lexpira.core.document.bibliography.AuthorName
import com.lexpira.core.document.bibliography.BibliographicMetadata
import com.lexpira.core.document.bibliography.ExtractedIdentifiers
import com.lexpira.core.document.bibliography.MetadataLookupQuery
import com.lexpira.core.document.bibliography.MetadataSource
import com.lexpira.core.document.bibliography.ReadingStatus
import com.lexpira.core.document.bibliography.RemoteLookupPreview
import com.lexpira.core.document.bibliography.RemoteMetadataProvider
import com.lexpira.core.document.bibliography.ResolvedMetadataCandidate
import kotlinx.coroutines.launch

/**
 * Bibliographic metadata editor with:
 * - 100% offline PDF identifier scanner (`/Info`, XMP, first 2 pages)
 * - Explicit-consent online resolver (Crossref / arXiv / OpenAlex — sends ONLY DOI/arXiv/ISBN)
 * - Side-by-side preview of fetched metadata before applying to the form
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BibliographicMetadataDialog(
    document: LibraryDocument,
    existing: BibliographicMetadata?,
    onScanOffline: suspend () -> ExtractedIdentifiers?,
    onPreviewLookup: (MetadataLookupQuery) -> RemoteLookupPreview,
    onExecuteLookup: suspend (MetadataLookupQuery) -> AppResult<ResolvedMetadataCandidate>,
    onSave: (BibliographicMetadata) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val v2 = strings.library.v2
    val scope = rememberCoroutineScope()

    var title by remember(document.id, existing) {
        mutableStateOf(existing?.displayTitle ?: document.title)
    }
    var authorsText by remember(document.id, existing) {
        mutableStateOf(existing?.authors?.joinToString("; ") { it.displayLastFirst() }.orEmpty())
    }
    var yearText by remember(document.id, existing) {
        mutableStateOf(existing?.publicationYear?.toString().orEmpty())
    }
    var venue by remember(document.id, existing) { mutableStateOf(existing?.venue.orEmpty()) }
    var volume by remember(document.id, existing) { mutableStateOf(existing?.volume.orEmpty()) }
    var issue by remember(document.id, existing) { mutableStateOf(existing?.issue.orEmpty()) }
    var pages by remember(document.id, existing) { mutableStateOf(existing?.pages.orEmpty()) }
    var doi by remember(document.id, existing) { mutableStateOf(existing?.doi.orEmpty()) }
    var arxivId by remember(document.id, existing) { mutableStateOf(existing?.arxivId.orEmpty()) }
    var isbn by remember(document.id, existing) { mutableStateOf(existing?.isbn.orEmpty()) }
    var citekey by remember(document.id, existing) { mutableStateOf(existing?.citekey.orEmpty()) }
    var domainHint by remember(document.id, existing) { mutableStateOf(existing?.domainHint.orEmpty()) }
    var abstractText by remember(document.id, existing) { mutableStateOf(existing?.abstractText.orEmpty()) }
    var metadataSource by remember(document.id, existing) {
        mutableStateOf(existing?.metadataSource ?: MetadataSource.USER)
    }

    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }

    var pendingConsent by remember { mutableStateOf<Pair<MetadataLookupQuery, RemoteLookupPreview>?>(null) }
    var fetchedCandidate by remember { mutableStateOf<ResolvedMetadataCandidate?>(null) }

    fun activeLookupQuery(): MetadataLookupQuery? = when {
        doi.isNotBlank() -> MetadataLookupQuery.Doi(doi.trim())
        arxivId.isNotBlank() -> MetadataLookupQuery.Arxiv(arxivId.trim())
        isbn.isNotBlank() -> MetadataLookupQuery.Isbn(isbn.trim())
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(v2.metadataDialogTitle) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            statusMessage = null
                            statusError = false
                            scope.launch {
                                val extracted = onScanOffline()
                                busy = false
                                if (extracted == null) {
                                    statusMessage = v2.scanPdfNothingFound
                                    statusError = true
                                } else {
                                    var foundAny = false
                                    extracted.doi?.let { if (doi.isBlank()) { doi = it; foundAny = true } }
                                    extracted.arxivId?.let { if (arxivId.isBlank()) { arxivId = it; foundAny = true } }
                                    extracted.isbn?.let { if (isbn.isBlank()) { isbn = it; foundAny = true } }
                                    extracted.suggestedTitle?.let { if (title.isBlank() || title == document.title) { title = it; foundAny = true } }
                                    if (authorsText.isBlank() && extracted.suggestedAuthors.isNotEmpty()) {
                                        authorsText = extracted.suggestedAuthors.joinToString("; ") { it.displayLastFirst() }
                                        foundAny = true
                                    }
                                    if (yearText.isBlank() && extracted.suggestedYear != null) {
                                        yearText = extracted.suggestedYear.toString()
                                        foundAny = true
                                    }
                                    if (venue.isBlank() && !extracted.suggestedVenue.isNullOrBlank()) {
                                        venue = extracted.suggestedVenue!!
                                        foundAny = true
                                    }
                                    if (abstractText.isBlank() && !extracted.suggestedAbstract.isNullOrBlank()) {
                                        abstractText = extracted.suggestedAbstract!!
                                        foundAny = true
                                    }
                                    statusMessage = if (foundAny || extracted.hasAnyIdentifier) {
                                        v2.scanPdfFoundSnackbar
                                    } else {
                                        v2.scanPdfNothingFound
                                    }
                                    statusError = !(foundAny || extracted.hasAnyIdentifier)
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(v2.scanPdfOfflineBtn)
                    }

                    FilledTonalButton(
                        enabled = !busy,
                        onClick = {
                            val q = activeLookupQuery()
                            if (q == null) {
                                statusMessage = v2.fetchNoIdentifierError
                                statusError = true
                            } else {
                                pendingConsent = q to onPreviewLookup(q)
                            }
                        },
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(v2.fetchOnlineBtn)
                    }
                }

                if (busy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(strings.common.loading, style = MaterialTheme.typography.bodySmall)
                    }
                }

                statusMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (statusError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (statusError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = doi,
                    onValueChange = { doi = it },
                    label = { Text(v2.metadataDoiLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = arxivId,
                        onValueChange = { arxivId = it },
                        label = { Text(v2.metadataArxivLabel) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = isbn,
                        onValueChange = { isbn = it },
                        label = { Text(v2.metadataIsbnLabel) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(v2.metadataTitleLabel) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                )
                OutlinedTextField(
                    value = authorsText,
                    onValueChange = { authorsText = it },
                    label = { Text(v2.metadataAuthorsLabel) },
                    placeholder = { Text(v2.metadataAuthorsHint) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = yearText,
                        onValueChange = { input -> yearText = input.filter { it.isDigit() }.take(4) },
                        label = { Text(v2.metadataYearLabel) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = citekey,
                        onValueChange = { citekey = it },
                        label = { Text(v2.metadataCitekeyLabel) },
                        singleLine = true,
                        modifier = Modifier.weight(1.5f),
                    )
                }
                OutlinedTextField(
                    value = venue,
                    onValueChange = { venue = it },
                    label = { Text(v2.metadataVenueLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = volume,
                        onValueChange = { volume = it },
                        label = { Text(v2.metadataVolumeLabel) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = issue,
                        onValueChange = { issue = it },
                        label = { Text(v2.metadataIssueLabel) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = pages,
                        onValueChange = { pages = it },
                        label = { Text(v2.metadataPagesLabel) },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f),
                    )
                }
                OutlinedTextField(
                    value = domainHint,
                    onValueChange = { domainHint = it },
                    label = { Text(v2.metadataDomainHintLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = abstractText,
                    onValueChange = { abstractText = it },
                    label = { Text(v2.metadataAbstractLabel) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedAuthors = AuthorName.parseList(authorsText)
                    val parsedYear = yearText.toIntOrNull()?.takeIf { it in 1800..2100 }
                    val trimmedTitle = title.trim().takeIf { it.isNotEmpty() }
                    val effectiveCitekey = citekey.trim().removePrefix("@").takeIf { it.isNotEmpty() }
                        ?: if (parsedAuthors.isNotEmpty() || parsedYear != null) {
                            BibliographicMetadata.generateCitekey(parsedAuthors, parsedYear, trimmedTitle ?: document.title)
                        } else {
                            null
                        }
                    onSave(
                        BibliographicMetadata(
                            documentId = document.id,
                            displayTitle = trimmedTitle,
                            authors = parsedAuthors,
                            publicationYear = parsedYear,
                            venue = venue.trim().takeIf { it.isNotEmpty() },
                            volume = volume.trim().takeIf { it.isNotEmpty() },
                            issue = issue.trim().takeIf { it.isNotEmpty() },
                            pages = pages.trim().takeIf { it.isNotEmpty() },
                            doi = doi.trim().takeIf { it.isNotEmpty() },
                            arxivId = arxivId.trim().takeIf { it.isNotEmpty() },
                            isbn = isbn.trim().takeIf { it.isNotEmpty() },
                            citekey = effectiveCitekey,
                            abstractText = abstractText.trim().takeIf { it.isNotEmpty() },
                            readingStatus = existing?.readingStatus ?: ReadingStatus.TO_READ,
                            pinned = existing?.pinned ?: false,
                            domainHint = domainHint.trim().takeIf { it.isNotEmpty() },
                            metadataSource = metadataSource,
                            updatedAt = existing?.updatedAt ?: 0L,
                        ),
                    )
                },
            ) {
                Text(strings.common.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.common.cancel) }
        },
    )

    // Step 1: Explicit consent dialog before ANY remote identifier lookup
    pendingConsent?.let { (query, preview) ->
        val providerLabel = when (preview.provider) {
            RemoteMetadataProvider.CROSSREF -> "Crossref / OpenAlex"
            RemoteMetadataProvider.ARXIV -> "arXiv API"
            RemoteMetadataProvider.OPENALEX -> "OpenAlex"
        }
        AlertDialog(
            onDismissRequest = { pendingConsent = null },
            title = { Text(v2.fetchConsentTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = v2.fetchConsentBody(providerLabel, preview.identifierLabel, preview.identifierValue),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = preview.requestUrl,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingConsent = null
                        busy = true
                        statusMessage = null
                        statusError = false
                        scope.launch {
                            when (val result = onExecuteLookup(query)) {
                                is AppResult.Ok -> {
                                    busy = false
                                    fetchedCandidate = result.value
                                }
                                is AppResult.Err -> {
                                    busy = false
                                    statusMessage = strings.formatAppError(result.error, v2.fetchFailedFallback)
                                    statusError = true
                                }
                            }
                        }
                    },
                ) {
                    Text(v2.fetchConsentApproveBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConsent = null }) { Text(strings.common.cancel) }
            },
        )
    }

    // Step 2: Review fetched bibliographic candidate before applying
    fetchedCandidate?.let { candidate ->
        AlertDialog(
            onDismissRequest = { fetchedCandidate = null },
            title = { Text(v2.fetchPreviewTitle) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    candidate.title?.let {
                        Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    if (candidate.authors.isNotEmpty()) {
                        Text(
                            candidate.authors.joinToString("; ") { it.displayFull() },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    val venueYear = listOfNotNull(
                        candidate.venue,
                        candidate.publicationYear?.toString(),
                        candidate.volume?.let { "vol. $it" },
                        candidate.pages?.let { "pp. $it" },
                    ).joinToString(" · ")
                    if (venueYear.isNotEmpty()) {
                        Text(venueYear, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    candidate.doi?.let { Text("DOI: $it", style = MaterialTheme.typography.labelSmall) }
                    candidate.arxivId?.let { Text("arXiv: $it", style = MaterialTheme.typography.labelSmall) }
                    candidate.abstractText?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it.take(360), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        candidate.title?.let { title = it }
                        if (candidate.authors.isNotEmpty()) {
                            authorsText = candidate.authors.joinToString("; ") { it.displayLastFirst() }
                        }
                        candidate.publicationYear?.let { yearText = it.toString() }
                        candidate.venue?.let { venue = it }
                        candidate.volume?.let { volume = it }
                        candidate.issue?.let { issue = it }
                        candidate.pages?.let { pages = it }
                        candidate.doi?.let { doi = it }
                        candidate.arxivId?.let { arxivId = it }
                        candidate.isbn?.let { isbn = it }
                        candidate.abstractText?.let { abstractText = it }
                        metadataSource = candidate.source
                        if (citekey.isBlank()) {
                            citekey = BibliographicMetadata.generateCitekey(
                                authors = candidate.authors,
                                year = candidate.publicationYear,
                                title = candidate.title ?: title,
                            )
                        }
                        fetchedCandidate = null
                    },
                ) {
                    Text(v2.fetchApplyBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { fetchedCandidate = null }) { Text(strings.common.cancel) }
            },
        )
    }
}
