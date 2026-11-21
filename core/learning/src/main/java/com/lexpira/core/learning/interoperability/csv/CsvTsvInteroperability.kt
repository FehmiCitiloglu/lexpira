package com.lexpira.core.learning.interoperability.csv

import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.PronunciationMetadata
import com.lexpira.core.learning.domain.StudyCard
import java.util.Locale
import java.util.UUID

/**
 * RFC 4180-compliant UTF-8 CSV / TSV interoperability (Section 28).
 *
 * Guarantees:
 * - Proper quoting, double-quote escaping, embedded newlines, delimiters, Unicode & Turkish characters.
 * - Preserves `StableId` for idempotent re-import / duplicate detection.
 * - Emits UTF-8 without BOM.
 * - Never exports private PDF bytes or API credentials.
 */
object CsvTsvCodec {

    const val SCHEMA_VERSION = 1

    val HEADERS: List<String> = listOf(
        "StableId",
        "Deck",
        "Word",
        "Lemma",
        "PartOfSpeech",
        "SourceLanguage",
        "TargetLanguage",
        "ContextualMeaning",
        "AlternativeMeanings",
        "Synonyms",
        "SourceSentence",
        "TranslatedSentence",
        "SourceDocument",
        "SourcePage",
        "LexicalSenseId",
        "Tags",
        "CardType",
    )

    data class ExportRow(
        val stableId: String,
        val deck: String,
        val word: String,
        val lemma: String,
        val partOfSpeech: String,
        val sourceLanguage: String,
        val targetLanguage: String,
        val contextualMeaning: String,
        val alternativeMeanings: String,
        val synonyms: String,
        val sourceSentence: String,
        val translatedSentence: String,
        val sourceDocument: String,
        val sourcePage: String,
        val lexicalSenseId: String,
        val tags: String,
        val cardType: String,
    )

    fun export(
        cards: List<StudyCard>,
        notesById: Map<String, LearningNote>,
        decksById: Map<String, LearningDeck>,
        delimiter: Char = ',',
        includeSchemaManifestComment: Boolean = false,
    ): String {
        val sb = StringBuilder()
        if (includeSchemaManifestComment) {
            sb.append("#lexpira-vocabulary-export:v$SCHEMA_VERSION\n")
        }
        sb.append(formatLine(HEADERS, delimiter)).append('\n')
        for (card in cards) {
            val note = notesById[card.learningNoteId] ?: continue
            val deckTitle = decksById[card.deckId]?.title ?: "Academic Vocabulary"
            val row = listOf(
                card.id,
                deckTitle,
                note.surfaceForm,
                note.lemma,
                note.partOfSpeech?.name.orEmpty(),
                note.sourceLanguage,
                note.targetLanguage,
                note.contextualMeaning,
                note.alternativeMeanings.joinToString(" | "),
                note.synonyms.joinToString(" | "),
                note.sourceSentence,
                note.translatedSentence.orEmpty(),
                note.documentTitleSnapshot.orEmpty(),
                if (note.documentId != null) (note.pageIndex + 1).toString() else "",
                note.lexicalSenseId.orEmpty(),
                note.tags.joinToString(" "),
                card.cardType.name,
            )
            sb.append(formatLine(row, delimiter)).append('\n')
        }
        return sb.toString()
    }

