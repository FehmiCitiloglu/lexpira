package com.lexpira.core.learning.domain

import com.lexpira.core.database.entity.CardSchedulingStateEntity
import com.lexpira.core.database.entity.CardTemplateEntity
import com.lexpira.core.database.entity.IncrementalReadingItemEntity
import com.lexpira.core.database.entity.LearningDeckEntity
import com.lexpira.core.database.entity.LearningNoteEntity
import com.lexpira.core.database.entity.LearningSettingsEntity
import com.lexpira.core.database.entity.PracticeAttemptEntity
import com.lexpira.core.database.entity.ReviewEventEntity
import com.lexpira.core.database.entity.SchedulerPresetEntity
import com.lexpira.core.database.entity.StudyCardEntity
import com.lexpira.core.database.entity.StudySessionEntity
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.learning.scheduler.Fsrs6Parameters
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.ReviewOrder
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.scheduler.SchedulerVersion
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal object LearningEntityMappers {

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun toEntity(p: SchedulerPreset): SchedulerPresetEntity = SchedulerPresetEntity(
        presetId = p.id,
        name = p.name,
        schedulerVersion = p.configuration.schedulerVersion.id,
        parametersVersion = p.configuration.parametersVersion,
        parametersJson = json.encodeToString(p.configuration.parameters),
        desiredRetention = p.configuration.desiredRetention,
        newCardsPerDay = p.configuration.newCardsPerDay,
        maxReviewsPerDay = p.configuration.maxReviewsPerDay,
        maxIntervalDays = p.configuration.maximumIntervalDays,
        learningStepsSecondsJson = json.encodeToString(p.configuration.learningStepsSeconds),
        relearningStepsSecondsJson = json.encodeToString(p.configuration.relearningStepsSeconds),
        enableFuzzing = p.configuration.enableFuzzing,
        reviewOrder = p.configuration.reviewOrder.name,
        buryNewSiblings = p.configuration.buryNewSiblings,
        buryReviewSiblings = p.configuration.buryReviewSiblings,
        dayStartHour = p.configuration.dayStartHour,
        isDefault = p.isDefault,
        createdAt = p.createdAt,
        updatedAt = p.updatedAt,
    )

    fun toDomain(e: SchedulerPresetEntity): SchedulerPreset {
        val version = SchedulerVersion.fromIdOrNull(e.schedulerVersion) ?: SchedulerVersion.FSRS_6_1_0
        val params = runCatching { json.decodeFromString<List<Double>>(e.parametersJson) }
            .getOrDefault(Fsrs6Parameters.defaultsFor(version))
        val learnSteps = runCatching { json.decodeFromString<List<Long>>(e.learningStepsSecondsJson) }
            .getOrDefault(SchedulerConfiguration.DEFAULT_LEARNING_STEPS_SECONDS)
        val relearnSteps = runCatching { json.decodeFromString<List<Long>>(e.relearningStepsSecondsJson) }
            .getOrDefault(SchedulerConfiguration.DEFAULT_RELEARNING_STEPS_SECONDS)
        val order = runCatching { ReviewOrder.valueOf(e.reviewOrder) }.getOrDefault(ReviewOrder.DUE_DATE_ASC)
        return SchedulerPreset(
            id = e.presetId,
            name = e.name,
            configuration = SchedulerConfiguration(
                schedulerVersion = version,
                parametersVersion = e.parametersVersion,
                parameters = params,
                desiredRetention = e.desiredRetention,
                learningStepsSeconds = learnSteps,
                relearningStepsSeconds = relearnSteps,
                maximumIntervalDays = e.maxIntervalDays,
                enableFuzzing = e.enableFuzzing,
                newCardsPerDay = e.newCardsPerDay,
                maxReviewsPerDay = e.maxReviewsPerDay,
                reviewOrder = order,
                buryNewSiblings = e.buryNewSiblings,
                buryReviewSiblings = e.buryReviewSiblings,
                dayStartHour = e.dayStartHour,
            ),
            isDefault = e.isDefault,
            createdAt = e.createdAt,
            updatedAt = e.updatedAt,
        )
    }

    fun toEntity(d: LearningDeck): LearningDeckEntity = LearningDeckEntity(
        deckId = d.id,
        title = d.title,
        description = d.description,
        schedulerPresetId = d.schedulerPresetId,
        documentId = d.documentId,
        academicDomain = d.academicDomain?.name,
        archived = d.archived,
        isDefault = d.isDefault,
        createdAt = d.createdAt,
        updatedAt = d.updatedAt,
    )

    fun toDomain(e: LearningDeckEntity): LearningDeck = LearningDeck(
        id = e.deckId,
        title = e.title,
        description = e.description,
        schedulerPresetId = e.schedulerPresetId,
        documentId = e.documentId,
        academicDomain = e.academicDomain?.let { runCatching { AcademicDomain.valueOf(it) }.getOrNull() },
        archived = e.archived,
        isDefault = e.isDefault,
        createdAt = e.createdAt,
        updatedAt = e.updatedAt,
    )

    fun toEntity(n: LearningNote): LearningNoteEntity = LearningNoteEntity(
        noteId = n.id,
        sourceVocabularyCaptureId = n.sourceVocabularyCaptureId,
        lemma = n.lemma,
        normalizedLemma = n.normalizedLemma,
        surfaceForm = n.surfaceForm,
        sourceLanguage = n.sourceLanguage,
        targetLanguage = n.targetLanguage,
        partOfSpeech = n.partOfSpeech?.name,
        lexicalSenseId = n.lexicalSenseId,
        contextualMeaning = n.contextualMeaning,
        alternativeMeaningsJson = json.encodeToString(n.alternativeMeanings),
        synonymsJson = json.encodeToString(n.synonyms),
        sourceSentence = n.sourceSentence,
        translatedSentence = n.translatedSentence,
        additionalExamplesJson = json.encodeToString(n.additionalExamples),
        grammarNote = n.grammarNote,
        pronunciationIpa = n.pronunciationMetadata.ipa,
        pronunciationMetadataJson = json.encodeToString(n.pronunciationMetadata),
        documentId = n.documentId,
        documentTitleSnapshot = n.documentTitleSnapshot,
        documentRevision = n.documentRevision,
        documentAnchorId = n.documentAnchorId,
        pageIndex = n.pageIndex,
        academicDomain = n.academicDomain?.name,
        tagsJson = json.encodeToString(n.tags),
        providerProvenanceJson = json.encodeToString(n.providerProvenance),
        userEditedFieldsJson = json.encodeToString(n.userEditedFields.toList()),
        extractionMethod = n.extractionMethod.name,
        createdAt = n.createdAt,
        updatedAt = n.updatedAt,
        schemaVersion = n.schemaVersion,
        noteKind = n.noteKind.name,
        promptFront = n.promptFront,
        answerBack = n.answerBack,
        formulaLatex = n.formulaLatex,
        imageExcerptId = n.imageExcerptId,
        occlusionMasksJson = json.encodeToString(n.occlusionMasks),
        sourceAnnotationId = n.sourceAnnotationId,
    )

    fun toDomain(e: LearningNoteEntity, unifiedTagNames: List<String>? = null): LearningNote {
        val pronMeta = runCatching {
            json.decodeFromString<PronunciationMetadata>(e.pronunciationMetadataJson)
        }.getOrElse { PronunciationMetadata(ipa = e.pronunciationIpa) }
        val masks = runCatching {
            json.decodeFromString<List<OcclusionRect>>(e.occlusionMasksJson)
        }.getOrDefault(emptyList())
        return LearningNote(
            id = e.noteId,
            sourceVocabularyCaptureId = e.sourceVocabularyCaptureId,
            lemma = e.lemma,
            normalizedLemma = e.normalizedLemma,
            surfaceForm = e.surfaceForm,
            sourceLanguage = e.sourceLanguage,
            targetLanguage = e.targetLanguage,
            partOfSpeech = e.partOfSpeech?.let { runCatching { PartOfSpeech.valueOf(it) }.getOrNull() },
            lexicalSenseId = e.lexicalSenseId,
            contextualMeaning = e.contextualMeaning,
            alternativeMeanings = decodeList(e.alternativeMeaningsJson),
            synonyms = decodeList(e.synonymsJson),
            sourceSentence = e.sourceSentence,
            translatedSentence = e.translatedSentence,
            additionalExamples = runCatching {
                json.decodeFromString<List<AdditionalExample>>(e.additionalExamplesJson)
            }.getOrDefault(emptyList()),
            grammarNote = e.grammarNote,
            pronunciationMetadata = pronMeta.copy(ipa = pronMeta.ipa ?: e.pronunciationIpa),
            documentId = e.documentId,
            documentTitleSnapshot = e.documentTitleSnapshot,
            documentRevision = e.documentRevision,
            documentAnchorId = e.documentAnchorId,
            pageIndex = e.pageIndex,
            academicDomain = e.academicDomain?.let { runCatching { AcademicDomain.valueOf(it) }.getOrNull() },
            tags = unifiedTagNames ?: decodeList(e.tagsJson),
            providerProvenance = runCatching {
                json.decodeFromString<List<LexicalProvenance>>(e.providerProvenanceJson)
            }.getOrDefault(emptyList()),
            userEditedFields = decodeList(e.userEditedFieldsJson).toSet(),
            extractionMethod = runCatching { NoteExtractionSource.valueOf(e.extractionMethod) }
                .getOrDefault(NoteExtractionSource.EMBEDDED_PDF_TEXT),
            createdAt = e.createdAt,
            updatedAt = e.updatedAt,
            schemaVersion = e.schemaVersion,
            noteKind = runCatching { LearningNoteKind.valueOf(e.noteKind) }
                .getOrDefault(LearningNoteKind.VOCABULARY),
            promptFront = e.promptFront,
            answerBack = e.answerBack,
            formulaLatex = e.formulaLatex,
            imageExcerptId = e.imageExcerptId,
            occlusionMasks = masks,
            sourceAnnotationId = e.sourceAnnotationId,
        )
    }

    fun toEntity(item: IncrementalReadingItem): IncrementalReadingItemEntity = IncrementalReadingItemEntity(
        itemId = item.id,
        documentId = item.documentId,
        documentTitleSnapshot = item.documentTitleSnapshot,
        annotationId = item.annotationId,
        pageIndex = item.pageIndex,
        excerptText = item.excerptText,
        priority = item.priority.coerceIn(1, 100),
        stability = item.stability,
        difficulty = item.difficulty,
        dueAt = item.dueAtMillis,
        lastReviewedAt = item.lastReviewedAtMillis,
        status = item.status.name,
        createdAt = item.createdAtMillis,
    )

    fun toDomain(e: IncrementalReadingItemEntity): IncrementalReadingItem = IncrementalReadingItem(
        id = e.itemId,
        documentId = e.documentId,
        documentTitleSnapshot = e.documentTitleSnapshot,
        annotationId = e.annotationId,
        pageIndex = e.pageIndex,
        excerptText = e.excerptText,
        priority = e.priority.coerceIn(1, 100),
        stability = e.stability,
        difficulty = e.difficulty,
        dueAtMillis = e.dueAt,
        lastReviewedAtMillis = e.lastReviewedAt,
        status = runCatching { IncrementalReadingStatus.valueOf(e.status) }
            .getOrDefault(IncrementalReadingStatus.ACTIVE),
        createdAtMillis = e.createdAt,
    )

    fun toEntity(t: CardTemplate): CardTemplateEntity = CardTemplateEntity(
        templateId = t.id,
        cardType = t.cardType.name,
        name = t.name,
        frontTemplate = t.frontTemplate,
        backTemplate = t.backTemplate,
        enabled = t.enabled,
        isBuiltIn = t.isBuiltIn,
        sortOrder = t.sortOrder,
        updatedAt = t.updatedAt,
    )

    fun toDomain(e: CardTemplateEntity): CardTemplate = CardTemplate(
        id = e.templateId,
        cardType = runCatching { CardType.valueOf(e.cardType) }.getOrDefault(CardType.WORD_RECOGNITION),
        name = e.name,
        frontTemplate = e.frontTemplate,
        backTemplate = e.backTemplate,
        enabled = e.enabled,
        isBuiltIn = e.isBuiltIn,
        sortOrder = e.sortOrder,
        updatedAt = e.updatedAt,
    )

    fun toEntity(c: StudyCard): StudyCardEntity = StudyCardEntity(
        cardId = c.id,
        learningNoteId = c.learningNoteId,
        cardType = c.cardType.name,
        templateId = c.templateId,
        deckId = c.deckId,
        siblingGroupId = c.siblingGroupId,
        frontConfigJson = json.encodeToString(c.frontConfig),
        backConfigJson = json.encodeToString(c.backConfig),
        active = c.active,
        suspended = c.suspended,
        buriedUntilStudyDay = c.buriedUntilStudyDay,
        createdAt = c.createdAt,
        updatedAt = c.updatedAt,
    )

    fun toDomain(e: StudyCardEntity): StudyCard = StudyCard(
        id = e.cardId,
        learningNoteId = e.learningNoteId,
        cardType = runCatching { CardType.valueOf(e.cardType) }.getOrDefault(CardType.WORD_RECOGNITION),
        templateId = e.templateId,
        deckId = e.deckId,
        siblingGroupId = e.siblingGroupId,
        frontConfig = runCatching { json.decodeFromString<CardFrontConfig>(e.frontConfigJson) }.getOrDefault(CardFrontConfig()),
        backConfig = runCatching { json.decodeFromString<CardBackConfig>(e.backConfigJson) }.getOrDefault(CardBackConfig()),
        active = e.active,
        suspended = e.suspended,
        buriedUntilStudyDay = e.buriedUntilStudyDay,
        createdAt = e.createdAt,
        updatedAt = e.updatedAt,
    )

    fun toEntity(cardId: String, s: SchedulerMemoryState): CardSchedulingStateEntity = CardSchedulingStateEntity(
        cardId = cardId,
        schedulerVersion = s.schedulerVersion,
        schedulerPresetId = s.schedulerPresetId,
        stability = s.stability,
        difficulty = s.difficulty,
        learningStep = s.learningStep,
        lastReviewAt = s.lastReviewAtMillis,
        dueAt = s.dueAtMillis,
        scheduledIntervalMs = s.scheduledIntervalMs,
        reviewCount = s.reviewCount,
        lapseCount = s.lapseCount,
        learningState = s.learningState.name,
        schedulerSpecificStateJson = json.encodeToString(s.schedulerSpecificState),
        updatedAt = s.updatedAtMillis,
    )

    fun toDomain(e: CardSchedulingStateEntity): SchedulerMemoryState = SchedulerMemoryState(
        stability = e.stability,
        difficulty = e.difficulty,
        learningState = runCatching { LearningState.valueOf(e.learningState) }.getOrDefault(LearningState.NEW),
        learningStep = e.learningStep,
        lastReviewAtMillis = e.lastReviewAt,
        dueAtMillis = e.dueAt,
        scheduledIntervalMs = e.scheduledIntervalMs,
        reviewCount = e.reviewCount,
        lapseCount = e.lapseCount,
        schedulerVersion = e.schedulerVersion,
        schedulerPresetId = e.schedulerPresetId,
        schedulerSpecificState = runCatching {
            json.decodeFromString<Map<String, String>>(e.schedulerSpecificStateJson)
        }.getOrDefault(emptyMap()),
        updatedAtMillis = e.updatedAt,
    )

    fun toEntity(ev: ReviewEvent): ReviewEventEntity = ReviewEventEntity(
        eventId = ev.id,
        cardId = ev.cardId,
        sessionId = ev.sessionId,
        grade = ev.grade.name,
        reviewedAt = ev.reviewedAtMillis,
        studyDay = ev.studyDay,
        timeZoneId = ev.timeZoneId,
        previousDueAt = ev.previousDueAtMillis,
        newDueAt = ev.newDueAtMillis,
        schedulerVersion = ev.schedulerVersion,
        parametersVersion = ev.parametersVersion,
        previousStateSnapshotJson = json.encodeToString(ev.previousStateSnapshot),
        resultingStateSnapshotJson = json.encodeToString(ev.resultingStateSnapshot),
        responseDurationMs = ev.responseDurationMs,
        undone = ev.undone,
        eventVersion = ev.eventVersion,
    )

    fun toDomain(e: ReviewEventEntity): ReviewEvent = ReviewEvent(
        id = e.eventId,
        cardId = e.cardId,
        sessionId = e.sessionId,
        grade = runCatching { RecallGrade.valueOf(e.grade) }.getOrDefault(RecallGrade.GOOD),
        reviewedAtMillis = e.reviewedAt,
        studyDay = e.studyDay,
        timeZoneId = e.timeZoneId,
        previousDueAtMillis = e.previousDueAt,
        newDueAtMillis = e.newDueAt,
        schedulerVersion = e.schedulerVersion,
        parametersVersion = e.parametersVersion,
        previousStateSnapshot = runCatching {
            json.decodeFromString<SchedulerMemoryState>(e.previousStateSnapshotJson)
        }.getOrDefault(SchedulerMemoryState()),
        resultingStateSnapshot = runCatching {
            json.decodeFromString<SchedulerMemoryState>(e.resultingStateSnapshotJson)
        }.getOrDefault(SchedulerMemoryState()),
        responseDurationMs = e.responseDurationMs,
        undone = e.undone,
        eventVersion = e.eventVersion,
    )

    fun toEntity(s: StudySession): StudySessionEntity = StudySessionEntity(
        sessionId = s.id,
        deckId = s.deckId,
        mode = s.mode.name,
        status = s.status.name,
        studyDay = s.studyDay,
        timeZoneId = s.timeZoneId,
        queueCardIdsJson = json.encodeToString(s.queueCardIds),
        currentIndex = s.currentIndex,
        completedCardIdsJson = json.encodeToString(s.completedCardIds),
        newCardsLimit = s.newCardsLimit,
        reviewCardsLimit = s.reviewCardsLimit,
        newCardsSeen = s.newCardsSeen,
        reviewsCompleted = s.reviewsCompleted,
        againCount = s.againCount,
        hardCount = s.hardCount,
        goodCount = s.goodCount,
        easyCount = s.easyCount,
        startedAt = s.startedAt,
        updatedAt = s.updatedAt,
        endedAt = s.endedAt,
    )

    fun toDomain(e: StudySessionEntity): StudySession = StudySession(
        id = e.sessionId,
        deckId = e.deckId,
        mode = runCatching { StudySessionMode.valueOf(e.mode) }.getOrDefault(StudySessionMode.SCHEDULED_REVIEW),
        status = runCatching { StudySessionStatus.valueOf(e.status) }.getOrDefault(StudySessionStatus.ACTIVE),
        studyDay = e.studyDay,
        timeZoneId = e.timeZoneId,
        queueCardIds = decodeList(e.queueCardIdsJson),
        currentIndex = e.currentIndex,
        completedCardIds = decodeList(e.completedCardIdsJson),
        newCardsLimit = e.newCardsLimit,
        reviewCardsLimit = e.reviewCardsLimit,
        newCardsSeen = e.newCardsSeen,
        reviewsCompleted = e.reviewsCompleted,
        againCount = e.againCount,
        hardCount = e.hardCount,
        goodCount = e.goodCount,
        easyCount = e.easyCount,
        startedAt = e.startedAt,
        updatedAt = e.updatedAt,
        endedAt = e.endedAt,
    )

    fun toEntity(a: PracticeAttempt): PracticeAttemptEntity = PracticeAttemptEntity(
        attemptId = a.id,
        cardId = a.cardId,
        learningNoteId = a.learningNoteId,
        mode = a.mode.name,
        userResponse = a.userResponse,
        expectedAnswer = a.expectedAnswer,
        evaluatorMatch = a.evaluatorMatch.name,
        userAcceptedCorrect = a.userAcceptedCorrect,
        durationMs = a.durationMs,
        attemptedAt = a.attemptedAt,
    )

    fun toDomain(e: PracticeAttemptEntity): PracticeAttempt = PracticeAttempt(
        id = e.attemptId,
        cardId = e.cardId,
        learningNoteId = e.learningNoteId,
        mode = runCatching { PracticeMode.valueOf(e.mode) }.getOrDefault(PracticeMode.CONTEXT_COMPLETION),
        userResponse = e.userResponse,
        expectedAnswer = e.expectedAnswer,
        evaluatorMatch = runCatching { AnswerMatchKind.valueOf(e.evaluatorMatch) }.getOrDefault(AnswerMatchKind.SELF_ASSESSED),
        userAcceptedCorrect = e.userAcceptedCorrect,
        durationMs = e.durationMs,
        attemptedAt = e.attemptedAt,
    )

    fun toEntity(s: LearningSettings): LearningSettingsEntity = LearningSettingsEntity(
        settingsId = "default",
        defaultPresetId = s.defaultPresetId,
        defaultDeckId = s.defaultDeckId,
        gradingOnboardingSeen = s.gradingOnboardingSeen,
        remindersEnabled = s.remindersEnabled,
        reminderHour = s.reminderHour,
        reminderMinute = s.reminderMinute,
        quietHoursStartHour = s.quietHoursStartHour,
        quietHoursEndHour = s.quietHoursEndHour,
        reminderFrequencyDays = s.reminderFrequencyDays,
        reminderMinDueCards = s.reminderMinDueCards,
        reminderLanguage = s.reminderLanguage,
        lastReminderSentStudyDay = s.lastReminderSentStudyDay,
        ttsSpeechRate = s.ttsSpeechRate,
        ttsPreferredVoiceEn = s.ttsPreferredVoiceEn,
        ttsPreferredVoiceTr = s.ttsPreferredVoiceTr,
        spenStylusOnlyDefault = s.spenStylusOnlyDefault,
        offlineOnlyStudyMode = s.offlineOnlyStudyMode,
        updatedAt = s.updatedAt,
    )

    fun toDomain(e: LearningSettingsEntity): LearningSettings = LearningSettings(
        defaultPresetId = e.defaultPresetId,
        defaultDeckId = e.defaultDeckId,
        gradingOnboardingSeen = e.gradingOnboardingSeen,
        remindersEnabled = e.remindersEnabled,
        reminderHour = e.reminderHour,
        reminderMinute = e.reminderMinute,
        quietHoursStartHour = e.quietHoursStartHour,
        quietHoursEndHour = e.quietHoursEndHour,
        reminderFrequencyDays = e.reminderFrequencyDays,
        reminderMinDueCards = e.reminderMinDueCards,
        reminderLanguage = e.reminderLanguage,
        lastReminderSentStudyDay = e.lastReminderSentStudyDay,
        ttsSpeechRate = e.ttsSpeechRate,
        ttsPreferredVoiceEn = e.ttsPreferredVoiceEn,
        ttsPreferredVoiceTr = e.ttsPreferredVoiceTr,
        spenStylusOnlyDefault = e.spenStylusOnlyDefault,
        offlineOnlyStudyMode = e.offlineOnlyStudyMode,
        updatedAt = e.updatedAt,
    )

    private fun decodeList(raw: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
}
