package com.lexpira.core.learning.interoperability.anki

import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.interoperability.csv.CsvTsvCodec
import com.lexpira.core.learning.templates.ClozeEngine
import com.lexpira.core.learning.templates.ClozeResolution

/**
 * Verified Anki 2.1.54+ Headered Text Export (Section 28).
 *
 * Conforms to `https://docs.ankiweb.net/importing/text-files.html`:
 * - UTF-8 without BOM
 * - `#separator:tab`
 * - `#html:false` (safe plain text; multiline preserved with RFC 4180 quoting)
 * - `#notetype:Basic`, `#notetype:Basic (and reversed card)`, or `#notetype:Cloze`
 * - `#deck:<deckName>` (when exporting a single deck)
 * - `#guid column:1` (preserves stable note GUID so re-imports update instead of duplicating!)
 * - `#tags column:4` (space-delimited Anki tags; whitespace inside tags normalized to `_`)
 * - `#columns:` matching Anki's built-in note type fields (`Front`/`Back` for Basic & Reversed;
 *   `Text`/`Back Extra` for Cloze) so no custom note types are assumed.
 *
 * Note on `.apkg`: Binary `.apkg` export is intentionally deferred until verified against
 * a real Anki client environment (see `docs/research/anki-compatibility.md`).
 */
object AnkiTextExporter {

    enum class AnkiNoteFormat {
        BASIC,
        BASIC_AND_REVERSED,
        CLOZE,
    }

    data class AnkiExportOutput(
        val content: String,
        val exportedCount: Int,
        val skippedCount: Int,
        val warnings: List<String>,
    )

    fun export(
        format: AnkiNoteFormat,
        cards: List<StudyCard>,
        notesById: Map<String, LearningNote>,
        decksById: Map<String, LearningDeck>,
        singleDeckName: String? = null,
    ): AnkiExportOutput {
        val sb = StringBuilder()
        val warnings = mutableListOf<String>()

        sb.append("#separator:tab\n")
        sb.append("#html:false\n")
        if (!singleDeckName.isNullOrBlank()) {
            sb.append("#deck:").append(sanitizeHeaderValue(singleDeckName)).append('\n')
        }
        when (format) {
            AnkiNoteFormat.BASIC -> {
                sb.append("#notetype:Basic\n")
                sb.append("#guid column:1\n")
                sb.append("#tags column:4\n")
                sb.append("#columns:GUID\tFront\tBack\tTags\n")
            }
            AnkiNoteFormat.BASIC_AND_REVERSED -> {
                sb.append("#notetype:Basic (and reversed card)\n")
                sb.append("#guid column:1\n")
                sb.append("#tags column:4\n")
                sb.append("#columns:GUID\tFront\tBack\tTags\n")
            }
            AnkiNoteFormat.CLOZE -> {
                sb.append("#notetype:Cloze\n")
                sb.append("#guid column:1\n")
                sb.append("#tags column:4\n")
                sb.append("#columns:GUID\tText\tBack Extra\tTags\n")
            }
        }

        val uniqueNotes = cards.mapNotNull { notesById[it.learningNoteId] }.distinctBy { it.id }
        val cardByNote = cards.groupBy { it.learningNoteId }
        var exported = 0
        var skipped = 0

        for (note in uniqueNotes) {
            val noteCards = cardByNote[note.id].orEmpty()
            val deckTag = noteCards.firstOrNull()?.deckId?.let { decksById[it]?.title }
            val ankiTags = buildAnkiTags(note, deckTag)

            when (format) {
                AnkiNoteFormat.BASIC, AnkiNoteFormat.BASIC_AND_REVERSED -> {
                    val front = buildString {
                        append(note.surfaceForm)
                        note.pronunciationMetadata.ipa?.takeIf { it.isNotBlank() }?.let { append("  ").append(it) }
                        if (format == AnkiNoteFormat.BASIC &&
                            note.sourceSentence.isNotBlank() &&
                            !note.sourceSentence.equals(note.surfaceForm, ignoreCase = true)
                        ) {
                            append("\n\n").append(note.sourceSentence)
                        }
                    }
                    val back = buildString {
                        append(note.contextualMeaning)
                        if (note.alternativeMeanings.isNotEmpty()) {
                            append("\nOther meanings: ").append(note.alternativeMeanings.joinToString("; "))
                        }
                        if (note.synonyms.isNotEmpty()) {
                            append("\nSynonyms: ").append(note.synonyms.joinToString(", "))
                        }
                        if (note.sourceSentence.isNotBlank() && !note.sourceSentence.equals(note.surfaceForm, ignoreCase = true)) {
                            append("\n\nContext: ").append(note.sourceSentence)
                        }
                        note.translatedSentence?.takeIf { it.isNotBlank() }?.let {
                            append("\nTranslation: ").append(it)
                        }
                        formatSourceReference(note)?.let { append("\nSource: ").append(it) }
                    }
                    val guid = "lexpira-${format.name.lowercase()}-${note.id}"
                    sb.append(CsvTsvCodec.formatLine(listOf(guid, front, back, ankiTags), '\t')).append('\n')
                    exported++
                }

                AnkiNoteFormat.CLOZE -> {
                    val clozeCard = noteCards.firstOrNull { it.cardType == CardType.CONTEXTUAL_CLOZE }
                    val ankiCloze = resolveAnkiClozeText(note, clozeCard)
                    if (ankiCloze == null) {
                        skipped++
                        warnings += "Skipped '${note.surfaceForm}': no unambiguous cloze span available."
                        continue
                    }
                    val backExtra = buildString {
                        append(note.contextualMeaning)
                        note.translatedSentence?.takeIf { it.isNotBlank() }?.let {
                            append("\n").append(it)
                        }
                        formatSourceReference(note)?.let { append("\nSource: ").append(it) }
                    }
                    val guid = "lexpira-cloze-${note.id}"
                    sb.append(CsvTsvCodec.formatLine(listOf(guid, ankiCloze, backExtra, ankiTags), '\t')).append('\n')
                    exported++
                }
            }
        }

        return AnkiExportOutput(
            content = sb.toString(),
            exportedCount = exported,
            skippedCount = skipped,
            warnings = warnings,
        )
    }

