package com.lexpira.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Schema migrations.
 * - v2 adds the annotation layer (ink strokes + brush presets); existing v1 tables are
 *   untouched, so reading data survives the upgrade.
 * - v4 adds Phase 4 vocabulary captures + word lookup history (user data only;
 *   dictionary packs are read-only SQLite files outside Room).
 * - v3 adds the Phase 3 annotation/research layer (unified annotations, text anchors
 *   with geometry, comment threads, tags, collections, relations, note categories and
 *   the research FTS index). Ink rows are untouched (no duplicated ink annotations),
 *   and every new table is additive.
 *
 * The DDL below mirrors Room's own generated `createSql` for each entity (verified
 * against the exported schema JSON and by real migration tests that seed v1/v2 data
 * and open the result through Room's schema validation).
 */
object LexpiraMigrations {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ink_strokes` (
                    `strokeId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `documentRevision` INTEGER NOT NULL,
                    `pageIndex` INTEGER NOT NULL,
                    `brushPresetId` TEXT NOT NULL,
                    `colorArgb` INTEGER NOT NULL,
                    `baseThickness` REAL NOT NULL,
                    `opacity` REAL NOT NULL,
                    `pressureSensitivity` REAL NOT NULL,
                    `coordinateSpaceVersion` INTEGER NOT NULL,
                    `samplesBlob` BLOB NOT NULL,
                    `brushFamilyBlob` BLOB,
                    `boundsLeft` REAL NOT NULL,
                    `boundsTop` REAL NOT NULL,
                    `boundsRight` REAL NOT NULL,
                    `boundsBottom` REAL NOT NULL,
                    `zOrder` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`strokeId`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_ink_strokes_documentId` ON `ink_strokes` (`documentId`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_ink_strokes_documentId_pageIndex` ON `ink_strokes` (`documentId`, `pageIndex`)"
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ink_brush_presets` (
                    `presetId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `colorArgb` INTEGER NOT NULL,
                    `thickness` REAL NOT NULL,
                    `opacity` REAL NOT NULL,
                    `pressureSensitivity` REAL NOT NULL,
                    `tiltSensitivity` REAL NOT NULL,
                    `pinch` REAL NOT NULL,
                    `slantDegrees` REAL NOT NULL,
                    `tipScaleX` REAL NOT NULL,
                    `tipScaleY` REAL NOT NULL,
                    `cornerRounding` REAL NOT NULL,
                    `brushFamilyBlob` BLOB,
                    `isBuiltin` INTEGER NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    PRIMARY KEY(`presetId`)
                )
                """.trimIndent()
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `annotations` (
                    `annotationId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `documentRevision` INTEGER NOT NULL,
                    `type` TEXT NOT NULL,
                    `authorLocalId` TEXT NOT NULL,
                    `colorArgb` INTEGER NOT NULL,
                    `opacity` REAL NOT NULL,
                    `title` TEXT,
                    `content` TEXT,
                    `payloadJson` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    `deletedAt` INTEGER,
                    `annotationVersion` INTEGER NOT NULL,
                    PRIMARY KEY(`annotationId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotations_documentId` ON `annotations` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotations_documentId_deletedAt` ON `annotations` (`documentId`, `deletedAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `text_anchors` (
                    `anchorId` TEXT NOT NULL,
                    `annotationId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `documentRevision` INTEGER NOT NULL,
                    `ordinal` INTEGER NOT NULL,
                    `startPageIndex` INTEGER NOT NULL,
                    `endPageIndex` INTEGER NOT NULL,
                    `selectedText` TEXT NOT NULL,
                    `exactTextHash` TEXT NOT NULL,
                    `prefixText` TEXT NOT NULL,
                    `suffixText` TEXT NOT NULL,
                    `startTextOffset` INTEGER NOT NULL,
                    `endTextOffset` INTEGER NOT NULL,
                    `pageGeometryJson` TEXT NOT NULL,
                    `extractionMethod` TEXT NOT NULL,
                    `extractionVersion` INTEGER NOT NULL,
                    `anchorVersion` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`anchorId`),
                    FOREIGN KEY(`annotationId`) REFERENCES `annotations`(`annotationId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_text_anchors_annotationId` ON `text_anchors` (`annotationId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_text_anchors_documentId` ON `text_anchors` (`documentId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `anchor_history` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `anchorId` TEXT NOT NULL,
                    `previousAnchorJson` TEXT NOT NULL,
                    `replacementAnchorJson` TEXT NOT NULL,
                    `recordedAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_anchor_history_anchorId` ON `anchor_history` (`anchorId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `comment_threads` (
                    `threadId` TEXT NOT NULL,
                    `annotationId` TEXT NOT NULL,
                    `rootCommentId` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`threadId`),
                    FOREIGN KEY(`annotationId`) REFERENCES `annotations`(`annotationId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_comment_threads_annotationId` ON `comment_threads` (`annotationId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `comments` (
                    `commentId` TEXT NOT NULL,
                    `threadId` TEXT NOT NULL,
                    `parentCommentId` TEXT,
                    `body` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`commentId`),
                    FOREIGN KEY(`threadId`) REFERENCES `comment_threads`(`threadId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_comments_threadId` ON `comments` (`threadId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_comments_parentCommentId` ON `comments` (`parentCommentId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `tags` (
                    `tagId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `normalizedName` TEXT NOT NULL,
                    `colorArgb` INTEGER,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`tagId`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_normalizedName` ON `tags` (`normalizedName`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `annotation_tags` (
                    `annotationId` TEXT NOT NULL,
                    `tagId` TEXT NOT NULL,
                    PRIMARY KEY(`annotationId`, `tagId`),
                    FOREIGN KEY(`annotationId`) REFERENCES `annotations`(`annotationId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`tagId`) REFERENCES `tags`(`tagId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotation_tags_tagId` ON `annotation_tags` (`tagId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `collections` (
                    `collectionId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `description` TEXT,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`collectionId`)
                )
                """.trimIndent()
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `collection_items` (
                    `collectionId` TEXT NOT NULL,
                    `annotationId` TEXT NOT NULL,
                    PRIMARY KEY(`collectionId`, `annotationId`),
                    FOREIGN KEY(`collectionId`) REFERENCES `collections`(`collectionId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`annotationId`) REFERENCES `annotations`(`annotationId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_collection_items_annotationId` ON `collection_items` (`annotationId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `annotation_relations` (
                    `relationId` TEXT NOT NULL,
                    `fromType` TEXT NOT NULL,
                    `fromId` TEXT NOT NULL,
                    `relation` TEXT NOT NULL,
                    `toType` TEXT NOT NULL,
                    `toId` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`relationId`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotation_relations_fromId` ON `annotation_relations` (`fromId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotation_relations_toId` ON `annotation_relations` (`toId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `note_categories` (
                    `categoryId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `colorArgb` INTEGER,
                    `sortOrder` INTEGER NOT NULL,
                    PRIMARY KEY(`categoryId`)
                )
                """.trimIndent()
            )

            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS `research_fts` USING fts4(
                    `annotationId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `body` TEXT NOT NULL,
                    `quote` TEXT NOT NULL,
                    `tags` TEXT NOT NULL,
                    `documentTitle` TEXT NOT NULL
                )
                """.trimIndent()
            )
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `vocabulary_captures` (
                    `captureId` TEXT NOT NULL,
                    `surfaceForm` TEXT NOT NULL,
                    `lemma` TEXT NOT NULL,
                    `normalizedLemma` TEXT NOT NULL,
                    `sourceLanguage` TEXT NOT NULL,
                    `targetLanguage` TEXT NOT NULL,
                    `selectedSenseId` TEXT,
                    `contextualMeaning` TEXT NOT NULL,
                    `sourceSentence` TEXT NOT NULL,
                    `translatedSentence` TEXT,
                    `documentId` TEXT NOT NULL,
                    `documentRevision` INTEGER NOT NULL,
                    `pageIndex` INTEGER NOT NULL,
                    `documentAnchorId` TEXT,
                    `alternativeMeaningsJson` TEXT NOT NULL,
                    `selectedSynonymsJson` TEXT NOT NULL,
                    `pronunciationIpa` TEXT,
                    `provenanceJson` TEXT NOT NULL,
                    `savedAt` INTEGER NOT NULL,
                    `schemaVersion` INTEGER NOT NULL,
                    PRIMARY KEY(`captureId`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_vocabulary_captures_lemma` ON `vocabulary_captures` (`lemma`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_vocabulary_captures_documentId` ON `vocabulary_captures` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_vocabulary_captures_savedAt` ON `vocabulary_captures` (`savedAt`)")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `word_lookup_history` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `surfaceForm` TEXT NOT NULL,
                    `normalizedLemma` TEXT NOT NULL,
                    `language` TEXT NOT NULL,
                    `documentId` TEXT,
                    `pageIndex` INTEGER NOT NULL,
                    `sourceSentence` TEXT,
                    `lookedUpAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_lookup_history_documentId` ON `word_lookup_history` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_lookup_history_lookedUpAt` ON `word_lookup_history` (`lookedUpAt`)")
        }
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `vocabulary_reviews` (`captureId` TEXT NOT NULL, `dueAt` INTEGER NOT NULL, `intervalDays` INTEGER NOT NULL, `repetitions` INTEGER NOT NULL, `ease` REAL NOT NULL, `lapses` INTEGER NOT NULL, `lastReviewedAt` INTEGER, PRIMARY KEY(`captureId`), FOREIGN KEY(`captureId`) REFERENCES `vocabulary_captures`(`captureId`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_vocabulary_reviews_dueAt` ON `vocabulary_reviews` (`dueAt`)")
        }
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `scheduler_presets` (
                    `presetId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `schedulerVersion` TEXT NOT NULL,
                    `parametersVersion` TEXT NOT NULL,
                    `parametersJson` TEXT NOT NULL,
                    `desiredRetention` REAL NOT NULL,
                    `newCardsPerDay` INTEGER NOT NULL,
                    `maxReviewsPerDay` INTEGER NOT NULL,
                    `maxIntervalDays` INTEGER NOT NULL,
                    `learningStepsSecondsJson` TEXT NOT NULL,
                    `relearningStepsSecondsJson` TEXT NOT NULL,
                    `enableFuzzing` INTEGER NOT NULL,
                    `reviewOrder` TEXT NOT NULL,
                    `buryNewSiblings` INTEGER NOT NULL,
                    `buryReviewSiblings` INTEGER NOT NULL,
                    `dayStartHour` INTEGER NOT NULL,
                    `isDefault` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`presetId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `learning_decks` (
                    `deckId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `schedulerPresetId` TEXT NOT NULL,
                    `documentId` TEXT,
                    `academicDomain` TEXT,
                    `archived` INTEGER NOT NULL,
                    `isDefault` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`deckId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_decks_documentId` ON `learning_decks` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_decks_archived` ON `learning_decks` (`archived`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `learning_notes` (
                    `noteId` TEXT NOT NULL,
                    `sourceVocabularyCaptureId` TEXT,
                    `lemma` TEXT NOT NULL,
                    `normalizedLemma` TEXT NOT NULL,
                    `surfaceForm` TEXT NOT NULL,
                    `sourceLanguage` TEXT NOT NULL,
                    `targetLanguage` TEXT NOT NULL,
                    `partOfSpeech` TEXT,
                    `lexicalSenseId` TEXT,
                    `contextualMeaning` TEXT NOT NULL,
                    `alternativeMeaningsJson` TEXT NOT NULL,
                    `synonymsJson` TEXT NOT NULL,
                    `sourceSentence` TEXT NOT NULL,
                    `translatedSentence` TEXT,
                    `additionalExamplesJson` TEXT NOT NULL,
                    `grammarNote` TEXT,
                    `pronunciationIpa` TEXT,
                    `pronunciationMetadataJson` TEXT NOT NULL,
                    `documentId` TEXT,
                    `documentTitleSnapshot` TEXT,
                    `documentRevision` INTEGER NOT NULL,
                    `documentAnchorId` TEXT,
                    `pageIndex` INTEGER NOT NULL,
                    `academicDomain` TEXT,
                    `tagsJson` TEXT NOT NULL,
                    `providerProvenanceJson` TEXT NOT NULL,
                    `userEditedFieldsJson` TEXT NOT NULL,
                    `extractionMethod` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    `schemaVersion` INTEGER NOT NULL,
                    PRIMARY KEY(`noteId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_notes_sourceVocabularyCaptureId` ON `learning_notes` (`sourceVocabularyCaptureId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_notes_normalizedLemma` ON `learning_notes` (`normalizedLemma`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_notes_documentId` ON `learning_notes` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_notes_lexicalSenseId` ON `learning_notes` (`lexicalSenseId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_notes_academicDomain` ON `learning_notes` (`academicDomain`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_notes_updatedAt` ON `learning_notes` (`updatedAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `learning_card_templates` (
                    `templateId` TEXT NOT NULL,
                    `cardType` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `frontTemplate` TEXT NOT NULL,
                    `backTemplate` TEXT NOT NULL,
                    `enabled` INTEGER NOT NULL,
                    `isBuiltIn` INTEGER NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`templateId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_card_templates_cardType` ON `learning_card_templates` (`cardType`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `study_cards` (
                    `cardId` TEXT NOT NULL,
                    `learningNoteId` TEXT NOT NULL,
                    `cardType` TEXT NOT NULL,
                    `templateId` TEXT NOT NULL,
                    `deckId` TEXT NOT NULL,
                    `siblingGroupId` TEXT NOT NULL,
                    `frontConfigJson` TEXT NOT NULL,
                    `backConfigJson` TEXT NOT NULL,
                    `active` INTEGER NOT NULL,
                    `suspended` INTEGER NOT NULL,
                    `buriedUntilStudyDay` TEXT,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`cardId`),
                    FOREIGN KEY(`learningNoteId`) REFERENCES `learning_notes`(`noteId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_cards_learningNoteId` ON `study_cards` (`learningNoteId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_cards_deckId` ON `study_cards` (`deckId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_cards_siblingGroupId` ON `study_cards` (`siblingGroupId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_cards_cardType` ON `study_cards` (`cardType`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_cards_deckId_active_suspended` ON `study_cards` (`deckId`, `active`, `suspended`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `card_scheduling_states` (
                    `cardId` TEXT NOT NULL,
                    `schedulerVersion` TEXT NOT NULL,
                    `schedulerPresetId` TEXT NOT NULL,
                    `stability` REAL,
                    `difficulty` REAL,
                    `learningStep` INTEGER,
                    `lastReviewAt` INTEGER,
                    `dueAt` INTEGER NOT NULL,
                    `scheduledIntervalMs` INTEGER NOT NULL,
                    `reviewCount` INTEGER NOT NULL,
                    `lapseCount` INTEGER NOT NULL,
                    `learningState` TEXT NOT NULL,
                    `schedulerSpecificStateJson` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`cardId`),
                    FOREIGN KEY(`cardId`) REFERENCES `study_cards`(`cardId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_scheduling_states_dueAt` ON `card_scheduling_states` (`dueAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_scheduling_states_learningState` ON `card_scheduling_states` (`learningState`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_scheduling_states_schedulerPresetId` ON `card_scheduling_states` (`schedulerPresetId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_scheduling_states_learningState_dueAt` ON `card_scheduling_states` (`learningState`, `dueAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `review_events` (
                    `eventId` TEXT NOT NULL,
                    `cardId` TEXT NOT NULL,
                    `sessionId` TEXT NOT NULL,
                    `grade` TEXT NOT NULL,
                    `reviewedAt` INTEGER NOT NULL,
                    `studyDay` TEXT NOT NULL,
                    `timeZoneId` TEXT NOT NULL,
                    `previousDueAt` INTEGER NOT NULL,
                    `newDueAt` INTEGER NOT NULL,
                    `schedulerVersion` TEXT NOT NULL,
                    `parametersVersion` TEXT NOT NULL,
                    `previousStateSnapshotJson` TEXT NOT NULL,
                    `resultingStateSnapshotJson` TEXT NOT NULL,
                    `responseDurationMs` INTEGER,
                    `undone` INTEGER NOT NULL,
                    `eventVersion` INTEGER NOT NULL,
                    PRIMARY KEY(`eventId`),
                    FOREIGN KEY(`cardId`) REFERENCES `study_cards`(`cardId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_events_cardId` ON `review_events` (`cardId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_events_sessionId` ON `review_events` (`sessionId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_events_reviewedAt` ON `review_events` (`reviewedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_events_studyDay` ON `review_events` (`studyDay`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_events_cardId_reviewedAt` ON `review_events` (`cardId`, `reviewedAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `study_sessions` (
                    `sessionId` TEXT NOT NULL,
                    `deckId` TEXT,
                    `mode` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `studyDay` TEXT NOT NULL,
                    `timeZoneId` TEXT NOT NULL,
                    `queueCardIdsJson` TEXT NOT NULL,
                    `currentIndex` INTEGER NOT NULL,
                    `completedCardIdsJson` TEXT NOT NULL,
                    `newCardsLimit` INTEGER NOT NULL,
                    `reviewCardsLimit` INTEGER NOT NULL,
                    `newCardsSeen` INTEGER NOT NULL,
                    `reviewsCompleted` INTEGER NOT NULL,
                    `againCount` INTEGER NOT NULL,
                    `hardCount` INTEGER NOT NULL,
                    `goodCount` INTEGER NOT NULL,
                    `easyCount` INTEGER NOT NULL,
                    `startedAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    `endedAt` INTEGER,
                    PRIMARY KEY(`sessionId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_sessions_status` ON `study_sessions` (`status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_sessions_deckId` ON `study_sessions` (`deckId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_sessions_startedAt` ON `study_sessions` (`startedAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `practice_attempts` (
                    `attemptId` TEXT NOT NULL,
                    `cardId` TEXT,
                    `learningNoteId` TEXT NOT NULL,
                    `mode` TEXT NOT NULL,
                    `userResponse` TEXT,
                    `expectedAnswer` TEXT NOT NULL,
                    `evaluatorMatch` TEXT NOT NULL,
                    `userAcceptedCorrect` INTEGER,
                    `durationMs` INTEGER,
                    `attemptedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`attemptId`),
                    FOREIGN KEY(`learningNoteId`) REFERENCES `learning_notes`(`noteId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_practice_attempts_learningNoteId` ON `practice_attempts` (`learningNoteId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_practice_attempts_cardId` ON `practice_attempts` (`cardId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_practice_attempts_mode` ON `practice_attempts` (`mode`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_practice_attempts_attemptedAt` ON `practice_attempts` (`attemptedAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `learning_settings` (
                    `settingsId` TEXT NOT NULL,
                    `defaultPresetId` TEXT NOT NULL,
                    `defaultDeckId` TEXT NOT NULL,
                    `gradingOnboardingSeen` INTEGER NOT NULL,
                    `remindersEnabled` INTEGER NOT NULL,
                    `reminderHour` INTEGER NOT NULL,
                    `reminderMinute` INTEGER NOT NULL,
                    `quietHoursStartHour` INTEGER NOT NULL,
                    `quietHoursEndHour` INTEGER NOT NULL,
                    `reminderFrequencyDays` INTEGER NOT NULL,
                    `reminderMinDueCards` INTEGER NOT NULL,
                    `reminderLanguage` TEXT NOT NULL,
                    `lastReminderSentStudyDay` TEXT,
                    `ttsSpeechRate` REAL NOT NULL,
                    `ttsPreferredVoiceEn` TEXT,
                    `ttsPreferredVoiceTr` TEXT,
                    `spenStylusOnlyDefault` INTEGER NOT NULL,
                    `offlineOnlyStudyMode` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`settingsId`)
                )
                """.trimIndent(),
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
}
