package com.lexpira.core.dictionary.language

import android.content.Context
import com.google.mlkit.genai.common.DownloadCallback
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.summarization.Summarization
import com.google.mlkit.genai.summarization.SummarizationRequest
import com.google.mlkit.genai.summarization.SummarizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withTimeout
import javax.inject.Inject

object SummaryInputPolicy {
    fun validate(text: String) {
        require(text.length in 401..12000) { "Select an English passage between 401 and 12,000 characters." }
    }
}

enum class LocalSummaryAvailability {
    CONSENT_REQUIRED,
    AVAILABLE,
    DOWNLOADABLE,
    DOWNLOADING,
    UNAVAILABLE,
}

sealed interface LocalSummaryProgress {
    data object Checking : LocalSummaryProgress
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progressFraction: Float?,
    ) : LocalSummaryProgress
    data object Summarizing : LocalSummaryProgress
    data class Completed(val summary: String) : LocalSummaryProgress
    data class Failed(val message: String, val isTimeout: Boolean = false) : LocalSummaryProgress
}

/**
 * Public AICore capability checks only. Never infers support from a device name,
 * downloads without explicit action, or falls back to a cloud provider.
 */
class LocalSummaryService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val runtime: GoogleToolsRuntime,
) {
    /**
     * Non-intrusive pre-check invoked when `SummaryUi.Preview` opens so the user sees
     * whether on-device AICore summarization is ready, downloadable, or unavailable.
     */
    suspend fun checkAvailability(): LocalSummaryAvailability {
        if (!runtime.isEnabled) return LocalSummaryAvailability.CONSENT_REQUIRED
        return runCatching {
            runtime.activate()
            val client = buildClient()
            try {
                when (withTimeout(10_000L) { client.checkFeatureStatus().await() }) {
                    FeatureStatus.AVAILABLE -> LocalSummaryAvailability.AVAILABLE
                    FeatureStatus.DOWNLOADABLE -> LocalSummaryAvailability.DOWNLOADABLE
                    FeatureStatus.DOWNLOADING -> LocalSummaryAvailability.DOWNLOADING
                    else -> LocalSummaryAvailability.UNAVAILABLE
                }
            } finally {
                client.close()
            }
        }.getOrDefault(LocalSummaryAvailability.UNAVAILABLE)
    }

    fun summarizeWithProgress(text: String, allowDownload: Boolean): Flow<LocalSummaryProgress> = flow {
        SummaryInputPolicy.validate(text)
        emit(LocalSummaryProgress.Checking)
        runtime.activate()
        val client = buildClient()
        try {
            when (withTimeout(15_000L) { client.checkFeatureStatus().await() }) {
                FeatureStatus.UNAVAILABLE -> {
                    emit(
                        LocalSummaryProgress.Failed(
                            "On-device summarization is unavailable on this device. Reading and configured AI providers remain independent.",
                        ),
                    )
                    return@flow
                }
                FeatureStatus.DOWNLOADABLE -> {
                    if (!allowDownload) {
                        emit(LocalSummaryProgress.Failed("This feature needs an explicit model download."))
                        return@flow
                    }
                    var downloadFailed: Throwable? = null
                    downloadModelFlow(client).collect { progress ->
                        when (progress) {
                            is DownloadEvent.Progress -> emit(
                                LocalSummaryProgress.Downloading(
                                    bytesDownloaded = progress.bytesDownloaded,
                                    totalBytes = progress.totalBytes,
                                    progressFraction = if (progress.totalBytes > 0L) {
                                        (progress.bytesDownloaded.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        null
                                    },
                                ),
                            )
                            DownloadEvent.Completed -> Unit
                            is DownloadEvent.Failed -> downloadFailed = progress.error
                        }
                    }
                    if (downloadFailed != null) {
                        emit(LocalSummaryProgress.Failed(downloadFailed?.message ?: "Model download failed."))
                        return@flow
                    }
                }
                FeatureStatus.DOWNLOADING -> {
                    emit(LocalSummaryProgress.Failed("The on-device model is downloading. Retry once it is ready."))
                    return@flow
                }
                FeatureStatus.AVAILABLE -> Unit
                else -> {
                    emit(LocalSummaryProgress.Failed("On-device summarization status is unknown."))
                    return@flow
                }
            }
            emit(LocalSummaryProgress.Summarizing)
            val summary = withTimeout(60_000L) {
                client.runInference(SummarizationRequest.builder(text).build()).await().summary
            }.filter { !it.isISOControl() || it == '\n' || it == '\t' }.take(6000)
            emit(LocalSummaryProgress.Completed(summary))
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            emit(LocalSummaryProgress.Failed("On-device summarization timed out.", isTimeout = true))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emit(LocalSummaryProgress.Failed(e.message ?: "On-device summarization failed."))
        } finally {
            client.close()
        }
    }

    suspend fun summarize(text: String, allowDownload: Boolean): String {
        SummaryInputPolicy.validate(text)
        runtime.activate()
        val client = buildClient()
        try {
            when (withTimeout(15_000L) { client.checkFeatureStatus().await() }) {
                FeatureStatus.UNAVAILABLE -> error("On-device summarization is unavailable on this device.")
                FeatureStatus.DOWNLOADABLE -> {
                    check(allowDownload) { "This feature needs an explicit model download." }
                    val done = CompletableDeferred<Unit>()
                    client.downloadFeature(object : DownloadCallback {
                        override fun onDownloadStarted(bytesToDownload: Long) = Unit
                        override fun onDownloadProgress(totalBytesDownloaded: Long) = Unit
                        override fun onDownloadCompleted() { done.complete(Unit) }
                        override fun onDownloadFailed(e: GenAiException) { done.completeExceptionally(e) }
                    })
                    withTimeout(300_000L) { done.await() }
                }
                FeatureStatus.DOWNLOADING -> error("The on-device model is downloading. Retry once it is ready.")
                FeatureStatus.AVAILABLE -> Unit
                else -> error("On-device summarization status is unknown.")
            }
            return withTimeout(60_000L) { client.runInference(SummarizationRequest.builder(text).build()).await().summary }
                .filter { !it.isISOControl() || it == '\n' || it == '\t' }.take(6000)
        } finally {
            client.close()
        }
    }

    private fun buildClient() = Summarization.getClient(
        SummarizerOptions.builder(context)
            .setInputType(SummarizerOptions.InputType.ARTICLE)
            .setOutputType(SummarizerOptions.OutputType.THREE_BULLETS)
            .setLanguage(SummarizerOptions.Language.ENGLISH)
            .build(),
    )

    private sealed interface DownloadEvent {
        data class Progress(val bytesDownloaded: Long, val totalBytes: Long) : DownloadEvent
        data object Completed : DownloadEvent
        data class Failed(val error: Throwable) : DownloadEvent
    }

    private fun downloadModelFlow(client: com.google.mlkit.genai.summarization.Summarizer): Flow<DownloadEvent> = callbackFlow {
        var totalExpected = 0L
        try {
            withTimeout(300_000L) {
                val done = CompletableDeferred<Unit>()
                client.downloadFeature(object : DownloadCallback {
                    override fun onDownloadStarted(bytesToDownload: Long) {
                        totalExpected = bytesToDownload.coerceAtLeast(0L)
                        trySend(DownloadEvent.Progress(0L, totalExpected))
                    }
                    override fun onDownloadProgress(totalBytesDownloaded: Long) {
                        trySend(DownloadEvent.Progress(totalBytesDownloaded.coerceAtLeast(0L), totalExpected))
                    }
                    override fun onDownloadCompleted() {
                        trySend(DownloadEvent.Progress(totalExpected, totalExpected))
                        trySend(DownloadEvent.Completed)
                        done.complete(Unit)
                    }
                    override fun onDownloadFailed(e: GenAiException) {
                        trySend(DownloadEvent.Failed(e))
                        done.complete(Unit)
                    }
                })
                done.await()
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            trySend(DownloadEvent.Failed(e))
        }
        close()
        awaitClose { }
    }
}