    private fun resolveAnkiClozeText(note: LearningNote, clozeCard: StudyCard?): String? {
        val start = clozeCard?.frontConfig?.clozeStartOffset
        val end = clozeCard?.frontConfig?.clozeEndOffset
        if (start != null && end != null && start in 0 until end && end <= note.sourceSentence.length) {
            return ClozeEngine.renderAnkiCloze(note.sourceSentence, start, end, hint = note.contextualMeaning.take(40))
        }
        return when (
            val resolved = ClozeEngine.generate(
                sourceSentence = note.sourceSentence,
                surfaceForm = note.surfaceForm,
                lemma = note.lemma,
                language = note.sourceLanguage,
                extractionMethod = note.extractionMethod,
            )
        ) {
            is ClozeResolution.Resolved -> ClozeEngine.renderAnkiCloze(
                sentence = note.sourceSentence,
                startOffset = resolved.span.startIndex,
                endOffset = resolved.span.endIndex,
                hint = note.contextualMeaning.take(40),
            )
            else -> null
        }
    }

    private fun buildAnkiTags(note: LearningNote, deckTitle: String?): String = buildList {
        addAll(note.tags)
        note.academicDomain?.let { add("domain::${it.name.lowercase()}") }
        add("lang::${note.sourceLanguage}-${note.targetLanguage}")
        deckTitle?.takeIf { it.isNotBlank() }?.let { add("deck::${it.lowercase()}") }
    }.map { tag ->
        tag.trim().replace(Regex("\\s+"), "_").replace('\t', '_')
    }.filter { it.isNotEmpty() }.distinct().joinToString(" ")

    private fun formatSourceReference(note: LearningNote): String? {
        val doc = note.documentTitleSnapshot?.takeIf { it.isNotBlank() } ?: return null
        return "$doc, p. ${note.pageIndex + 1}"
    }

    private fun sanitizeHeaderValue(value: String): String =
        value.replace("\r", " ").replace("\n", " ").replace("\t", " ").trim()

    fun importGuideMarkdown(): String = """
        # Importing Tomevo Vocabulary into Anki

        1. Open **Anki Desktop** (2.1.54+) or **AnkiDroid** (2.17+).
        2. Choose **File → Import** and select the exported `.tsv` file.
        3. Verify the pre-filled file headers:
           - `#separator:tab` (Tab-separated UTF-8 without BOM)
           - `#html:false` (Plain text; special characters preserved safely)
           - `#notetype:` (`Basic`, `Basic (and reversed card)`, or `Cloze`)
           - `#guid column:1` (Re-importing updates existing notes rather than creating duplicates)
           - `#tags column:4`
        4. Review the column mapping (`Front` / `Back` or `Text` / `Back Extra`) and click **Import**.

        Note: FSRS review history is preserved inside Tomevo JSON Backups rather than Anki text imports.
    """.trimIndent()
}
