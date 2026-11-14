package com.lexpira.core.dictionary.language

import android.content.Context
import com.google.mlkit.genai.common.DownloadCallback
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.summarization.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withTimeout
import javax.inject.Inject

object SummaryInputPolicy {
    fun validate(text: String) {
        require(text.length in 401..12000) { "Select an English passage between 401 and 12,000 characters." }
    }
}

/** Public AICore capability checks only. Never infers support from a device name,
 * downloads without explicit action, or falls back to a cloud provider. */
class LocalSummaryService @Inject constructor(@ApplicationContext private val context: Context,
    private val runtime: GoogleToolsRuntime) {
    suspend fun summarize(text: String, allowDownload: Boolean): String {
        SummaryInputPolicy.validate(text)
        runtime.activate()
        val options = SummarizerOptions.builder(context).setInputType(SummarizerOptions.InputType.ARTICLE)
            .setOutputType(SummarizerOptions.OutputType.THREE_BULLETS).setLanguage(SummarizerOptions.Language.ENGLISH).build()
        val client = Summarization.getClient(options)
        try {
            when (withTimeout(15000) { client.checkFeatureStatus().await() }) {
                FeatureStatus.UNAVAILABLE -> error("On-device summarization is unavailable on this device. Reading and EVREN remain independent.")
                FeatureStatus.DOWNLOADABLE -> {
                    check(allowDownload) { "This feature needs an explicit model download." }
                    val done = CompletableDeferred<Unit>()
                    client.downloadFeature(object : DownloadCallback {
                        override fun onDownloadStarted(bytesToDownload: Long) = Unit
                        override fun onDownloadProgress(totalBytesDownloaded: Long) = Unit
                        override fun onDownloadCompleted() { done.complete(Unit) }
                        override fun onDownloadFailed(e: GenAiException) { done.completeExceptionally(e) }
                    })
                    withTimeout(300000) { done.await() }
                }
                FeatureStatus.DOWNLOADING -> error("The on-device model is downloading. Retry once it is ready.")
                FeatureStatus.AVAILABLE -> Unit
                else -> error("On-device summarization status is unknown.")
            }
            return withTimeout(60000) { client.runInference(SummarizationRequest.builder(text).build()).await().summary }
                .filter { !it.isISOControl() || it == '\n' || it == '\t' }.take(6000)
        } finally { client.close() }
    }
}
