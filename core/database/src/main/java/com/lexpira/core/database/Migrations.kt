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

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Rebuild ai_response_cache to replace UNIQUE(requestHash) with UNIQUE(requestHash, documentId)
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ai_response_cache_new` (
                    `cacheId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `documentId` TEXT,
                    `provider` TEXT NOT NULL,
                    `model` TEXT NOT NULL,
                    `requestHash` TEXT NOT NULL,
                    `contextHash` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `response` TEXT NOT NULL,
                    `responseLanguage` TEXT
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `ai_response_cache_new` (
                    `cacheId`, `documentId`, `provider`, `model`, `requestHash`,
                    `contextHash`, `createdAt`, `response`, `responseLanguage`
                )
                SELECT
                    `cacheId`, `documentId`, `provider`, `model`, `requestHash`,
                    `contextHash`, `createdAt`, `response`, `responseLanguage`
                FROM `ai_response_cache`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `ai_response_cache`")
            db.execSQL("ALTER TABLE `ai_response_cache_new` RENAME TO `ai_response_cache`")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_response_cache_requestHash_documentId` ON `ai_response_cache` (`requestHash`, `documentId`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_ai_response_cache_documentId` ON `ai_response_cache` (`documentId`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `document_bookmarks` (
                    `bookmarkId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `pageIndex` INTEGER NOT NULL,
                    `pageOffsetFraction` REAL NOT NULL,
                    `label` TEXT NOT NULL,
                    `colorArgb` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`bookmarkId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_document_bookmarks_documentId` ON `document_bookmarks` (`documentId`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_document_bookmarks_documentId_pageIndex` ON `document_bookmarks` (`documentId`, `pageIndex`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `document_toc_cache` (
                    `documentId` TEXT NOT NULL,
                    `contentHash` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `entriesJson` TEXT NOT NULL,
                    `extractedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`documentId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `reading_sessions` (
                    `sessionId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `startedAt` INTEGER NOT NULL,
                    `endedAt` INTEGER NOT NULL,
                    `durationMs` INTEGER NOT NULL,
                    `pagesRead` INTEGER NOT NULL,
                    `startPage` INTEGER NOT NULL,
                    `endPage` INTEGER NOT NULL,
                    PRIMARY KEY(`sessionId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_reading_sessions_documentId` ON `reading_sessions` (`documentId`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_reading_sessions_startedAt` ON `reading_sessions` (`startedAt`)",
            )
        }
    }

    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `document_metadata` (
                    `documentId` TEXT NOT NULL,
                    `displayTitle` TEXT,
                    `authorsJson` TEXT NOT NULL,
                    `publicationYear` INTEGER,
                    `venue` TEXT,
                    `volume` TEXT,
                    `issue` TEXT,
                    `pages` TEXT,
                    `doi` TEXT,
                    `arxivId` TEXT,
                    `isbn` TEXT,
                    `citekey` TEXT,
                    `abstractText` TEXT,
                    `readingStatus` TEXT NOT NULL,
                    `pinned` INTEGER NOT NULL,
                    `domainHint` TEXT,
                    `metadataSource` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`documentId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_metadata_readingStatus` ON `document_metadata` (`readingStatus`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_metadata_pinned` ON `document_metadata` (`pinned`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_metadata_citekey` ON `document_metadata` (`citekey`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_metadata_doi` ON `document_metadata` (`doi`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_metadata_arxivId` ON `document_metadata` (`arxivId`)")

            // Backfill existing documents with lossless default reading status derived from reading_positions.
            db.execSQL(
                """
                INSERT OR IGNORE INTO `document_metadata` (
                    `documentId`, `displayTitle`, `authorsJson`, `publicationYear`, `venue`,
                    `volume`, `issue`, `pages`, `doi`, `arxivId`, `isbn`, `citekey`, `abstractText`,
                    `readingStatus`, `pinned`, `domainHint`, `metadataSource`, `updatedAt`
                )
                SELECT
                    d.`documentId`,
                    NULL,
                    '[]',
                    NULL,
                    NULL,
                    NULL,
                    NULL,
                    NULL,
                    NULL,
                    NULL,
                    NULL,
                    NULL,
                    NULL,
                    CASE
                        WHEN d.`pageCount` > 0 AND p.`pageIndex` IS NOT NULL AND (p.`pageIndex` + COALESCE(p.`pageOffsetFraction`, 0.0)) >= (d.`pageCount` - 0.5) THEN 'COMPLETED'
                        WHEN p.`pageIndex` IS NOT NULL AND (p.`pageIndex` > 0 OR COALESCE(p.`pageOffsetFraction`, 0.0) > 0.01) THEN 'READING'
                        ELSE 'TO_READ'
                    END,
                    0,
                    NULL,
                    'PDF_INFO',
                    d.`lastOpenedAt`
                FROM `documents` d
                LEFT JOIN `reading_positions` p ON d.`documentId` = p.`documentId`
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `library_shelves` (
                    `shelfId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `description` TEXT,
                    `colorArgb` INTEGER,
                    `sortOrder` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`shelfId`)
                )
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `shelf_documents` (
                    `shelfId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    PRIMARY KEY(`shelfId`, `documentId`),
                    FOREIGN KEY(`shelfId`) REFERENCES `library_shelves`(`shelfId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_shelf_documents_documentId` ON `shelf_documents` (`documentId`)")
        }
    }

    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Rebuild `annotations` so `documentId` is nullable for standalone synthesis notes,
            // preserving all existing annotations, anchors, comments, tag assignments, and collection memberships.
            // Note: Room runs migrations before `PRAGMA foreign_keys = ON`, so replacing `annotations`
            // directly without renaming the old table preserves child FK definitions and all child rows.
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `annotations_new` (
                    `annotationId` TEXT NOT NULL,
                    `documentId` TEXT,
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
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `annotations_new` (
                    `annotationId`, `documentId`, `documentRevision`, `type`, `authorLocalId`,
                    `colorArgb`, `opacity`, `title`, `content`, `payloadJson`,
                    `createdAt`, `updatedAt`, `deletedAt`, `annotationVersion`
                )
                SELECT
                    `annotationId`, `documentId`, `documentRevision`, `type`, `authorLocalId`,
                    `colorArgb`, `opacity`, `title`, `content`, `payloadJson`,
                    `createdAt`, `updatedAt`, `deletedAt`, `annotationVersion`
                FROM `annotations`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `annotations`")
            db.execSQL("ALTER TABLE `annotations_new` RENAME TO `annotations`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotations_documentId` ON `annotations` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotations_documentId_deletedAt` ON `annotations` (`documentId`, `deletedAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `figure_excerpts` (
                    `excerptId` TEXT NOT NULL,
                    `documentId` TEXT,
                    `documentTitleSnapshot` TEXT NOT NULL,
                    `pageIndex` INTEGER NOT NULL,
                    `cropRectJson` TEXT NOT NULL,
                    `imageFileName` TEXT NOT NULL,
                    `caption` TEXT NOT NULL,
                    `ocrText` TEXT,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`excerptId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_figure_excerpts_documentId` ON `figure_excerpts` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_figure_excerpts_createdAt` ON `figure_excerpts` (`createdAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `synthesis_matrices` (
                    `matrixId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `description` TEXT,
                    `collectionId` TEXT,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`matrixId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_synthesis_matrices_collectionId` ON `synthesis_matrices` (`collectionId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_synthesis_matrices_updatedAt` ON `synthesis_matrices` (`updatedAt`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `matrix_columns` (
                    `columnId` TEXT NOT NULL,
                    `matrixId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    `columnType` TEXT NOT NULL,
                    PRIMARY KEY(`columnId`),
                    FOREIGN KEY(`matrixId`) REFERENCES `synthesis_matrices`(`matrixId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_matrix_columns_matrixId` ON `matrix_columns` (`matrixId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_matrix_columns_matrixId_sortOrder` ON `matrix_columns` (`matrixId`, `sortOrder`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `matrix_cells` (
                    `cellId` TEXT NOT NULL,
                    `matrixId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `columnId` TEXT NOT NULL,
                    `content` TEXT NOT NULL,
                    `linkedAnnotationIdsJson` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`cellId`),
                    FOREIGN KEY(`matrixId`) REFERENCES `synthesis_matrices`(`matrixId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`columnId`) REFERENCES `matrix_columns`(`columnId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_matrix_cells_matrixId` ON `matrix_cells` (`matrixId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_matrix_cells_columnId` ON `matrix_cells` (`columnId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_matrix_cells_documentId` ON `matrix_cells` (`documentId`)")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_matrix_cells_matrixId_documentId_columnId` ON `matrix_cells` (`matrixId`, `documentId`, `columnId`)",
            )
        }
    }

    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Phase 6: Extend learning_notes for non-lexical cards (concepts, cloze passages, formulas, image occlusion)
            // and research annotation provenance.
            db.execSQL("ALTER TABLE `learning_notes` ADD COLUMN `noteKind` TEXT NOT NULL DEFAULT 'VOCABULARY'")
            db.execSQL("ALTER TABLE `learning_notes` ADD COLUMN `promptFront` TEXT")
            db.execSQL("ALTER TABLE `learning_notes` ADD COLUMN `answerBack` TEXT")
            db.execSQL("ALTER TABLE `learning_notes` ADD COLUMN `formulaLatex` TEXT")
            db.execSQL("ALTER TABLE `learning_notes` ADD COLUMN `imageExcerptId` TEXT")
            db.execSQL("ALTER TABLE `learning_notes` ADD COLUMN `occlusionMasksJson` TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE `learning_notes` ADD COLUMN `sourceAnnotationId` TEXT")

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_notes_noteKind` ON `learning_notes` (`noteKind`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_notes_imageExcerptId` ON `learning_notes` (`imageExcerptId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_notes_sourceAnnotationId` ON `learning_notes` (`sourceAnnotationId`)")

            // Unified tag bridge between `learning_notes` and Research `tags`.
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `learning_note_tags` (
                    `noteId` TEXT NOT NULL,
                    `tagId` TEXT NOT NULL,
                    PRIMARY KEY(`noteId`, `tagId`),
                    FOREIGN KEY(`noteId`) REFERENCES `learning_notes`(`noteId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`tagId`) REFERENCES `tags`(`tagId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_learning_note_tags_tagId` ON `learning_note_tags` (`tagId`)")

            // Losslessly backfill existing learning_notes.tagsJson into unified `tags` + `learning_note_tags`.
            val existingTagIdsByNormalized = HashMap<String, String>()
            db.query("SELECT `tagId`, `normalizedName` FROM `tags`").use { cursor ->
                while (cursor.moveToNext()) {
                    existingTagIdsByNormalized[cursor.getString(1)] = cursor.getString(0)
                }
            }
            val whitespaceRegex = Regex("\\s+")
            db.query(
                "SELECT `noteId`, `tagsJson`, `createdAt` FROM `learning_notes` WHERE `tagsJson` IS NOT NULL AND `tagsJson` != '' AND `tagsJson` != '[]'",
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val noteId = cursor.getString(0)
                    val tagsJson = cursor.getString(1) ?: continue
                    val createdAt = cursor.getLong(2)
                    val array = try {
                        org.json.JSONArray(tagsJson)
                    } catch (_: Exception) {
                        continue
                    }
                    for (i in 0 until array.length()) {
                        val rawTag = array.optString(i, "")
                        val display = rawTag.trim().replace(whitespaceRegex, " ")
                        if (display.isEmpty()) continue
                        val normalized = java.text.Normalizer.normalize(display, java.text.Normalizer.Form.NFKC)
                            .lowercase(java.util.Locale.ROOT)
                        val tagId = existingTagIdsByNormalized[normalized] ?: run {
                            val newTagId = "tag-${java.util.UUID.randomUUID()}"
                            db.execSQL(
                                "INSERT OR IGNORE INTO `tags` (`tagId`, `name`, `normalizedName`, `colorArgb`, `createdAt`) VALUES (?, ?, ?, NULL, ?)",
                                arrayOf<Any?>(newTagId, display, normalized, createdAt),
                            )
                            val resolved = db.query(
                                "SELECT `tagId` FROM `tags` WHERE `normalizedName` = ?",
                                arrayOf(normalized),
                            ).use { tc ->
                                if (tc.moveToFirst()) tc.getString(0) else newTagId
                            }
                            existingTagIdsByNormalized[normalized] = resolved
                            resolved
                        }
                        db.execSQL(
                            "INSERT OR IGNORE INTO `learning_note_tags` (`noteId`, `tagId`) VALUES (?, ?)",
                            arrayOf<Any?>(noteId, tagId),
                        )
                    }
                }
            }

            // Incremental reading queue for TO_REVIEW / QUESTION notes and academic passages.
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `incremental_reading_items` (
                    `itemId` TEXT NOT NULL,
                    `documentId` TEXT,
                    `documentTitleSnapshot` TEXT NOT NULL,
                    `annotationId` TEXT,
                    `pageIndex` INTEGER NOT NULL,
                    `excerptText` TEXT NOT NULL,
                    `priority` INTEGER NOT NULL,
                    `stability` REAL NOT NULL,
                    `difficulty` REAL NOT NULL,
                    `dueAt` INTEGER NOT NULL,
                    `lastReviewedAt` INTEGER,
                    `status` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`itemId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_incremental_reading_items_status` ON `incremental_reading_items` (`status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_incremental_reading_items_dueAt` ON `incremental_reading_items` (`dueAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_incremental_reading_items_documentId` ON `incremental_reading_items` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_incremental_reading_items_annotationId` ON `incremental_reading_items` (`annotationId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_incremental_reading_items_status_dueAt` ON `incremental_reading_items` (`status`, `dueAt`)")
        }
    }

    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `document_revisions` (
                    `revisionId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `parentRevisionId` TEXT,
                    `revisionNumber` INTEGER NOT NULL,
                    `sourceFingerprint` TEXT NOT NULL,
                    `outputFingerprint` TEXT,
                    `operationSummary` TEXT NOT NULL,
                    `pageIdentityMapJson` TEXT NOT NULL,
                    `workingFileName` TEXT,
                    `exportLocation` TEXT,
                    `revisionState` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`revisionId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_revisions_documentId` ON `document_revisions` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_revisions_documentId_revisionNumber` ON `document_revisions` (`documentId`, `revisionNumber`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_revisions_documentId_revisionState` ON `document_revisions` (`documentId`, `revisionState`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `document_page_identities` (
                    `identityId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `revisionId` TEXT NOT NULL,
                    `stablePageId` TEXT NOT NULL,
                    `currentPageIndex` INTEGER NOT NULL,
                    `sourcePageId` TEXT,
                    `sourceDocumentId` TEXT,
                    `pageFingerprint` TEXT NOT NULL,
                    `rotationDegrees` INTEGER NOT NULL,
                    `deleted` INTEGER NOT NULL,
                    PRIMARY KEY(`identityId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`revisionId`) REFERENCES `document_revisions`(`revisionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_page_identities_documentId` ON `document_page_identities` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_page_identities_revisionId` ON `document_page_identities` (`revisionId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_page_identities_documentId_revisionId_currentPageIndex` ON `document_page_identities` (`documentId`, `revisionId`, `currentPageIndex`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_document_page_identities_documentId_stablePageId` ON `document_page_identities` (`documentId`, `stablePageId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `pdf_edit_sessions` (
                    `sessionId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `sourceRevisionId` TEXT NOT NULL,
                    `workingRevisionId` TEXT NOT NULL,
                    `workingFileName` TEXT NOT NULL,
                    `dirty` INTEGER NOT NULL,
                    `state` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`sessionId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_edit_sessions_documentId` ON `pdf_edit_sessions` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_edit_sessions_documentId_state` ON `pdf_edit_sessions` (`documentId`, `state`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `pdf_pending_operations` (
                    `operationId` TEXT NOT NULL,
                    `sessionId` TEXT NOT NULL,
                    `sequenceNumber` INTEGER NOT NULL,
                    `operationType` TEXT NOT NULL,
                    `targetRevisionId` TEXT NOT NULL,
                    `targetStablePageId` TEXT,
                    `payloadJson` TEXT NOT NULL,
                    `undoPayloadJson` TEXT,
                    `status` TEXT NOT NULL,
                    `errorMessage` TEXT,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`operationId`),
                    FOREIGN KEY(`sessionId`) REFERENCES `pdf_edit_sessions`(`sessionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_pending_operations_sessionId` ON `pdf_pending_operations` (`sessionId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_pending_operations_sessionId_sequenceNumber` ON `pdf_pending_operations` (`sessionId`, `sequenceNumber`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `imported_pdf_annotations` (
                    `importId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `revisionId` TEXT NOT NULL,
                    `pdfAnnotationName` TEXT,
                    `pdfFingerprint` TEXT NOT NULL,
                    `pdfSubtype` TEXT NOT NULL,
                    `pageIndex` INTEGER NOT NULL,
                    `stablePageId` TEXT,
                    `lexpiraAnnotationId` TEXT,
                    `lexpiraInkStrokeId` TEXT,
                    `portability` TEXT NOT NULL,
                    `preservedRaw` INTEGER NOT NULL,
                    `importedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`importId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_imported_pdf_annotations_documentId` ON `imported_pdf_annotations` (`documentId`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_imported_pdf_annotations_documentId_pdfFingerprint` ON `imported_pdf_annotations` (`documentId`, `pdfFingerprint`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_imported_pdf_annotations_lexpiraAnnotationId` ON `imported_pdf_annotations` (`lexpiraAnnotationId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_imported_pdf_annotations_lexpiraInkStrokeId` ON `imported_pdf_annotations` (`lexpiraInkStrokeId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ocr_page_cache` (
                    `cacheKey` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `revisionId` TEXT NOT NULL,
                    `stablePageId` TEXT,
                    `pageIndex` INTEGER NOT NULL,
                    `languageTag` TEXT NOT NULL,
                    `extractedText` TEXT NOT NULL,
                    `wordsJson` TEXT NOT NULL,
                    `averageConfidence` REAL,
                    `readingOrderMode` TEXT NOT NULL,
                    `userCorrected` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`cacheKey`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ocr_page_cache_documentId` ON `ocr_page_cache` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ocr_page_cache_documentId_revisionId_pageIndex` ON `ocr_page_cache` (`documentId`, `revisionId`, `pageIndex`)")

            // Lossless backfill: create an ORIGINAL revision and stable page identities for every existing document.
            db.query(
                "SELECT `documentId`, `pageCount`, `contentHash`, `documentRevision`, `addedAt` FROM `documents`",
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0)
                    val pageCount = cursor.getInt(1).coerceAtLeast(0)
                    val contentHash = if (cursor.isNull(2)) "" else cursor.getString(2).orEmpty()
                    val docRev = cursor.getInt(3)
                    val addedAt = cursor.getLong(4)
                    val revisionId = "rev-orig-$docId"

                    db.execSQL(
                        """
                        INSERT OR IGNORE INTO `document_revisions` (
                            `revisionId`, `documentId`, `parentRevisionId`, `revisionNumber`,
                            `sourceFingerprint`, `outputFingerprint`, `operationSummary`,
                            `pageIdentityMapJson`, `workingFileName`, `exportLocation`,
                            `revisionState`, `createdAt`
                        ) VALUES (?, ?, NULL, ?, ?, ?, 'Original imported document', '{}', NULL, NULL, 'ORIGINAL', ?)
                        """.trimIndent(),
                        arrayOf<Any?>(
                            revisionId,
                            docId,
                            docRev,
                            contentHash,
                            contentHash.ifEmpty { null },
                            addedAt,
                        ),
                    )
                    for (pageIndex in 0 until pageCount) {
                        val stablePageId = "pg-$docId-$pageIndex"
                        val identityId = "$revisionId:$stablePageId"
                        db.execSQL(
                            """
                            INSERT OR IGNORE INTO `document_page_identities` (
                                `identityId`, `documentId`, `revisionId`, `stablePageId`,
                                `currentPageIndex`, `sourcePageId`, `sourceDocumentId`,
                                `pageFingerprint`, `rotationDegrees`, `deleted`
                            ) VALUES (?, ?, ?, ?, ?, NULL, ?, '', 0, 0)
                            """.trimIndent(),
                            arrayOf<Any?>(
                                identityId,
                                docId,
                                revisionId,
                                stablePageId,
                                pageIndex,
                                docId,
                            ),
                        )
                    }
                }
            }
        }
    }

    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS `pdf_page_fts` USING FTS4(
                    `documentId` TEXT NOT NULL,
                    `revisionId` TEXT NOT NULL,
                    `stablePageId` TEXT NOT NULL,
                    `pageIndex` TEXT NOT NULL,
                    `documentTitle` TEXT NOT NULL,
                    `pageText` TEXT NOT NULL,
                    `sourceType` TEXT NOT NULL
                )
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `pdf_index_status` (
                    `documentId` TEXT NOT NULL,
                    `revisionId` TEXT NOT NULL,
                    `indexedPages` INTEGER NOT NULL,
                    `totalPages` INTEGER NOT NULL,
                    `chunkCount` INTEGER NOT NULL,
                    `status` TEXT NOT NULL,
                    `lastError` TEXT,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`documentId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_index_status_status` ON `pdf_index_status` (`status`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_index_status_revisionId` ON `pdf_index_status` (`revisionId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ai_provider_connections` (
                    `connectionId` TEXT NOT NULL,
                    `definitionId` TEXT NOT NULL,
                    `displayName` TEXT NOT NULL,
                    `baseUrl` TEXT NOT NULL,
                    `protocol` TEXT NOT NULL,
                    `authScheme` TEXT NOT NULL,
                    `isLocal` INTEGER NOT NULL,
                    `allowCleartextLan` INTEGER NOT NULL,
                    `enabled` INTEGER NOT NULL,
                    `requiresApiKey` INTEGER NOT NULL,
                    `defaultModelId` TEXT,
                    `defaultEmbeddingModelId` TEXT,
                    `defaultRerankModelId` TEXT,
                    `defaultVisionModelId` TEXT,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`connectionId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_provider_connections_definitionId` ON `ai_provider_connections` (`definitionId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_provider_connections_enabled` ON `ai_provider_connections` (`enabled`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ai_task_routes` (
                    `taskType` TEXT NOT NULL,
                    `connectionId` TEXT NOT NULL,
                    `modelId` TEXT,
                    `fallbackPolicy` TEXT NOT NULL,
                    `enabled` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`taskType`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_task_routes_connectionId` ON `ai_task_routes` (`connectionId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `research_chunks` (
                    `chunkId` TEXT NOT NULL,
                    `documentId` TEXT,
                    `documentRevisionId` TEXT,
                    `sourceType` TEXT NOT NULL,
                    `sourceEntityId` TEXT,
                    `stablePageIdsJson` TEXT NOT NULL,
                    `pageIndicesJson` TEXT NOT NULL,
                    `primaryPageIndex` INTEGER NOT NULL,
                    `sectionId` TEXT,
                    `headingPathJson` TEXT NOT NULL,
                    `text` TEXT NOT NULL,
                    `textStartOffset` INTEGER NOT NULL,
                    `textEndOffset` INTEGER NOT NULL,
                    `sourceTextAnchorId` TEXT,
                    `geometryQuadsJson` TEXT NOT NULL,
                    `extractionMethod` TEXT NOT NULL,
                    `contentHash` TEXT NOT NULL,
                    `chunkingVersion` INTEGER NOT NULL,
                    `language` TEXT,
                    `tokenEstimate` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`chunkId`),
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_research_chunks_documentId` ON `research_chunks` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_research_chunks_documentId_documentRevisionId` ON `research_chunks` (`documentId`, `documentRevisionId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_research_chunks_documentId_primaryPageIndex` ON `research_chunks` (`documentId`, `primaryPageIndex`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_research_chunks_sourceType` ON `research_chunks` (`sourceType`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_research_chunks_sourceEntityId` ON `research_chunks` (`sourceEntityId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_research_chunks_contentHash` ON `research_chunks` (`contentHash`)")

            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS `research_chunks_fts` USING FTS4(
                    `chunkId` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `sourceType` TEXT NOT NULL,
                    `headingText` TEXT NOT NULL,
                    `bodyText` TEXT NOT NULL
                )
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `embedding_profiles` (
                    `profileId` TEXT NOT NULL,
                    `providerConnectionId` TEXT NOT NULL,
                    `modelId` TEXT NOT NULL,
                    `modelRevision` TEXT NOT NULL,
                    `dimensions` INTEGER NOT NULL,
                    `distanceMetric` TEXT NOT NULL,
                    `normalizationMethod` TEXT NOT NULL,
                    `taskEncoding` TEXT NOT NULL,
                    `preprocessingVersion` INTEGER NOT NULL,
                    `active` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_embedding_profiles_providerConnectionId_modelId` ON `embedding_profiles` (`providerConnectionId`, `modelId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_embedding_profiles_active` ON `embedding_profiles` (`active`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `chunk_embeddings` (
                    `embeddingId` TEXT NOT NULL,
                    `profileId` TEXT NOT NULL,
                    `chunkId` TEXT NOT NULL,
                    `documentId` TEXT,
                    `dimensions` INTEGER NOT NULL,
                    `vectorBlob` BLOB NOT NULL,
                    `contentHash` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`embeddingId`),
                    FOREIGN KEY(`profileId`) REFERENCES `embedding_profiles`(`profileId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`chunkId`) REFERENCES `research_chunks`(`chunkId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_chunk_embeddings_profileId_chunkId` ON `chunk_embeddings` (`profileId`, `chunkId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chunk_embeddings_profileId_documentId` ON `chunk_embeddings` (`profileId`, `documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chunk_embeddings_chunkId` ON `chunk_embeddings` (`chunkId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `note_embeddings` (
                    `embeddingId` TEXT NOT NULL,
                    `profileId` TEXT NOT NULL,
                    `annotationId` TEXT NOT NULL,
                    `documentId` TEXT,
                    `dimensions` INTEGER NOT NULL,
                    `vectorBlob` BLOB NOT NULL,
                    `contentHash` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`embeddingId`),
                    FOREIGN KEY(`profileId`) REFERENCES `embedding_profiles`(`profileId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`annotationId`) REFERENCES `annotations`(`annotationId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_note_embeddings_profileId_annotationId` ON `note_embeddings` (`profileId`, `annotationId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_note_embeddings_profileId_documentId` ON `note_embeddings` (`profileId`, `documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_note_embeddings_annotationId` ON `note_embeddings` (`annotationId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `research_concepts` (
                    `conceptId` TEXT NOT NULL,
                    `canonicalName` TEXT NOT NULL,
                    `normalizedName` TEXT NOT NULL,
                    `description` TEXT,
                    `domainHint` TEXT,
                    `extractionMethod` TEXT NOT NULL,
                    `modelProvenance` TEXT,
                    `reviewStatus` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`conceptId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_research_concepts_normalizedName` ON `research_concepts` (`normalizedName`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_research_concepts_reviewStatus` ON `research_concepts` (`reviewStatus`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `concept_occurrences` (
                    `occurrenceId` TEXT NOT NULL,
                    `conceptId` TEXT NOT NULL,
                    `documentId` TEXT,
                    `documentRevisionId` TEXT,
                    `stablePageId` TEXT,
                    `pageIndex` INTEGER NOT NULL,
                    `chunkId` TEXT,
                    `annotationId` TEXT,
                    `relationType` TEXT NOT NULL,
                    `evidenceQuote` TEXT NOT NULL,
                    `confidence` REAL,
                    `extractionMethod` TEXT NOT NULL,
                    `modelProvenance` TEXT,
                    `confirmedByUser` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`occurrenceId`),
                    FOREIGN KEY(`conceptId`) REFERENCES `research_concepts`(`conceptId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`documentId`) REFERENCES `documents`(`documentId`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_occurrences_conceptId` ON `concept_occurrences` (`conceptId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_occurrences_documentId` ON `concept_occurrences` (`documentId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_occurrences_annotationId` ON `concept_occurrences` (`annotationId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_occurrences_chunkId` ON `concept_occurrences` (`chunkId`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ai_usage_metrics` (
                    `metricId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `providerConnectionId` TEXT NOT NULL,
                    `modelId` TEXT NOT NULL,
                    `taskType` TEXT NOT NULL,
                    `requestDurationMs` INTEGER NOT NULL,
                    `timeToFirstTokenMs` INTEGER,
                    `inputTokens` INTEGER,
                    `outputTokens` INTEGER,
                    `estimatedCostUsd` REAL,
                    `errorType` TEXT,
                    `cancelled` INTEGER NOT NULL,
                    `fallbackUsed` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_usage_metrics_providerConnectionId_createdAt` ON `ai_usage_metrics` (`providerConnectionId`, `createdAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_usage_metrics_taskType_createdAt` ON `ai_usage_metrics` (`taskType`, `createdAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_usage_metrics_createdAt` ON `ai_usage_metrics` (`createdAt`)")
        }
    }

    val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sync_changelog` (
                    `changeId` TEXT NOT NULL,
                    `entityType` TEXT NOT NULL,
                    `entityId` TEXT NOT NULL,
                    `operation` TEXT NOT NULL,
                    `payloadJson` TEXT NOT NULL,
                    `hlcTimestamp` TEXT NOT NULL,
                    `deviceId` TEXT NOT NULL,
                    `synced` INTEGER NOT NULL,
                    PRIMARY KEY(`changeId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_changelog_synced_hlcTimestamp` ON `sync_changelog` (`synced`, `hlcTimestamp`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_changelog_entityType_entityId` ON `sync_changelog` (`entityType`, `entityId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_changelog_hlcTimestamp` ON `sync_changelog` (`hlcTimestamp`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sync_peer_state` (
                    `peerId` TEXT NOT NULL,
                    `backendType` TEXT NOT NULL,
                    `endpointUri` TEXT NOT NULL,
                    `lastSyncedAt` INTEGER NOT NULL,
                    `lastMergedClock` TEXT,
                    `status` TEXT NOT NULL,
                    `lastError` TEXT,
                    `remoteCursorsJson` TEXT NOT NULL,
                    PRIMARY KEY(`peerId`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_peer_state_backendType` ON `sync_peer_state` (`backendType`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_peer_state_status` ON `sync_peer_state` (`status`)")
        }
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13,
    )
}
