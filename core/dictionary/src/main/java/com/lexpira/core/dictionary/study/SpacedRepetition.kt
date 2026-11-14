package com.lexpira.core.dictionary.study

import androidx.room.withTransaction
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.VocabularyReviewEntity
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

enum class RecallGrade { AGAIN, HARD, GOOD, EASY }

/** A bounded SM-2-style scheduler. Again returns in ten minutes; successful reviews
 * advance by whole days. Only an explicit, revealed card can be graded by the UI. */
object ReviewScheduler {
    const val DAY = 86_400_000L
    fun next(previous: VocabularyReviewEntity, grade: RecallGrade, now: Long): VocabularyReviewEntity {
        val ease = (previous.ease + when (grade) {
            RecallGrade.AGAIN -> -0.2; RecallGrade.HARD -> -0.15; RecallGrade.GOOD -> 0.0; RecallGrade.EASY -> 0.15
        }).coerceIn(1.3, 3.0)
        val interval = when (grade) {
            RecallGrade.AGAIN -> 0
            RecallGrade.HARD -> maxOf(1, (previous.intervalDays * 1.2).roundToInt())
            RecallGrade.GOOD -> when (previous.repetitions) { 0 -> 1; 1 -> 6; else -> maxOf(previous.intervalDays + 1, (previous.intervalDays * ease).roundToInt()) }
            RecallGrade.EASY -> maxOf(4, (maxOf(1, previous.intervalDays) * ease * 1.3).roundToInt())
        }.coerceAtMost(3650)
        return previous.copy(dueAt = now + if (grade == RecallGrade.AGAIN) 600_000 else interval * DAY,
            intervalDays = interval, repetitions = if (grade == RecallGrade.AGAIN) 0 else previous.repetitions + 1,
            ease = ease, lapses = previous.lapses + if (grade == RecallGrade.AGAIN) 1 else 0, lastReviewedAt = now)
    }
}

@Singleton
class VocabularyStudyRepository @Inject constructor(private val db: LexpiraDatabase, private val time: TimeProvider) {
    fun observeStates() = db.vocabularyReviewDao().observeAll()
    suspend fun grade(id: String, grade: RecallGrade) = db.withTransaction {
        require(db.vocabularyDao().byId(id) != null) { "This word was removed" }
        val previous = db.vocabularyReviewDao().get(id) ?: VocabularyReviewEntity(id, 0)
        val now = time.nowMillis()
        require(previous.dueAt <= now) { "This card is not due" }
        db.vocabularyReviewDao().upsert(ReviewScheduler.next(previous, grade, now))
    }
}
