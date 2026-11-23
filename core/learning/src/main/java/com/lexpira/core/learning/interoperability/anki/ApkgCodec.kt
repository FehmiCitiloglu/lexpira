package com.lexpira.core.learning.interoperability.anki

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.OcclusionRect
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.templates.ClozeEngine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin / Android-SDK Anki `.apkg` binary package codec & Anki Headered TSV importer
 * (Phase 6.4). Zero external or GPL dependencies.
 *
 * Supports:
 * - Exporting standard Anki 2.1 `.apkg` archives (`collection.anki21` + `collection.anki2`
 *   + numbered media entries + JSON `media` manifest) covering:
 *   - Vocabulary & Concept Q&A (`Tomevo Basic`)
 *   - Multi-Cloze passages (`Tomevo Cloze`, `type = 1`)
 *   - Formula Recall (MathJax/LaTeX preserved cleanly)
 *   - Image Occlusion (`Tomevo Image Occlusion`) bundling PNG figure excerpts + generated
 *     SVG mask overlays + lossless `OcclusionJson` metadata!
 * - Importing `.apkg` packages safely with zip-slip path-traversal protection, size caps,
 *   media sanitization, and deduplication by Anki `guid` / Tomevo note ID.
 * - Importing Anki 2.1.54+ Headered TSV (`#separator:`, `#notetype:`, `#deck:`, `#tags column:`).
 */
object ApkgCodec {

    private const val FIELD_SEPARATOR = "\u001F"
    private const val MODEL_ID_BASIC = 1710000001001L
    private const val MODEL_ID_CLOZE = 1710000001002L
    private const val MODEL_ID_OCCLUSION = 1710000001003L

