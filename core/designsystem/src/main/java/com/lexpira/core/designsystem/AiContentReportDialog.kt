package com.lexpira.core.designsystem

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexpira.core.common.ai.AiContentFlagCategory
import com.lexpira.core.common.ai.AiContentFlagRecord
import com.lexpira.core.common.ai.AiContentFlagStore
import com.lexpira.core.common.ai.AiFlagDeliveryStatus

/** Metadata describing an AI-generated response being flagged in-app. */
data class AiContentReportTarget(
    val surface: String,
    val providerId: String,
    val modelId: String,
)

/**
 * Privacy-preserving in-app AI-Generated Content reporting & flagging dialog
 * compliant with Google Play's AI-Generated Content Policy (Master Prompt §30).
 *
 * - Never leaves the app to log a flag; persists to app-private [AiContentFlagStore].
 * - Never attaches private PDF text, prompt excerpts, or API credentials.
 * - Explicitly distinguishes local-only logging from user-initiated sharing, and never
 *   falsely claims a report was delivered to a backend server.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiContentReportDialog(
    target: AiContentReportTarget,
    onDismiss: () -> Unit,
    onCompleted: (confirmationMessage: String, record: AiContentFlagRecord) -> Unit,
    flagStoreFactory: (() -> AiContentFlagStore)? = null,
    onLaunchShare: ((String) -> Unit)? = null,
) {
    val strings = LocalAppStrings.current
    val r = strings.aiReport
    val context = LocalContext.current
    var selectedCategory by remember(target) { mutableStateOf(AiContentFlagCategory.OFFENSIVE_OR_HARMFUL) }
    var userNote by remember(target) { mutableStateOf("") }

    fun resolvedStore(): AiContentFlagStore =
        flagStoreFactory?.invoke() ?: AiContentFlagStore.defaultForFilesDir(context.filesDir)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Flag,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text(r.dialogTitle) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = r.dialogSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AiContentFlagCategory.entries.forEach { category ->
                        val label = when (category) {
                            AiContentFlagCategory.OFFENSIVE_OR_HARMFUL -> r.categoryOffensive
                            AiContentFlagCategory.INACCURATE_OR_HALLUCINATED -> r.categoryInaccurate
                            AiContentFlagCategory.UNSAFE_OR_POLICY_VIOLATING -> r.categoryUnsafe
                            AiContentFlagCategory.WRONG_LANGUAGE_OR_FORMATTING -> r.categoryFormatting
                        }
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                OutlinedTextField(
                    value = userNote,
                    onValueChange = { if (it.length <= AiContentFlagStore.MAX_NOTE_CHARS) userNote = it },
                    label = { Text(r.noteFieldLabel) },
                    placeholder = { Text(r.noteFieldPlaceholder, style = MaterialTheme.typography.bodySmall) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = r.metadataPreviewHeader,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${target.surface} · ${target.providerId} / ${target.modelId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = r.privacyGuarantee,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = r.providerDisclaimer,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        val store = resolvedStore()
                        val record = store.recordFlag(
                            surface = target.surface,
                            providerId = target.providerId,
                            modelId = target.modelId,
                            category = selectedCategory,
                            userNote = userNote,
                            deliveryStatus = AiFlagDeliveryStatus.EXPORTED_BY_USER,
                        )
                        val version = runCatching {
                            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                        }.getOrDefault("")
                        val sharePayload = store.formatRedactedShareReport(record, appVersion = version)
                        if (onLaunchShare != null) {
                            onLaunchShare(sharePayload)
                        } else {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_EMAIL, arrayOf(AiContentFlagStore.SUPPORT_EMAIL))
                                putExtra(Intent.EXTRA_SUBJECT, "Tomevo AI Output Report (${record.category.name})")
                                putExtra(Intent.EXTRA_TEXT, sharePayload)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(sendIntent, r.shareRedactedBtn))
                            }
                        }
                        onCompleted(r.sharedViaChooserConfirmation, record)
                    },
                ) {
                    Text(r.shareRedactedBtn)
                }
                Button(
                    onClick = {
                        val record = resolvedStore().recordFlag(
                            surface = target.surface,
                            providerId = target.providerId,
                            modelId = target.modelId,
                            category = selectedCategory,
                            userNote = userNote,
                            deliveryStatus = AiFlagDeliveryStatus.LOCAL_ONLY,
                        )
                        onCompleted(r.savedLocallyConfirmation, record)
                    },
                ) {
                    Icon(Icons.Outlined.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(r.saveLocalBtn)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.common.cancel)
            }
        },
    )
}
