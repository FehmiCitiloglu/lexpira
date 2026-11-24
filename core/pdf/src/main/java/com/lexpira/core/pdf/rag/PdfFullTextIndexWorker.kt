package com.lexpira.core.pdf.rag

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bounded, pausable background WorkManager worker that indexes PDF pages and research annotations
 * into local SQLite FTS4 (`pdf_page_fts`, `research_chunks`, `research_chunks_fts`).
 *
 * Uses Hilt `@EntryPoint` (consistent with `StudyReminderWorker`) so no `hilt-work` dependency is
 * required and unit tests can run cleanly with `TestListenableWorkerBuilder`.
 */
class PdfFullTextIndexWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WorkerEntryPoint {
        fun searchService(): PdfFullTextSearchService
        fun database(): LexpiraDatabase
    }

    override suspend fun doWork(): Result {
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            WorkerEntryPoint::class.java,
        )
        val service = entryPoint.searchService()
        val database = entryPoint.database()

        if (service.isPaused()) return Result.success()

        val targetDocumentId = inputData.getString(KEY_DOCUMENT_ID)?.takeIf { it.isNotBlank() }
        return try {
            if (targetDocumentId != null) {
                when (service.indexDocument(targetDocumentId)) {
                    is AppResult.Ok -> Result.success()
                    is AppResult.Err -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
                }
            } else {
                // Bounded batch indexing: index up to MAX_DOCS_PER_RUN stale/unindexed documents per worker invocation.
                val docs = database.documentDao().observeAllByRecent().first()
                val statuses = database.pdfSearchIndexDao().allIndexStatuses().associateBy { it.documentId }
                val candidates = docs.filter { doc ->
                    val st = statuses[doc.documentId]
                    st == null || st.status == PdfFullTextSearchService.STATUS_STALE || st.status == PdfFullTextSearchService.STATUS_PENDING
                }.take(MAX_DOCS_PER_RUN)

                for (doc in candidates) {
                    if (isStopped || service.isPaused()) break
                    service.indexDocument(doc.documentId)
                }
                if (!isStopped && !service.isPaused()) {
                    service.syncStandaloneResearchNotes()
                }
                Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val KEY_DOCUMENT_ID = "document_id"
        const val UNIQUE_WORK_ALL = "lexpira_pdf_fts_index_all"
        private const val MAX_DOCS_PER_RUN = 10
        private const val MAX_ATTEMPTS = 2
    }
}

/**
 * High-level scheduler & pause/resume controller for background cross-PDF FTS indexing.
 */
@Singleton
class PdfFullTextIndexScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val searchService: PdfFullTextSearchService,
) {
    fun enqueueDocument(documentId: String) {
        val data = Data.Builder()
            .putString(PdfFullTextIndexWorker.KEY_DOCUMENT_ID, documentId)
            .build()
        val request = OneTimeWorkRequestBuilder<PdfFullTextIndexWorker>()
            .setInputData(data)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "lexpira_pdf_fts_$documentId",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun enqueueAllPending() {
        searchService.resume()
        val request = OneTimeWorkRequestBuilder<PdfFullTextIndexWorker>()
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            PdfFullTextIndexWorker.UNIQUE_WORK_ALL,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun pauseIndexing() {
        searchService.pause()
        WorkManager.getInstance(context).cancelUniqueWork(PdfFullTextIndexWorker.UNIQUE_WORK_ALL)
    }

    fun resumeIndexing() {
        enqueueAllPending()
    }
}
