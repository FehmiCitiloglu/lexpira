package com.lexpira.core.pdfedit

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thread-safe bootstrap and resource helpers for `PDFBox-Android 2.0.27.0`.
 *
 * Keeps PDFBox initialization lazy so application cold-start time is unaffected,
 * and configures bounded temp-file-backed scratch memory so large PDFs never exhaust heap.
 */
object PdfBoxBootstrap {

    private val initialized = AtomicBoolean(false)

    /** Max file size accepted into the mutation pipeline (256 MiB guardrail against zip/object bombs). */
    const val MAX_PDF_BYTES: Long = 256L * 1024L * 1024L

    /** Max in-RAM buffer before PDFBox spills streams to temp scratch files (16 MiB). */
    private const val MAX_MAIN_MEMORY_BYTES: Long = 16L * 1024L * 1024L

    fun ensureInitialized(context: Context?) {
        if (initialized.get()) return
        if (context != null) {
            runCatching {
                PDFBoxResourceLoader.init(context.applicationContext)
                initialized.set(true)
            }
        }
    }

    fun boundedMemorySetting(tempDir: File?): MemoryUsageSetting {
        val setting = MemoryUsageSetting.setupMixed(MAX_MAIN_MEMORY_BYTES)
        if (tempDir != null) {
            tempDir.mkdirs()
            setting.setTempDir(tempDir)
        }
        return setting
    }

