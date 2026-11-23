package com.lexpira.feature.learning

import com.lexpira.core.common.AppError
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.learning.domain.AnswerMatchKind
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.LearningStatusFilter
import com.lexpira.core.learning.domain.PracticeMode
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.ReviewOrder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

object LearningFormatters {

    fun formatInterval(intervalMs: Long, strings: AppStrings = AppStrings.en): String {
        val c = strings.learning.common
        if (intervalMs <= 0L) return c.intervalNow
        val seconds = intervalMs / 1000L
        if (seconds < 60L) return c.intervalSeconds(seconds)
        val minutes = seconds / 60L
        if (minutes < 60L) return c.intervalMinutes(minutes)
        val hours = minutes / 60L
        if (hours < 24L) return c.intervalHours(hours)
        val days = intervalMs.toDouble() / 86_400_000.0
        return when {
            days < 30.0 -> c.intervalDays(days.roundToInt())
            days < 365.0 -> c.intervalMonths(String.format(strings.locale, "%.1f", days / 30.0))
            else -> c.intervalYears(String.format(strings.locale, "%.1f", days / 365.0))
        }
    }

    fun formatDueSummary(
        dueAtMillis: Long,
        nowMillis: Long,
        state: LearningState,
        strings: AppStrings = AppStrings.en,
    ): String {
        val c = strings.learning.common
        if (state == LearningState.NEW) return c.stateNew
        val diff = dueAtMillis - nowMillis
        return if (diff <= 0L) {
            c.dueNowLabel
        } else {
            c.dueInLabel(formatInterval(diff, strings))
        }
    }

    fun formatDate(
        epochMillis: Long?,
        zoneId: ZoneId = ZoneId.systemDefault(),
        strings: AppStrings = AppStrings.en,
    ): String {
        if (epochMillis == null || epochMillis <= 0L) return strings.learning.common.neverLabel
        val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy", strings.locale)
        return Instant.ofEpochMilli(epochMillis).atZone(zoneId).format(formatter)
    }

    fun cardTypeLabel(type: CardType, strings: AppStrings = AppStrings.en): String {
        val c = strings.learning.common
        val eco = strings.learning.ecosystem
        return when (type) {
            CardType.WORD_RECOGNITION -> c.cardTypeWordRecognition
            CardType.REVERSE_TRANSLATION -> c.cardTypeReverseTranslation
            CardType.CONTEXTUAL_CLOZE -> c.cardTypeContextualCloze
            CardType.LISTENING_RECOGNITION -> c.cardTypeListening
            CardType.MEANING_DISAMBIGUATION -> c.cardTypeDisambiguation
            CardType.SYNONYM_RECOGNITION -> c.cardTypeSynonyms
            CardType.CONCEPT_QA -> eco.cardTypeConceptQa
            CardType.MULTI_CLOZE_PASSAGE -> eco.cardTypeMultiCloze
            CardType.FORMULA_RECALL -> eco.cardTypeFormulaRecall
            CardType.IMAGE_OCCLUSION_ONE -> eco.cardTypeImageOcclusionOne
            CardType.IMAGE_OCCLUSION_ALL -> eco.cardTypeImageOcclusionAll
        }
    }

    fun noteKindLabel(kind: LearningNoteKind, strings: AppStrings = AppStrings.en): String {
        val eco = strings.learning.ecosystem
        return when (kind) {
            LearningNoteKind.VOCABULARY -> eco.noteKindVocabulary
            LearningNoteKind.CONCEPT_QA -> eco.noteKindConceptQa
            LearningNoteKind.PASSAGE_CLOZE -> eco.noteKindPassageCloze
            LearningNoteKind.FORMULA -> eco.noteKindFormula
            LearningNoteKind.IMAGE_OCCLUSION -> eco.noteKindImageOcclusion
        }
    }

