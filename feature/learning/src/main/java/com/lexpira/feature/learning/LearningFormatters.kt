package com.lexpira.feature.learning

import com.lexpira.core.common.AppError
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.PracticeMode
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

object LearningFormatters {

    private val shortDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    fun formatInterval(intervalMs: Long): String {
        if (intervalMs <= 0L) return "Now"
        val seconds = intervalMs / 1000L
        if (seconds < 60L) return "${seconds}s"
        val minutes = seconds / 60L
        if (minutes < 60L) return "${minutes}m"
        val hours = minutes / 60L
        if (hours < 24L) return "${hours}h"
        val days = intervalMs.toDouble() / 86_400_000.0
        return when {
            days < 30.0 -> "${days.roundToInt()}d"
            days < 365.0 -> String.format(Locale.US, "%.1fmo", days / 30.0)
            else -> String.format(Locale.US, "%.1fy", days / 365.0)
        }
    }

    fun formatDueSummary(dueAtMillis: Long, nowMillis: Long, state: LearningState): String {
        if (state == LearningState.NEW) return "New"
        val diff = dueAtMillis - nowMillis
        return if (diff <= 0L) {
            "Due now"
        } else {
            "In ${formatInterval(diff)}"
        }
    }

    fun formatDate(epochMillis: Long?, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (epochMillis == null || epochMillis <= 0L) return "Never"
        return Instant.ofEpochMilli(epochMillis).atZone(zoneId).format(shortDateFormatter)
    }

    fun cardTypeLabel(type: CardType): String = when (type) {
        CardType.WORD_RECOGNITION -> "Word Recognition"
        CardType.REVERSE_TRANSLATION -> "Reverse Translation"
        CardType.CONTEXTUAL_CLOZE -> "Contextual Cloze"
        CardType.LISTENING_RECOGNITION -> "Listening"
        CardType.MEANING_DISAMBIGUATION -> "Disambiguation"
        CardType.SYNONYM_RECOGNITION -> "Synonyms"
    }

    fun learningStateLabel(state: LearningState): String = when (state) {
        LearningState.NEW -> "New"
        LearningState.LEARNING -> "Learning"
        LearningState.REVIEW -> "Review"
        LearningState.RELEARNING -> "Relearning"
    }

    fun gradeLabel(grade: RecallGrade): String = when (grade) {
        RecallGrade.AGAIN -> "Again"
        RecallGrade.HARD -> "Hard"
        RecallGrade.GOOD -> "Good"
        RecallGrade.EASY -> "Easy"
    }

    fun practiceModeTitle(mode: PracticeMode): String = when (mode) {
        PracticeMode.CONTEXT_COMPLETION -> "Context Completion"
        PracticeMode.MEANING_SELECTION -> "Meaning Selection"
        PracticeMode.REVERSE_TRANSLATION -> "Reverse Translation"
        PracticeMode.SYNONYM_SELECTION -> "Synonym Selection"
        PracticeMode.LISTENING_CHALLENGE -> "Listening Challenge"
        PracticeMode.HANDWRITTEN_RECALL -> "Handwritten Recall (S Pen)"
    }

    fun practiceModeDescription(mode: PracticeMode): String = when (mode) {
        PracticeMode.CONTEXT_COMPLETION -> "Fill in the missing target expression from the original passage."
        PracticeMode.MEANING_SELECTION -> "Choose the context-appropriate meaning among plausible distractors."
        PracticeMode.REVERSE_TRANSLATION -> "Type the source expression from its contextual meaning."
        PracticeMode.SYNONYM_SELECTION -> "Match a verified sense-specific synonym."
        PracticeMode.LISTENING_CHALLENGE -> "Listen to offline speech synthesis and identify the word."
        PracticeMode.HANDWRITTEN_RECALL -> "Write your answer with S Pen before revealing and self-checking."
    }
}

internal fun AppError.displayMessage(): String = when (this) {
    is AppError.Network -> message
    is AppError.Timeout -> message
    is AppError.Cancelled -> message
    is AppError.Http -> message
    is AppError.Authentication -> message
    is AppError.TermsNotAccepted -> message
    is AppError.QuotaExceeded -> message
    is AppError.RateLimited -> "Rate limited. Please retry later."
    is AppError.InvalidResponse -> message
    is AppError.Storage -> message
    is AppError.Security -> message
    is AppError.NotFound -> message
    is AppError.DocumentCorrupted -> message
    is AppError.DocumentProtected -> message
    is AppError.PermissionRevoked -> message
    is AppError.FeatureUnavailable -> message
    is AppError.Unknown -> message
}
