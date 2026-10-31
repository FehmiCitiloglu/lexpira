package com.lexpira.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Phase 4 user-data tables (schema v4). Dictionary PACKS are read-only SQLite files
 * managed outside Room; Room stores only user-created data: vocabulary captures
 * (Phase 5 foundation) and word lookup history. Source sentences are stored VERBATIM
 * and captures never overwrite each other — one lemma may have many occurrences.
 */

@Entity(
    tableName = "vocabulary_captures",
    indices = [Index("lemma"), Index("documentId"), Index("savedAt")],
)
data class VocabularyCaptureEntity(
    @PrimaryKey val captureId: String,
    val surfaceForm: String,
    val lemma: String,
    val normalizedLemma: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    /** Nullable: the sense the user selected, when a pack supplied one. */
    val selectedSenseId: String?,
    val contextualMeaning: String,
    /** Verbatim source sentence from the document. */
    val sourceSentence: String,
    val translatedSentence: String?,
    val documentId: String,
    val documentRevision: Int,
    val pageIndex: Int,
    /** Phase 3 anchor link (text_anchors row id) when available. */
    val documentAnchorId: String?,
    /** JSON arrays of provenance-tagged strings (versioned payloads). */
    val alternativeMeaningsJson: String,
    val selectedSynonymsJson: String,
    val pronunciationIpa: String?,
    val provenanceJson: String,
    val savedAt: Long,
    val schemaVersion: Int,
)

@Entity(
    tableName = "word_lookup_history",
    indices = [Index("documentId"), Index("lookedUpAt")],
)
data class WordLookupHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val surfaceForm: String,
    val normalizedLemma: String,
    val language: String,
    val documentId: String?,
    val pageIndex: Int,
    val sourceSentence: String?,
    val lookedUpAt: Long,
)