    fun learningStateLabel(state: LearningState, strings: AppStrings = AppStrings.en): String {
        val c = strings.learning.common
        return when (state) {
            LearningState.NEW -> c.stateNew
            LearningState.LEARNING -> c.stateLearning
            LearningState.REVIEW -> c.stateReview
            LearningState.RELEARNING -> c.stateRelearning
        }
    }

    fun statusFilterLabel(filter: LearningStatusFilter, strings: AppStrings = AppStrings.en): String {
        val c = strings.learning.common
        return when (filter) {
            LearningStatusFilter.ALL -> c.statusAll
            LearningStatusFilter.DUE -> c.statusDue
            LearningStatusFilter.NEW -> c.stateNew
            LearningStatusFilter.LEARNING -> c.stateLearning
            LearningStatusFilter.REVIEW -> c.stateReview
            LearningStatusFilter.SUSPENDED -> c.statusSuspended
        }
    }

    fun gradeLabel(grade: RecallGrade, strings: AppStrings = AppStrings.en): String = when (grade) {
        RecallGrade.AGAIN -> strings.vocabulary.gradeAgain
        RecallGrade.HARD -> strings.vocabulary.gradeHard
        RecallGrade.GOOD -> strings.vocabulary.gradeGood
        RecallGrade.EASY -> strings.vocabulary.gradeEasy
    }

    fun practiceModeTitle(mode: PracticeMode, strings: AppStrings = AppStrings.en): String {
        val c = strings.learning.common
        return when (mode) {
            PracticeMode.CONTEXT_COMPLETION -> c.practiceContextTitle
            PracticeMode.MEANING_SELECTION -> c.practiceMeaningTitle
            PracticeMode.REVERSE_TRANSLATION -> c.practiceReverseTitle
            PracticeMode.SYNONYM_SELECTION -> c.practiceSynonymTitle
            PracticeMode.LISTENING_CHALLENGE -> c.practiceListeningTitle
            PracticeMode.HANDWRITTEN_RECALL -> c.practiceHandwrittenTitle
        }
    }

    fun practiceModeDescription(mode: PracticeMode, strings: AppStrings = AppStrings.en): String {
        val c = strings.learning.common
        return when (mode) {
            PracticeMode.CONTEXT_COMPLETION -> c.practiceContextDesc
            PracticeMode.MEANING_SELECTION -> c.practiceMeaningDesc
            PracticeMode.REVERSE_TRANSLATION -> c.practiceReverseDesc
            PracticeMode.SYNONYM_SELECTION -> c.practiceSynonymDesc
            PracticeMode.LISTENING_CHALLENGE -> c.practiceListeningDesc
            PracticeMode.HANDWRITTEN_RECALL -> c.practiceHandwrittenDesc
        }
    }

    fun reviewOrderLabel(order: ReviewOrder, strings: AppStrings = AppStrings.en): String {
        val c = strings.learning.common
        return when (order) {
            ReviewOrder.DUE_DATE_ASC -> c.reviewOrderDueDateAsc
            ReviewOrder.OVERDUE_FIRST -> c.reviewOrderOverdueFirst
            ReviewOrder.NEW_FIRST -> c.reviewOrderNewFirst
            ReviewOrder.MIXED -> c.reviewOrderReviewsFirst
        }
    }

    fun matchKindLabel(kind: AnswerMatchKind, strings: AppStrings = AppStrings.en): String {
        val c = strings.learning.common
        return when (kind) {
            AnswerMatchKind.EXACT -> c.matchExact
            AnswerMatchKind.NORMALIZED_MATCH -> c.matchNormalized
            AnswerMatchKind.ALTERNATIVE_MATCH -> c.matchAlternative
            AnswerMatchKind.NO_MATCH -> c.matchNoMatch
            AnswerMatchKind.SELF_ASSESSED -> c.matchSelfAssessed
        }
    }
}

internal fun AppError.displayMessage(strings: AppStrings = AppStrings.en): String = when (this) {
    is AppError.RateLimited -> strings.learning.common.msgRateLimited
    else -> strings.formatAppError(this, strings.aiSettings.errOperationFailed)
}