    /**
     * Parses RFC 4180 CSV or TSV text into structured [ExportRow]s, stripping optional UTF-8 BOM
     * and skipping `#` directive/manifest lines cleanly.
     */
    fun parse(content: String, delimiter: Char): List<ExportRow> {
        val cleaned = content.removePrefix("\uFEFF")
        val records = parseRecords(cleaned, delimiter)
            .filter { row -> row.any { it.isNotBlank() } && !(row.size == 1 && row[0].startsWith("#")) }
        if (records.isEmpty()) return emptyList()

        val headerRow = records.first().map { it.trim().lowercase(Locale.ROOT) }
        val indexOf: (String) -> Int = { name -> headerRow.indexOf(name.lowercase(Locale.ROOT)) }
        val hasHeaders = indexOf("word") >= 0 || indexOf("contextualmeaning") >= 0
        val dataRows = if (hasHeaders) records.drop(1) else records

        return dataRows.mapNotNull { cols ->
            fun col(name: String, fallbackIdx: Int): String {
                val idx = if (hasHeaders) indexOf(name) else fallbackIdx
                return if (idx in cols.indices) cols[idx].trim() else ""
            }
            val word = col("Word", 2)
            val meaning = col("ContextualMeaning", 7)
            if (word.isEmpty() || meaning.isEmpty()) return@mapNotNull null
            ExportRow(
                stableId = col("StableId", 0).ifBlank { UUID.randomUUID().toString() },
                deck = col("Deck", 1),
                word = word,
                lemma = col("Lemma", 3).ifBlank { word },
                partOfSpeech = col("PartOfSpeech", 4),
                sourceLanguage = col("SourceLanguage", 5).ifBlank { "en" },
                targetLanguage = col("TargetLanguage", 6).ifBlank { "tr" },
                contextualMeaning = meaning,
                alternativeMeanings = col("AlternativeMeanings", 8),
                synonyms = col("Synonyms", 9),
                sourceSentence = col("SourceSentence", 10).ifBlank { word },
                translatedSentence = col("TranslatedSentence", 11),
                sourceDocument = col("SourceDocument", 12),
                sourcePage = col("SourcePage", 13),
                lexicalSenseId = col("LexicalSenseId", 14),
                tags = col("Tags", 15),
                cardType = col("CardType", 16).ifBlank { CardType.WORD_RECOGNITION.name },
            )
        }
    }

    fun rowToNote(row: ExportRow, nowMillis: Long): LearningNote {
        val pageOneBased = row.sourcePage.toIntOrNull()?.coerceAtLeast(1)
        return LearningNote(
            id = "imported-note-${row.stableId}",
            sourceVocabularyCaptureId = null,
            lemma = row.lemma,
            normalizedLemma = row.lemma.lowercase(Locale.ROOT),
            surfaceForm = row.word,
            sourceLanguage = row.sourceLanguage,
            targetLanguage = row.targetLanguage,
            partOfSpeech = row.partOfSpeech.takeIf { it.isNotBlank() }?.let {
                runCatching { PartOfSpeech.valueOf(it.uppercase(Locale.ROOT)) }.getOrNull()
            },
            lexicalSenseId = row.lexicalSenseId.takeIf { it.isNotBlank() },
            contextualMeaning = row.contextualMeaning,
            alternativeMeanings = row.alternativeMeanings.split("|", ";")
                .map { it.trim() }.filter { it.isNotEmpty() },
            synonyms = row.synonyms.split("|", ",", ";")
                .map { it.trim() }.filter { it.isNotEmpty() },
            sourceSentence = row.sourceSentence,
            translatedSentence = row.translatedSentence.takeIf { it.isNotBlank() },
            pronunciationMetadata = PronunciationMetadata(preferredLocaleTag = row.sourceLanguage),
            documentId = null,
            documentTitleSnapshot = row.sourceDocument.takeIf { it.isNotBlank() },
            documentRevision = 0,
            documentAnchorId = null,
            pageIndex = (pageOneBased ?: 1) - 1,
            tags = row.tags.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() },
            providerProvenance = listOf(LexicalProvenance.UserAuthored(nowMillis)),
            extractionMethod = NoteExtractionSource.MANUAL,
            createdAt = nowMillis,
            updatedAt = nowMillis,
        )
    }

    internal fun formatLine(fields: List<String>, delimiter: Char): String =
        fields.joinToString(delimiter.toString()) { field -> escapeField(field, delimiter) }

    internal fun escapeField(value: String, delimiter: Char): String {
        val needsQuoting = value.contains(delimiter) ||
            value.contains('"') ||
            value.contains('\n') ||
            value.contains('\r')
        return if (!needsQuoting) {
            value
        } else {
            "\"" + value.replace("\"", "\"\"") + "\""
        }
    }

    internal fun parseRecords(text: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> {
                        if (field.isEmpty()) inQuotes = true else field.append(c)
                    }
                    delimiter -> {
                        currentRow += field.toString()
                        field.setLength(0)
                    }
                    '\r' -> {
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                        currentRow += field.toString()
                        field.setLength(0)
                        rows += currentRow.toList()
                        currentRow.clear()
                    }
                    '\n' -> {
                        currentRow += field.toString()
                        field.setLength(0)
                        rows += currentRow.toList()
                        currentRow.clear()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow += field.toString()
            rows += currentRow.toList()
        }
        return rows
    }
}
