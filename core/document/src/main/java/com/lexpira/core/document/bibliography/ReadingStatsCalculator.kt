package com.lexpira.core.document.bibliography

import com.lexpira.core.document.LibraryDocument
import kotlin.math.ceil
import kotlin.math.roundToLong

data class LibraryReadingSummary(
    val totalReadingMs: Long,
    val totalSessions: Int,
    val readingCount: Int,
    val completedCount: Int,
    val toReadCount: Int,
    val perDocument: Map<String, DocumentReadingStats>,
)

/**
 * Calm, guilt-free reading pace and estimated remaining time calculator.
 * Computes honest per-document estimates from persisted local `reading_sessions`
 * without streaks, gamification, or fabricated metrics.
 */
object ReadingStatsCalculator {

    private const val MIN_MS_PER_PAGE = 15_000L // 15s/page lower clamp
    private const val MAX_MS_PER_PAGE = 20 * 60_000L // 20m/page upper clamp

    fun compute(
        documents: List<LibraryDocument>,
        metadataByDocId: Map<String, BibliographicMetadata>,
        sessions: List<ReadingSessionRecord>,
    ): LibraryReadingSummary {
        val sessionsByDoc = sessions.groupBy { it.documentId }
        val totalDurationAll = sessions.sumOf { it.durationMs.coerceAtLeast(0L) }
        val totalPagesAll = sessions.sumOf { it.pagesRead.coerceAtLeast(0) }
        val globalPaceMsPerPage = if (totalPagesAll > 0 && totalDurationAll > 0L) {
            (totalDurationAll / totalPagesAll).coerceIn(MIN_MS_PER_PAGE, MAX_MS_PER_PAGE)
        } else {
            null
        }

        val perDoc = LinkedHashMap<String, DocumentReadingStats>(documents.size)
        var readingCount = 0
        var completedCount = 0
        var toReadCount = 0

        for (doc in documents) {
            val status = metadataByDocId[doc.id.value]?.readingStatus ?: inferStatusFromProgress(doc)
            when (status) {
                ReadingStatus.TO_READ -> toReadCount++
                ReadingStatus.READING -> readingCount++
                ReadingStatus.COMPLETED -> completedCount++
            }

            val docSessions = sessionsByDoc[doc.id.value].orEmpty()
            val docDuration = docSessions.sumOf { it.durationMs.coerceAtLeast(0L) }
            val docPages = docSessions.sumOf { it.pagesRead.coerceAtLeast(0) }
            val docPace = when {
                docPages >= 2 && docDuration > 0L ->
                    (docDuration / docPages).coerceIn(MIN_MS_PER_PAGE, MAX_MS_PER_PAGE)
                globalPaceMsPerPage != null -> globalPaceMsPerPage
                else -> null
            }

            val remainingPages = if (doc.pageCount > 0) {
                val pagesLeft = ceil((1f - doc.progress.coerceIn(0f, 1f)) * doc.pageCount).toInt()
                if (status == ReadingStatus.COMPLETED) 0 else pagesLeft.coerceAtLeast(0)
            } else {
                0
            }

            val estimatedRemainingMs = if (docPace != null && remainingPages > 0) {
                (docPace.toDouble() * remainingPages).roundToLong()
            } else {
                null
            }

            perDoc[doc.id.value] = DocumentReadingStats(
                documentId = doc.id.value,
                totalDurationMs = docDuration,
                totalPagesRead = docPages,
                sessionCount = docSessions.size,
                averageMsPerPage = docPace,
                estimatedRemainingMs = estimatedRemainingMs,
            )
        }

        return LibraryReadingSummary(
            totalReadingMs = totalDurationAll,
            totalSessions = sessions.size,
            readingCount = readingCount,
            completedCount = completedCount,
            toReadCount = toReadCount,
            perDocument = perDoc,
        )
    }

    private fun inferStatusFromProgress(doc: LibraryDocument): ReadingStatus = when {
        doc.progress >= 0.96f && doc.pageCount > 0 -> ReadingStatus.COMPLETED
        doc.progress > 0.01f -> ReadingStatus.READING
        else -> ReadingStatus.TO_READ
    }
}