    const val MAX_ARCHIVE_BYTES: Int = 64 * 1024 * 1024
    const val MAX_UNCOMPRESSED_BYTES: Long = 128L * 1024L * 1024L
    const val MAX_ZIP_ENTRIES: Int = 2_000
    private val ALLOWED_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "svg", "gif")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    data class ApkgExportOutput(
        val bytes: ByteArray,
        val suggestedFileName: String,
        val noteCount: Int,
        val cardCount: Int,
        val mediaCount: Int,
    )

    data class ImportedMediaFile(
        val fileName: String,
        val bytes: ByteArray,
    )

    data class ImportedApkgNote(
        val externalGuid: String,
        val noteKind: LearningNoteKind,
        val promptFront: String,
        val answerBack: String,
        val sourceSentence: String,
        val formulaLatex: String?,
        val tags: List<String>,
        val deckName: String,
        val imageFileName: String?,
        val occlusionMasks: List<OcclusionRect>,
        val hideAllOcclusion: Boolean,
        val reversedAlso: Boolean = false,
    )

    data class ApkgImportPayload(
        val notes: List<ImportedApkgNote>,
        val mediaByFileName: Map<String, ImportedMediaFile>,
        val warnings: List<String>,
    )

    /**
     * Exports [notes], [cards], and optional [schedulingStates] + image files resolved via
     * [resolveImageFile] into a standard Anki `.apkg` byte array.
     */
    fun exportToApkg(
        notes: List<LearningNote>,
        cards: List<StudyCard>,
        decks: List<LearningDeck>,
        schedulingStates: Map<String, SchedulerMemoryState>,
        resolveImageFile: (excerptId: String) -> File?,
        workDir: File,
        nowMillis: Long,
        deckTitleOverride: String? = null,
    ): ApkgExportOutput {
        val tempDir = File(workDir, "apkg-export-${UUID.randomUUID()}").apply { mkdirs() }
        val dbFile = File(tempDir, "collection.anki21")
        val mediaManifest = LinkedHashMap<String, String>() // zipEntryIndex -> originalFilename
        val mediaBytesByIndex = LinkedHashMap<String, ByteArray>()
        var nextMediaIdx = 0
        var exportedNotes = 0
        var exportedCards = 0

        fun addMedia(filename: String, bytes: ByteArray): String {
            val existing = mediaManifest.entries.firstOrNull { it.value == filename }
            if (existing != null) return filename
            val idxStr = (nextMediaIdx++).toString()
            mediaManifest[idxStr] = filename
            mediaBytesByIndex[idxStr] = bytes
            return filename
        }

        try {
            val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            try {
                createAnkiSchema(db)
                val nowSec = nowMillis / 1000L
                val decksJson = JSONObject()
                val deckAnkiIds = LinkedHashMap<String, Long>()
                val defaultDeckId = 1L
                decksJson.put("1", buildAnkiDeckJson(1L, deckTitleOverride ?: "Default", nowSec))
                var deckSeq = 1710000002000L
                for (deck in decks) {
                    val aid = if (deck.isDefault) defaultDeckId else ++deckSeq
                    deckAnkiIds[deck.id] = aid
                    decksJson.put(aid.toString(), buildAnkiDeckJson(aid, deck.title, nowSec))
                }

                val modelsJson = JSONObject().apply {
                    put(MODEL_ID_BASIC.toString(), buildBasicModelJson(nowSec))
                    put(MODEL_ID_CLOZE.toString(), buildClozeModelJson(nowSec))
                    put(MODEL_ID_OCCLUSION.toString(), buildImageOcclusionModelJson(nowSec))
                }

                val colValues = ContentValues().apply {
                    put("id", 1)
                    put("crt", nowSec)
                    put("mod", nowMillis)
                    put("scm", nowMillis)
                    put("ver", 11)
                    put("dty", 0)
                    put("usn", 0)
                    put("ls", 0)
                    put("conf", """{"activeDecks":[1],"curDeck":1,"newSpread":0,"collapseTime":1200,"timeLim":0,"estTimes":true,"dueCounts":true,"curModel":$MODEL_ID_BASIC,"nextPos":1,"sortType":"noteFld","sortBackwards":false,"addToCur":true}""")
                    put("models", modelsJson.toString())
                    put("decks", decksJson.toString())
                    put("dconf", """{"1":{"id":1,"name":"Default","replayq":true,"lapse":{"delays":[10],"mult":0,"minInt":1,"leechFails":8,"leechAction":0},"rev":{"perDay":200,"ease4":1.3,"fuzz":0.05,"minSpace":1,"ivlFct":1,"maxIvl":36500},"timer":0,"maxTaken":60,"usn":0,"new":{"delays":[1,10],"ints":[1,4,7],"initialFactor":2500,"order":1,"perDay":20},"mod":$nowSec,"autoplay":true}}""")
                    put("tags", "{}")
                }
                db.insertOrThrow("col", null, colValues)

                val cardsByNote = cards.groupBy { it.learningNoteId }
                val notesById = notes.associateBy { it.id }
                val exportNoteIds = cardsByNote.keys.ifEmpty { notesById.keys }

                var ankiNoteSeq = nowMillis
                var ankiCardSeq = nowMillis + 100_000L

                for (noteId in exportNoteIds) {
                    val note = notesById[noteId] ?: continue
                    val noteCards = cardsByNote[noteId].orEmpty()
                    val ankiNoteId = ++ankiNoteSeq
                    val guid = stableGuid(note.id)
                    val tagsField = if (note.tags.isEmpty()) {
                        ""
                    } else {
                        " " + note.tags.map { it.trim().replace(Regex("\\s+"), "_") }
                            .filter { it.isNotEmpty() }
                            .distinct()
                            .joinToString(" ") + " "
                    }

                    val (modelId, fields, sortField) = when (note.noteKind) {
                        LearningNoteKind.PASSAGE_CLOZE -> {
                            val passage = note.promptFront?.takeIf { it.isNotBlank() } ?: note.sourceSentence
                            val extra = note.answerBack.orEmpty().ifBlank { note.contextualMeaning }
                            val src = note.documentTitleSnapshot.orEmpty()
                            Triple(
                                MODEL_ID_CLOZE,
                                listOf(passage, extra, src, note.id),
                                ClozeEngine.stripMultiClozeMarkup(passage),
                            )
                        }

                        LearningNoteKind.IMAGE_OCCLUSION -> {
                            val imgFileName = note.imageExcerptId?.let { exId ->
                                val file = resolveImageFile(exId)
                                if (file != null && file.exists() && file.isFile) {
                                    val safeName = "tomevo_img_${sanitizeToken(exId)}.png"
                                    addMedia(safeName, file.readBytes())
                                } else {
                                    null
                                }
                            }
                            val svgName = if (note.occlusionMasks.isNotEmpty()) {
                                val svg = renderOcclusionOverlaySvg(note.occlusionMasks)
                                val safeSvg = "tomevo_mask_${sanitizeToken(note.id)}.svg"
                                addMedia(safeSvg, svg.toByteArray(Charsets.UTF_8))
                            } else {
                                null
                            }
                            val imgHtml = imgFileName?.let { """<img src="$it">""" }.orEmpty()
                            val maskHtml = svgName?.let { """<img src="$it">""" }.orEmpty()
                            val header = note.promptFront.orEmpty().ifBlank { note.lemma }
                            val extra = note.answerBack.orEmpty().ifBlank { note.contextualMeaning }
                            val masksJson = json.encodeToString(note.occlusionMasks)
                            val hideAll = noteCards.any { it.cardType == CardType.IMAGE_OCCLUSION_ALL }
                            Triple(
                                MODEL_ID_OCCLUSION,
                                listOf(imgHtml, maskHtml, header, extra, masksJson, if (hideAll) "1" else "0", note.id),
                                header,
                            )
                        }

                        LearningNoteKind.FORMULA -> {
                            val front = note.promptFront.orEmpty().ifBlank { note.lemma }
                            val latex = note.formulaLatex.orEmpty()
                            val back = buildString {
                                if (latex.isNotBlank()) append("\\[$latex\\]")
                                val extra = note.answerBack.orEmpty().ifBlank { note.contextualMeaning }
                                if (extra.isNotBlank() && extra != latex) {
                                    if (isNotEmpty()) append("<br>")
                                    append(escapeHtml(extra))
                                }
                            }
                            Triple(
                                MODEL_ID_BASIC,
                                listOf(
                                    escapeHtml(front),
                                    back,
                                    escapeHtml(note.sourceSentence),
                                    escapeHtml(note.documentTitleSnapshot.orEmpty()),
                                    latex,
                                    note.noteKind.name,
                                    note.id,
                                ),
                                front,
                            )
                        }

                        LearningNoteKind.CONCEPT_QA -> {
                            val front = note.promptFront.orEmpty().ifBlank { note.surfaceForm }
                            val back = note.answerBack.orEmpty().ifBlank { note.contextualMeaning }
                            Triple(
                                MODEL_ID_BASIC,
                                listOf(
                                    escapeHtml(front),
                                    escapeHtml(back),
                                    escapeHtml(note.sourceSentence),
                                    escapeHtml(note.documentTitleSnapshot.orEmpty()),
                                    "",
                                    note.noteKind.name,
                                    note.id,
                                ),
                                front,
                            )
                        }

                        LearningNoteKind.VOCABULARY -> {
                            val front = note.surfaceForm.ifBlank { note.lemma }
                            val back = note.contextualMeaning
                            Triple(
                                MODEL_ID_BASIC,
                                listOf(
                                    escapeHtml(front),
                                    escapeHtml(back),
                                    escapeHtml(note.sourceSentence),
                                    escapeHtml(note.documentTitleSnapshot.orEmpty()),
                                    "",
                                    note.noteKind.name,
                                    note.id,
                                ),
                                front,
                            )
                        }
                    }

                    val noteRow = ContentValues().apply {
                        put("id", ankiNoteId)
                        put("guid", guid)
                        put("mid", modelId)
                        put("mod", nowSec)
                        put("usn", 0)
                        put("tags", tagsField)
                        put("flds", fields.joinToString(FIELD_SEPARATOR))
                        put("sfld", sortField)
                        put("csum", ankiChecksum(sortField))
                        put("flags", 0)
                        put("data", "")
                    }
                    db.insertOrThrow("notes", null, noteRow)
                    exportedNotes++

                    val cardsToWrite = if (noteCards.isNotEmpty()) {
                        noteCards
                    } else {
                        listOf(
                            StudyCard(
                                id = "synthetic-${note.id}",
                                learningNoteId = note.id,
                                cardType = CardType.WORD_RECOGNITION,
                                templateId = "tpl-default",
                                deckId = LearningDeck.DEFAULT_DECK_ID,
                                siblingGroupId = note.id,
                                createdAt = nowMillis,
                                updatedAt = nowMillis,
                            ),
                        )
                    }

                    cardsToWrite.forEachIndexed { idx, card ->
                        val ankiDeckId = deckAnkiIds[card.deckId] ?: defaultDeckId
                        val st = schedulingStates[card.id]
                        val ankiType = when (st?.learningState) {
                            LearningState.REVIEW -> 2
                            LearningState.LEARNING -> 1
                            LearningState.RELEARNING -> 3
                            else -> 0
                        }
                        val ankiQueue = if (card.suspended) -1 else ankiType
                        val ivlDays = ((st?.scheduledIntervalMs ?: 0L) / 86_400_000L).toInt().coerceAtLeast(0)
                        val ord = when (card.cardType) {
                            CardType.MULTI_CLOZE_PASSAGE -> ((card.frontConfig.clozeIndex ?: (idx + 1)) - 1).coerceAtLeast(0)
                            else -> idx
                        }
                        val cardRow = ContentValues().apply {
                            put("id", ++ankiCardSeq)
                            put("nid", ankiNoteId)
                            put("did", ankiDeckId)
                            put("ord", ord)
                            put("mod", nowSec)
                            put("usn", 0)
                            put("type", ankiType)
                            put("queue", ankiQueue)
                            put("due", if (ankiType == 0) exportedCards + 1 else ivlDays)
                            put("ivl", ivlDays)
                            put("factor", 2500)
                            put("reps", st?.reviewCount ?: 0)
                            put("lapses", st?.lapseCount ?: 0)
                            put("left", 0)
                            put("odue", 0)
                            put("odid", 0)
                            put("flags", 0)
                            put("data", "")
                        }
                        db.insertOrThrow("cards", null, cardRow)
                        exportedCards++
                    }
                }
            } finally {
                db.close()
            }

            val dbBytes = dbFile.readBytes()
            val mediaJsonBytes = JSONObject(mediaManifest as Map<*, *>).toString().toByteArray(Charsets.UTF_8)

            val baos = ByteArrayOutputStream()
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("collection.anki21"))
                zos.write(dbBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("collection.anki2"))
                zos.write(dbBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("media"))
                zos.write(mediaJsonBytes)
                zos.closeEntry()

                for ((indexKey, bytes) in mediaBytesByIndex) {
                    zos.putNextEntry(ZipEntry(indexKey))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }

            return ApkgExportOutput(
                bytes = baos.toByteArray(),
                suggestedFileName = "tomevo-deck.apkg",
                noteCount = exportedNotes,
                cardCount = exportedCards,
                mediaCount = mediaBytesByIndex.size,
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * Parses and validates an `.apkg` archive safely with zip-slip path-traversal protection
     * and size limits.
     */
    fun parseApkg(
        archiveBytes: ByteArray,
        workDir: File,
        maxArchiveBytes: Int = MAX_ARCHIVE_BYTES,
        maxUncompressedBytes: Long = MAX_UNCOMPRESSED_BYTES,
    ): ApkgImportPayload {
        require(archiveBytes.isNotEmpty()) { "APKG archive is empty." }
        require(archiveBytes.size <= maxArchiveBytes) {
            "APKG archive exceeds maximum allowed size ($maxArchiveBytes bytes)."
        }

        val tempDir = File(workDir, "apkg-import-${UUID.randomUUID()}").apply { mkdirs() }
        val warnings = mutableListOf<String>()
        val extractedEntries = LinkedHashMap<String, ByteArray>()

        try {
            var entryCount = 0
            var totalBytes = 0L
            val canonicalRoot = tempDir.canonicalPath

            ZipInputStream(ByteArrayInputStream(archiveBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    require(entryCount <= MAX_ZIP_ENTRIES) { "APKG contains too many entries." }

                    val rawName = entry.name
                    validateSafeZipEntryName(rawName, tempDir, canonicalRoot)

                    if (!entry.isDirectory) {
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (true) {
                            val read = zis.read(buf)
                            if (read <= 0) break
                            totalBytes += read
                            require(totalBytes <= maxUncompressedBytes) {
                                "APKG uncompressed content exceeds safety limit."
                            }
                            out.write(buf, 0, read)
                        }
                        extractedEntries[rawName] = out.toByteArray()
                    }
                    zis.closeEntry()
                }
            }

            val dbBytes = extractedEntries["collection.anki21"]
                ?: extractedEntries["collection.anki2"]
                ?: throw IllegalArgumentException("APKG does not contain collection.anki21 or collection.anki2.")

            val dbFile = File(tempDir, "import.sqlite")
            dbFile.writeBytes(dbBytes)

            // Parse media manifest safely
            val mediaByFileName = LinkedHashMap<String, ImportedMediaFile>()
            extractedEntries["media"]?.let { manifestBytes ->
                val manifestObj = runCatching { JSONObject(String(manifestBytes, Charsets.UTF_8)) }.getOrNull()
                if (manifestObj != null) {
                    val keys = manifestObj.keys()
                    while (keys.hasNext()) {
                        val indexKey = keys.next()
                        val rawMediaName = manifestObj.optString(indexKey, "")
                        val safeName = sanitizeMediaFileName(rawMediaName)
                        if (safeName == null) {
                            warnings += "Skipped unsafe media filename '$rawMediaName'."
                            continue
                        }
                        val ext = safeName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        if (ext !in ALLOWED_IMAGE_EXTENSIONS) continue
                        val fileBytes = extractedEntries[indexKey] ?: continue
                        mediaByFileName[safeName] = ImportedMediaFile(safeName, fileBytes)
                    }
                }
            }

            val importedNotes = mutableListOf<ImportedApkgNote>()
            val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            try {
                // Read model metadata and deck names from col
                val modelsById = HashMap<Long, JSONObject>()
                val deckNamesById = HashMap<Long, String>()
                db.rawQuery("SELECT models, decks FROM col LIMIT 1", null).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val modelsObj = runCatching { JSONObject(cursor.getString(0)) }.getOrNull()
                        modelsObj?.keys()?.forEach { k ->
                            k.toLongOrNull()?.let { id -> modelsById[id] = modelsObj.getJSONObject(k) }
                        }
                        val decksObj = runCatching { JSONObject(cursor.getString(1)) }.getOrNull()
                        decksObj?.keys()?.forEach { k ->
                            k.toLongOrNull()?.let { id ->
                                deckNamesById[id] = decksObj.getJSONObject(k).optString("name", "Default")
                            }
                        }
                    }
                }

                // Map noteId -> primary deck name from cards
                val deckByNoteId = HashMap<Long, String>()
                db.rawQuery("SELECT nid, did FROM cards", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val nid = cursor.getLong(0)
                        val did = cursor.getLong(1)
                        deckByNoteId.putIfAbsent(nid, deckNamesById[did] ?: "Default")
                    }
                }

                db.rawQuery("SELECT id, guid, mid, tags, flds FROM notes", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val nid = cursor.getLong(0)
                        val guid = cursor.getString(1).orEmpty().ifBlank { "apkg-$nid" }
                        val mid = cursor.getLong(2)
                        val rawTags = cursor.getString(3).orEmpty()
                        val fields = cursor.getString(4).orEmpty().split(FIELD_SEPARATOR)
                        val tags = rawTags.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                        val deckName = deckByNoteId[nid] ?: "Default"
                        val model = modelsById[mid]
                        val modelType = model?.optInt("type", 0) ?: 0
                        val modelName = model?.optString("name", "").orEmpty()

                        val parsed = decodeAnkiNote(
                            guid = guid,
                            modelType = modelType,
                            modelName = modelName,
                            fields = fields,
                            tags = tags,
                            deckName = deckName,
                        )
                        if (parsed != null) {
                            importedNotes += parsed
                        }
                    }
                }
            } finally {
                db.close()
            }

            return ApkgImportPayload(
                notes = importedNotes,
                mediaByFileName = mediaByFileName,
                warnings = warnings,
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * Parses an Anki 2.1.54+ Headered TSV file (`#separator:tab`, `#notetype:...`, `#deck:...`,
     * `#tags column:...`, `#guid column:...`) into [ImportedApkgNote] rows supporting Basic,
     * Basic (and reversed card), and Multi-Cloze notes.
     */
    fun parseAnkiHeaderedTsv(content: String): List<ImportedApkgNote> {
        val lines = content.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        var separator = '\t'
        var noteType = "Basic"
        var deckName = "Default"
        var guidColumn = -1 // 1-based in Anki headers
        var tagsColumn = -1
        var columns = emptyList<String>()
        val dataLines = mutableListOf<String>()

        for (line in lines) {
            if (line.startsWith("#")) {
                val lower = line.lowercase(Locale.ROOT)
                when {
                    lower.startsWith("#separator:") -> {
                        val valStr = line.substringAfter(':').trim().lowercase(Locale.ROOT)
                        separator = when (valStr) {
                            "tab", "\\t" -> '\t'
                            "comma", "," -> ','
                            "semicolon", ";" -> ';'
                            else -> valStr.firstOrNull() ?: '\t'
                        }
                    }
                    lower.startsWith("#notetype:") -> noteType = line.substringAfter(':').trim()
                    lower.startsWith("#deck:") -> deckName = line.substringAfter(':').trim().ifBlank { "Default" }
                    lower.startsWith("#guid column:") -> guidColumn = line.substringAfter(':').trim().toIntOrNull() ?: -1
                    lower.startsWith("#tags column:") -> tagsColumn = line.substringAfter(':').trim().toIntOrNull() ?: -1
                    lower.startsWith("#columns:") -> {
                        columns = line.substringAfter(':').split(separator).map { it.trim().lowercase(Locale.ROOT) }
                    }
                }
            } else if (line.isNotBlank()) {
                dataLines += line
            }
        }

        val isClozeType = noteType.contains("cloze", ignoreCase = true)
        val isReversedType = noteType.contains("reversed", ignoreCase = true)
        val result = mutableListOf<ImportedApkgNote>()

        for ((rowIdx, rawLine) in dataLines.withIndex()) {
            val cols = rawLine.split(separator)
            if (cols.isEmpty()) continue
            val guidIdx = if (guidColumn > 0) guidColumn - 1 else columns.indexOf("guid")
            val tagsIdx = if (tagsColumn > 0) tagsColumn - 1 else columns.indexOf("tags")

            val guid = cols.getOrNull(guidIdx)?.trim()?.takeIf { it.isNotEmpty() }
                ?: "anki-tsv-${stableGuid("$rowIdx:$rawLine")}"
            val tags = cols.getOrNull(tagsIdx)?.trim()
                ?.split(Regex("\\s+"))
                ?.filter { it.isNotBlank() }
                .orEmpty()

            val fieldCols = cols.filterIndexed { i, _ -> i != guidIdx && i != tagsIdx }
            val f0 = stripHtml(fieldCols.getOrNull(0).orEmpty()).trim()
            val f1 = stripHtml(fieldCols.getOrNull(1).orEmpty()).trim()
            if (f0.isEmpty()) continue

            val hasCloze = ClozeEngine.distinctMultiClozeIndices(f0).isNotEmpty()
            val kind = when {
                isClozeType || hasCloze -> LearningNoteKind.PASSAGE_CLOZE
                else -> LearningNoteKind.CONCEPT_QA
            }
            if (kind != LearningNoteKind.PASSAGE_CLOZE && f1.isEmpty()) continue

            result += ImportedApkgNote(
                externalGuid = guid,
                noteKind = kind,
                promptFront = f0,
                answerBack = f1.ifBlank { ClozeEngine.parseMultiCloze(f0).joinToString(" · ") { it.answer } },
                sourceSentence = f0,
                formulaLatex = null,
                tags = tags,
                deckName = deckName,
                imageFileName = null,
                occlusionMasks = emptyList(),
                hideAllOcclusion = false,
                reversedAlso = isReversedType && kind != LearningNoteKind.PASSAGE_CLOZE,
            )
        }
        return result
    }

    private fun decodeAnkiNote(
        guid: String,
        modelType: Int,
        modelName: String,
        fields: List<String>,
        tags: List<String>,
        deckName: String,
    ): ImportedApkgNote? {
        val raw0 = fields.getOrNull(0).orEmpty()
        val raw1 = fields.getOrNull(1).orEmpty()

        // 1. Tomevo Image Occlusion or generic Anki Image Occlusion
        val isOcclusionModel = modelName.contains("occlusion", ignoreCase = true) ||
            (fields.size >= 5 && fields[4].trim().startsWith("[") && fields[4].contains("\"width\""))
        if (isOcclusionModel) {
            val imgName = extractImgSrc(raw0) ?: extractImgSrc(raw1)
            val header = stripHtml(fields.getOrNull(2).orEmpty()).ifBlank { "Image Occlusion" }
            val extra = stripHtml(fields.getOrNull(3).orEmpty()).ifBlank { header }
            val masks = fields.getOrNull(4)?.let { rawJson ->
                runCatching { json.decodeFromString<List<OcclusionRect>>(rawJson) }.getOrNull()
            }.orEmpty()
            val hideAll = fields.getOrNull(5)?.trim() == "1"
            val effectiveMasks = masks.ifEmpty {
                listOf(OcclusionRect(id = "mask-1", x = 0.25f, y = 0.25f, width = 0.5f, height = 0.5f, label = header))
            }
            return ImportedApkgNote(
                externalGuid = fields.getOrNull(6)?.takeIf { it.isNotBlank() } ?: guid,
                noteKind = LearningNoteKind.IMAGE_OCCLUSION,
                promptFront = header,
                answerBack = extra,
                sourceSentence = header,
                formulaLatex = null,
                tags = tags,
                deckName = deckName,
                imageFileName = imgName,
                occlusionMasks = effectiveMasks,
                hideAllOcclusion = hideAll,
            )
        }

        // 2. Multi-Cloze model or Cloze syntax
        val clean0 = stripHtml(raw0).trim()
        val clean1 = stripHtml(raw1).trim()
        if (modelType == 1 || modelName.contains("cloze", ignoreCase = true) || ClozeEngine.distinctMultiClozeIndices(clean0).isNotEmpty()) {
            if (clean0.isEmpty()) return null
            val effectivePassage = if (ClozeEngine.distinctMultiClozeIndices(clean0).isNotEmpty()) {
                clean0
            } else {
                "{{c1::$clean0}}"
            }
            val extra = clean1.ifBlank { ClozeEngine.parseMultiCloze(effectivePassage).joinToString(" · ") { it.answer } }
            return ImportedApkgNote(
                externalGuid = fields.getOrNull(3)?.takeIf { it.isNotBlank() } ?: guid,
                noteKind = LearningNoteKind.PASSAGE_CLOZE,
                promptFront = effectivePassage,
                answerBack = extra,
                sourceSentence = effectivePassage,
                formulaLatex = null,
                tags = tags,
                deckName = deckName,
                imageFileName = null,
                occlusionMasks = emptyList(),
                hideAllOcclusion = false,
            )
        }

        // 3. Formula or Basic / Concept Q&A / Vocabulary
        if (clean0.isEmpty()) return null
        val explicitLatex = fields.getOrNull(4)?.trim()?.takeIf { it.isNotEmpty() }
            ?: extractMathJaxFormula(raw1)
        val explicitKind = fields.getOrNull(5)?.trim()?.let {
            runCatching { LearningNoteKind.valueOf(it) }.getOrNull()
        }
        val inferredKind = when {
            explicitKind != null -> explicitKind
            !explicitLatex.isNullOrBlank() -> LearningNoteKind.FORMULA
            clean0.split(Regex("\\s+")).size <= 3 && !clean0.contains('?') -> LearningNoteKind.VOCABULARY
            else -> LearningNoteKind.CONCEPT_QA
        }
        val example = stripHtml(fields.getOrNull(2).orEmpty()).trim().ifBlank { clean0 }
        val back = clean1.ifBlank { explicitLatex.orEmpty() }
        if (back.isEmpty()) return null

        return ImportedApkgNote(
            externalGuid = fields.getOrNull(6)?.takeIf { it.isNotBlank() } ?: guid,
            noteKind = inferredKind,
            promptFront = clean0,
            answerBack = back,
            sourceSentence = example,
            formulaLatex = explicitLatex,
            tags = tags,
            deckName = deckName,
            imageFileName = null,
            occlusionMasks = emptyList(),
            hideAllOcclusion = false,
            reversedAlso = modelName.contains("reversed", ignoreCase = true),
        )
    }

    internal fun validateSafeZipEntryName(rawName: String, rootDir: File, canonicalRoot: String) {
        require(rawName.isNotBlank()) { "ZIP entry name is blank." }
        require('\u0000' !in rawName) { "ZIP entry name contains null byte." }
        require(!rawName.startsWith("/") && !rawName.startsWith("\\")) {
            "ZIP entry '$rawName' uses absolute path."
        }
        require(!rawName.contains("..")) {
            "ZIP entry '$rawName' contains path traversal sequence."
        }
        val resolved = File(rootDir, rawName).canonicalPath
        require(resolved == canonicalRoot || resolved.startsWith(canonicalRoot + File.separator)) {
            "ZIP entry '$rawName' escapes extraction root."
        }
    }

    private fun sanitizeMediaFileName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || ".." in trimmed || "/" in trimmed || "\\" in trimmed || '\u0000' in trimmed) {
            return null
        }
        return trimmed
    }

    private fun renderOcclusionOverlaySvg(masks: List<OcclusionRect>): String = buildString {
        append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 1000">""")
        masks.forEachIndexed { idx, rect ->
            val x = (rect.x * 1000f).toInt()
            val y = (rect.y * 1000f).toInt()
            val w = (rect.width * 1000f).toInt().coerceAtLeast(1)
            val h = (rect.height * 1000f).toInt().coerceAtLeast(1)
            append("""<rect x="$x" y="$y" width="$w" height="$h" fill="#D97706" fill-opacity="0.88" stroke="#FFFFFF" stroke-width="4" rx="8"/>""")
            val label = escapeHtml(rect.label.takeIf { it.isNotBlank() } ?: "${idx + 1}")
            append("""<text x="${x + w / 2}" y="${y + h / 2}" fill="#FFFFFF" font-size="28" text-anchor="middle" dominant-baseline="central">$label</text>""")
        }
        append("</svg>")
    }

    private fun createAnkiSchema(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE col (
                id integer primary key, crt integer not null, mod integer not null,
                scm integer not null, ver integer not null, dty integer not null,
                usn integer not null, ls integer not null, conf text not null,
                models text not null, decks text not null, dconf text not null,
                tags text not null
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE notes (
                id integer primary key, guid text not null, mid integer not null,
                mod integer not null, usn integer not null, tags text not null,
                flds text not null, sfld text not null, csum integer not null,
                flags integer not null, data text not null
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE cards (
                id integer primary key, nid integer not null, did integer not null,
                ord integer not null, mod integer not null, usn integer not null,
                type integer not null, queue integer not null, due integer not null,
                ivl integer not null, factor integer not null, reps integer not null,
                lapses integer not null, left integer not null, odue integer not null,
                odid integer not null, flags integer not null, data text not null
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE revlog (
                id integer primary key, cid integer not null, usn integer not null,
                ease integer not null, ivl integer not null, lastIvl integer not null,
                factor integer not null, time integer not null, type integer not null
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE TABLE graves (usn integer not null, oid integer not null, type integer not null)")
        db.execSQL("CREATE INDEX ix_notes_usn ON notes (usn)")
        db.execSQL("CREATE INDEX ix_cards_usn ON cards (usn)")
        db.execSQL("CREATE INDEX ix_cards_nid ON cards (nid)")
        db.execSQL("CREATE INDEX ix_cards_sched ON cards (did, queue, due)")
    }

    private fun buildAnkiDeckJson(id: Long, name: String, nowSec: Long): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("mod", nowSec)
        put("usn", 0)
        put("lrnToday", JSONArray(listOf(0, 0)))
        put("revToday", JSONArray(listOf(0, 0)))
        put("newToday", JSONArray(listOf(0, 0)))
        put("timeToday", JSONArray(listOf(0, 0)))
        put("collapsed", false)
        put("desc", "")
        put("dyn", 0)
        put("conf", 1)
    }

    private fun buildModelFields(names: List<String>): JSONArray = JSONArray().apply {
        names.forEachIndexed { idx, name ->
            put(
                JSONObject().apply {
                    put("name", name)
                    put("ord", idx)
                    put("sticky", false)
                    put("rtl", false)
                    put("font", "Arial")
                    put("size", 20)
                },
            )
        }
    }

    private fun buildBasicModelJson(nowSec: Long): JSONObject = JSONObject().apply {
        put("id", MODEL_ID_BASIC)
        put("name", "Tomevo Basic")
        put("type", 0)
        put("mod", nowSec)
        put("usn", 0)
        put("sortf", 0)
        put("did", 1)
        put("flds", buildModelFields(listOf("Front", "Back", "Example", "Source", "FormulaLatex", "NoteKind", "TomevoNoteId")))
        put(
            "tmpls",
            JSONArray().put(
                JSONObject().apply {
                    put("name", "Card 1")
                    put("ord", 0)
                    put("qfmt", "{{Front}}")
                    put("afmt", "{{FrontSide}}<hr id=answer>{{Back}}<br><small>{{Example}}</small>")
                },
            ),
        )
        put("css", ".card { font-family: sans-serif; font-size: 18px; text-align: center; }")
    }

    private fun buildClozeModelJson(nowSec: Long): JSONObject = JSONObject().apply {
        put("id", MODEL_ID_CLOZE)
        put("name", "Tomevo Cloze")
        put("type", 1)
        put("mod", nowSec)
        put("usn", 0)
        put("sortf", 0)
        put("did", 1)
        put("flds", buildModelFields(listOf("Text", "Extra", "Source", "TomevoNoteId")))
        put(
            "tmpls",
            JSONArray().put(
                JSONObject().apply {
                    put("name", "Cloze")
                    put("ord", 0)
                    put("qfmt", "{{cloze:Text}}")
                    put("afmt", "{{cloze:Text}}<br>{{Extra}}")
                },
            ),
        )
        put("css", ".card { font-family: sans-serif; font-size: 18px; } .cloze { font-weight: bold; color: #2563EB; }")
    }

    private fun buildImageOcclusionModelJson(nowSec: Long): JSONObject = JSONObject().apply {
        put("id", MODEL_ID_OCCLUSION)
        put("name", "Tomevo Image Occlusion")
        put("type", 0)
        put("mod", nowSec)
        put("usn", 0)
        put("sortf", 2)
        put("did", 1)
        put("flds", buildModelFields(listOf("Image", "MaskOverlay", "Header", "Extra", "OcclusionJson", "HideAll", "TomevoNoteId")))
        put(
            "tmpls",
            JSONArray().put(
                JSONObject().apply {
                    put("name", "Occlusion")
                    put("ord", 0)
                    put("qfmt", "<div>{{Header}}</div><div class='io-wrap'>{{Image}}{{MaskOverlay}}</div>")
                    put("afmt", "<div>{{Header}}</div><div class='io-wrap'>{{Image}}</div><hr id=answer>{{Extra}}")
                },
            ),
        )
        put("css", ".io-wrap { position: relative; display: inline-block; } .io-wrap img:nth-child(2) { position: absolute; inset: 0; width: 100%; height: 100%; }")
    }

    private fun stableGuid(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun ankiChecksum(sortField: String): Long {
        val digest = MessageDigest.getInstance("SHA-1").digest(sortField.toByteArray(Charsets.UTF_8))
        var value = 0L
        for (i in 0 until 4) {
            value = (value shl 8) or (digest[i].toLong() and 0xFFL)
        }
        return value
    }

    private fun sanitizeToken(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40).ifBlank { "item" }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("\n", "<br>")

    private fun stripHtml(raw: String): String = raw
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&nbsp;", " ")

    private fun extractImgSrc(html: String): String? =
        Regex("""<img[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun extractMathJaxFormula(raw: String): String? {
        val block = Regex("""\\\[([\s\S]+?)\\\]""").find(raw)?.groupValues?.getOrNull(1)?.trim()
        if (!block.isNullOrEmpty()) return block
        val inline = Regex("""\\\(([\s\S]+?)\\\)""").find(raw)?.groupValues?.getOrNull(1)?.trim()
        return inline?.takeIf { it.isNotEmpty() }
    }
}