    fun loadDocument(file: File, password: String?, tempDir: File? = null): PDDocument {
        require(file.exists() && file.isFile) { "PDF file does not exist: ${file.name}" }
        require(file.length() in 16L..MAX_PDF_BYTES) { "PDF file size out of safe bounds: ${file.length()} bytes" }
        val mem = boundedMemorySetting(tempDir)
        return if (password != null) {
            PDDocument.load(file, password, mem)
        } else {
            PDDocument.load(file, mem)
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256(text: String): String = sha256(text.toByteArray(Charsets.UTF_8))

    /**
     * Resolves a font capable of encoding [sampleText] (including Turkish/Unicode characters such as
     * `ğüşöçıİ`). Embeds a subset TrueType font (`PDType0Font`) from verified bundled/system Unicode
     * fonts whenever non-WinAnsi characters are present or [PdfFontChoice.UNICODE_SANS] is requested.
     *
     * Never silently crashes on WinAnsi encoding errors: falls back to safe transliteration with
     * [ResolvedFont.substituted] = true and an explicit note.
     */
    data class ResolvedFont(
        val font: PDFont,
        val isEmbeddedUnicode: Boolean,
        val substituted: Boolean,
        val substitutionNote: String?,
        val safeText: String,
    )

    fun resolveFont(
        doc: PDDocument,
        context: Context?,
        choice: PdfFontChoice,
        sampleText: String,
    ): ResolvedFont {
        val needsUnicode = choice == PdfFontChoice.UNICODE_SANS || !canEncodeWinAnsi(sampleText)
        if (needsUnicode) {
            loadUnicodeTrueTypeFont(doc, context)?.let { ttf ->
                val encodable = filterEncodable(ttf, sampleText)
                return ResolvedFont(
                    font = ttf,
                    isEmbeddedUnicode = true,
                    substituted = choice != PdfFontChoice.UNICODE_SANS,
                    substitutionNote = if (choice != PdfFontChoice.UNICODE_SANS) {
                        "Embedded Unicode TrueType font used so non-Latin-1 characters remain readable and searchable."
                    } else {
                        null
                    },
                    safeText = encodable,
                )
            }
        }

        val type1 = when (choice) {
            PdfFontChoice.HELVETICA, PdfFontChoice.UNICODE_SANS -> PDType1Font.HELVETICA
            PdfFontChoice.TIMES -> PDType1Font.TIMES_ROMAN
            PdfFontChoice.COURIER -> PDType1Font.COURIER
        }
        val asciiSafe = if (canEncodeWinAnsi(sampleText)) {
            sampleText
        } else {
            transliterateToWinAnsi(sampleText)
        }
        val substituted = asciiSafe != sampleText
        return ResolvedFont(
            font = type1,
            isEmbeddedUnicode = false,
            substituted = substituted,
            substitutionNote = if (substituted) {
                "No system Unicode TTF was available; non-WinAnsi glyphs were substituted with Standard-14 ${type1.name}."
            } else {
                null
            },
            safeText = asciiSafe,
        )
    }

    private fun loadUnicodeTrueTypeFont(doc: PDDocument, context: Context?): PDType0Font? {
        // 1. Check PDFBox-Android's bundled LiberationSans TTF inside Android assets if available.
        if (context != null) {
            val assetCandidates = listOf(
                "com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf",
                "fonts/NotoSans-Regular.ttf",
            )
            for (assetPath in assetCandidates) {
                val loaded = runCatching {
                    context.assets.open(assetPath).use { stream ->
                        PDType0Font.load(doc, stream, true)
                    }
                }.getOrNull()
                if (loaded != null) return loaded
            }
        }

        // 2. Check classpath resource (JVM tests or bundled JAR resources).
        val cl = PdfBoxBootstrap::class.java.classLoader
        val cpCandidates = listOf(
            "com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf",
            "org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf",
        )
        for (cp in cpCandidates) {
            val loaded = runCatching {
                cl?.getResourceAsStream(cp)?.use { stream ->
                    PDType0Font.load(doc, stream, true)
                }
            }.getOrNull()
            if (loaded != null) return loaded
        }

        // 3. Check standard Android & JVM/macOS/Linux system Unicode TTF fonts.
        val systemCandidates = listOf(
            "/system/fonts/Roboto-Regular.ttf",
            "/system/fonts/NotoSans-Regular.ttf",
            "/system/fonts/DroidSans.ttf",
            "/Library/Fonts/Arial Unicode.ttf",
            "/System/Library/Fonts/Supplemental/Arial.ttf",
            "/System/Library/Fonts/Supplemental/Arial Unicode.ttf",
            "/System/Library/Fonts/Geneva.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
        )
        for (path in systemCandidates) {
            val file = File(path)
            if (file.exists() && file.isFile && file.canRead()) {
                val loaded = runCatching {
                    FileInputStream(file).use { stream ->
                        PDType0Font.load(doc, stream, true)
                    }
                }.getOrNull()
                if (loaded != null) return loaded
            }
        }
        return null
    }

    private fun filterEncodable(font: PDFont, text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (ch == '\n' || ch == '\r' || ch == '\t') {
                sb.append(ch)
                continue
            }
            val ok = runCatching { font.encode(ch.toString()) }.isSuccess
            sb.append(if (ok) ch else ' ')
        }
        return sb.toString()
    }

    private fun canEncodeWinAnsi(text: String): Boolean {
        for (ch in text) {
            if (ch == '\n' || ch == '\r' || ch == '\t') continue
            if (ch.code > 0xFF) return false
            val ok = runCatching { PDType1Font.HELVETICA.encode(ch.toString()) }.isSuccess
            if (!ok) return false
        }
        return true
    }

    private fun transliterateToWinAnsi(text: String): String {
        val map = mapOf(
            'ğ' to 'g', 'Ğ' to 'G',
            'ş' to 's', 'Ş' to 'S',
            'ı' to 'i', 'İ' to 'I',
            'ç' to 'c', 'Ç' to 'C',
            'ö' to 'o', 'Ö' to 'O',
            'ü' to 'u', 'Ü' to 'U',
            '–' to '-', '—' to '-',
            '“' to '"', '”' to '"',
            '‘' to '\'', '’' to '\'',
        )
        val sb = StringBuilder(text.length)
        for (ch in text) {
            val mapped = map[ch] ?: ch
            if (mapped == '\n' || mapped == '\r' || mapped == '\t') {
                sb.append(mapped)
            } else if (mapped.code in 0x20..0x7E) {
                sb.append(mapped)
            } else {
                val ok = runCatching { PDType1Font.HELVETICA.encode(mapped.toString()) }.isSuccess
                sb.append(if (ok) mapped else '?')
            }
        }
        return sb.toString()
    }
}
