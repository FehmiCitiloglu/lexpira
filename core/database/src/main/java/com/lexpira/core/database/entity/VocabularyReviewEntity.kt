package com.lexpira.core.database.entity

import androidx.room.*

@Entity(tableName = "vocabulary_reviews", indices = [Index("dueAt")], foreignKeys = [
    ForeignKey(entity = VocabularyCaptureEntity::class, parentColumns = ["captureId"],
        childColumns = ["captureId"], onDelete = ForeignKey.CASCADE)
])
data class VocabularyReviewEntity(
    @PrimaryKey val captureId: String,
    val dueAt: Long,
    val intervalDays: Int = 0,
    val repetitions: Int = 0,
    val ease: Double = 2.5,
    val lapses: Int = 0,
    val lastReviewedAt: Long? = null,
)
