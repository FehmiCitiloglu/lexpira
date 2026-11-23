package com.lexpira.core.pdf

import android.content.Context
import android.net.Uri
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.PdfCatalogMetadata
import com.lexpira.core.document.PdfCatalogParseResult
import com.lexpira.core.document.TocEntry
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.zip.Inflater

/**
 * Pure-Kotlin, zero-dependency, read-only PDF Catalog parser.
 *
 * Extracts:
 * - Hierarchical `/Outlines` Table of Contents (resolving indirect page references,
 *   `/GoTo` actions, and named `/Dests` trees)
 * - Document `/Info` dictionary fields (`/Title`, `/Author`, `/Subject`, `/Keywords`,
 *   `/Creator`, `/Producer`)
 * - Catalog `/Metadata` XMP stream (uncompressed or FlateDecode)
 *
 * Supports classic `xref` tables + `/Prev` chains, PDF 1.5+ cross-reference streams
 * (`/Type /XRef` with FlateDecode + PNG predictors 10..15 / TIFF predictor 2), and
 * compressed object streams (`/Type /ObjStm`).
 *
 * Strict safety guarantees:
 * - Read-only; never mutates source bytes.
 * - Bounded memory/time (guards on decompression size, recursion depth, outline node
 *   count, and xref chain hops).
 * - Encrypted or malformed PDFs gracefully return an empty result instead of throwing.
 */
object PdfCatalogParser {

    private const val MAX_TRAILER_SCAN_BYTES = 8192
    private const val MAX_PREV_HOPS = 16
    private const val MAX_DECOMPRESSED_BYTES = 8 * 1024 * 1024
    private const val MAX_XMP_BYTES = 256 * 1024
    private const val MAX_OUTLINE_NODES = 4096
    private const val MAX_OUTLINE_DEPTH = 16
    private const val MAX_PAGE_TREE_DEPTH = 64
    private const val MAX_NAME_TREE_NODES = 4096
    private const val MAX_STREAM_READ_BYTES = 16 * 1024 * 1024
    private const val MAX_URI_FALLBACK_BYTES = 48 * 1024 * 1024

    fun parse(bytes: ByteArray): PdfCatalogParseResult = runCatching {
        if (bytes.size < 16) return PdfCatalogParseResult()
        ByteArraySource(bytes).use { source ->
            ParserSession(source).parse()
        }
    }.getOrDefault(PdfCatalogParseResult())

    fun parse(file: File): PdfCatalogParseResult = runCatching {
        if (!file.exists() || !file.isFile || file.length() < 16L) return PdfCatalogParseResult()
        RandomAccessFileSource(file).use { source ->
            ParserSession(source).parse()
        }
    }.getOrDefault(PdfCatalogParseResult())

    fun parse(context: Context, source: DocumentSource): PdfCatalogParseResult = when (source) {
        is DocumentSource.LocalCopy -> parse(File(source.absolutePath))
        is DocumentSource.ReferencedUri -> parseUri(context, Uri.parse(source.uri))
    }

    fun parseUri(context: Context, uri: Uri): PdfCatalogParseResult = runCatching {
        if (uri.scheme == "file") {
            val path = uri.path ?: return PdfCatalogParseResult()
            return parse(File(path))
        }
        // Try seeking directly via ParcelFileDescriptor first (zero full-file copy into RAM).
        val pfdResult = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val len = pfd.statSize
                if (len in 16L..Long.MAX_VALUE) {
                    FileChannelSource(java.io.FileInputStream(pfd.fileDescriptor).channel, len).use { src ->
                        ParserSession(src).parse()
                    }
                } else {
                    null
                }
            }
        }.getOrNull()
        if (pfdResult != null) return pfdResult

        // Fallback for non-seekable content providers, capped in memory.
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (total < MAX_URI_FALLBACK_BYTES) {
                val read = input.read(buf, 0, minOf(buf.size, MAX_URI_FALLBACK_BYTES - total))
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
            }
            parse(out.toByteArray())
        } ?: PdfCatalogParseResult()
    }.getOrDefault(PdfCatalogParseResult())

    // ---- Seekable byte source abstraction --------------------------------------

    private interface ByteSource : Closeable {
        val length: Long
        fun readAt(offset: Long, count: Int): ByteArray
    }

    private class ByteArraySource(private val data: ByteArray) : ByteSource {
        override val length: Long get() = data.size.toLong()
        override fun readAt(offset: Long, count: Int): ByteArray {
            if (offset < 0L || offset >= data.size || count <= 0) return ByteArray(0)
            val start = offset.toInt()
            val end = minOf(data.size, start + count)
            return data.copyOfRange(start, end)
        }
        override fun close() = Unit
    }

    private class RandomAccessFileSource(file: File) : ByteSource {
        private val raf = RandomAccessFile(file, "r")
        override val length: Long = raf.length()
        override fun readAt(offset: Long, count: Int): ByteArray {
            if (offset < 0L || offset >= length || count <= 0) return ByteArray(0)
            val toRead = minOf(count.toLong(), length - offset).toInt()
            val buf = ByteArray(toRead)
            raf.seek(offset)
            raf.readFully(buf)
            return buf
        }
        override fun close() { raf.close() }
    }

    private class FileChannelSource(
        private val channel: java.nio.channels.FileChannel,
        override val length: Long,
    ) : ByteSource {
        override fun readAt(offset: Long, count: Int): ByteArray {
            if (offset < 0L || offset >= length || count <= 0) return ByteArray(0)
            val toRead = minOf(count.toLong(), length - offset).toInt()
            val bb = java.nio.ByteBuffer.allocate(toRead)
            var pos = offset
            while (bb.hasRemaining()) {
                val n = channel.read(bb, pos)
                if (n <= 0) break
                pos += n
            }
            return if (bb.position() == toRead) bb.array() else bb.array().copyOf(bb.position())
        }
        override fun close() { channel.close() }
    }

    // ---- PDF object AST --------------------------------------------------------

    private sealed interface PdfObj {
        data object Null : PdfObj
        data class Bool(val value: Boolean) : PdfObj
        data class Num(val value: Double) : PdfObj {
            val asInt: Int get() = value.toInt()
            val asLong: Long get() = value.toLong()
        }
        data class Name(val value: String) : PdfObj
        data class Str(val rawBytes: ByteArray) : PdfObj
        data class Ref(val objNum: Int, val gen: Int) : PdfObj
        data class Arr(val items: List<PdfObj>) : PdfObj
        data class Dict(val entries: Map<String, PdfObj>) : PdfObj {
            operator fun get(key: String): PdfObj? = entries[key]
        }
        data class Stream(val dict: Dict, val rawData: ByteArray) : PdfObj
    }

    private sealed interface XrefEntry {
        data class Uncompressed(val offset: Long) : XrefEntry
        data class Compressed(val objStmNum: Int, val indexInStream: Int) : XrefEntry
    }

    // ---- Parser session --------------------------------------------------------

    private class ParserSession(private val source: ByteSource) {
        private val xref = HashMap<Int, XrefEntry>()
        private val objectCache = HashMap<Int, PdfObj>()
        private val objStmCache = HashMap<Int, Map<Int, PdfObj>>()
        private val trailerEntries = LinkedHashMap<String, PdfObj>()

        fun parse(): PdfCatalogParseResult {
            val startXrefOffset = findStartXref() ?: return PdfCatalogParseResult()
            loadXrefChain(startXrefOffset)

            if (trailerEntries.containsKey("Encrypt")) {
                return PdfCatalogParseResult(encrypted = true)
            }

            val rootRef = trailerEntries["Root"] as? PdfObj.Ref ?: return PdfCatalogParseResult()
            val catalog = resolve(rootRef) as? PdfObj.Dict ?: return PdfCatalogParseResult()

            val metadata = extractMetadata(catalog)

            val pageObjToIndex = buildPageMap(catalog)
            val namedDests = buildNamedDestinations(catalog, pageObjToIndex)
            val outlines = extractOutlines(catalog, pageObjToIndex, namedDests)

            return PdfCatalogParseResult(
                outlines = outlines,
                metadata = metadata,
                encrypted = false,
            )
        }

        private fun findStartXref(): Long? {
            val scanLen = minOf(source.length, MAX_TRAILER_SCAN_BYTES.toLong()).toInt()
            val tailOffset = source.length - scanLen
            val tail = String(source.readAt(tailOffset, scanLen), StandardCharsets.ISO_8859_1)
            val idx = tail.lastIndexOf("startxref")
            if (idx < 0) return null
            val after = tail.substring(idx + "startxref".length).trimStart()
            val numStr = after.takeWhile { it.isDigit() }
            return numStr.toLongOrNull()
        }

        private fun loadXrefChain(initialOffset: Long) {
            var nextOffset: Long? = initialOffset
            val visitedOffsets = HashSet<Long>()
            var hops = 0
            while (nextOffset != null && nextOffset >= 0L && nextOffset < source.length && hops < MAX_PREV_HOPS) {
                if (!visitedOffsets.add(nextOffset)) break
                hops++
                val probe = source.readAt(nextOffset, 64)
                val probeStr = String(probe, StandardCharsets.ISO_8859_1).trimStart()
                nextOffset = if (probeStr.startsWith("xref")) {
                    parseClassicXref(nextOffset)
                } else {
                    parseXrefStream(nextOffset)
                }
            }
        }

        private fun parseClassicXref(offset: Long): Long? {
            // Read up to 2 MB window around classic xref table
            val chunkSize = minOf(source.length - offset, 2L * 1024 * 1024).toInt()
            val bytes = source.readAt(offset, chunkSize)
            val lexer = PdfLexer(bytes)
            val kw = lexer.readKeyword() ?: return null
            if (kw != "xref") return null

            while (!lexer.eof()) {
                lexer.skipWhitespaceAndComments()
                if (lexer.peekKeyword("trailer")) {
                    lexer.readKeyword()
                    break
                }
                val startObj = lexer.readInt() ?: break
                val count = lexer.readInt() ?: break
                if (count < 0 || count > 2_000_000) break
                for (i in 0 until count) {
                    val entryOffset = lexer.readLong() ?: break
                    lexer.readInt() // generation
                    val flag = lexer.readKeyword() ?: break
                    if (flag == "n") {
                        xref.putIfAbsent(startObj + i, XrefEntry.Uncompressed(entryOffset))
                    }
                }
            }

            val trailerDict = lexer.readObject() as? PdfObj.Dict ?: return null
            for ((k, v) in trailerDict.entries) {
                trailerEntries.putIfAbsent(k, v)
            }
            // Hybrid PDFs may also carry /XRefStm
            (trailerDict["XRefStm"] as? PdfObj.Num)?.asLong?.let { stmOffset ->
                parseXrefStream(stmOffset)
            }
            return (trailerDict["Prev"] as? PdfObj.Num)?.asLong
        }

        private fun parseXrefStream(offset: Long): Long? {
            val obj = readIndirectObjectAt(offset) as? PdfObj.Stream ?: return null
            val dict = obj.dict
            for ((k, v) in dict.entries) {
                trailerEntries.putIfAbsent(k, v)
            }
            val wArr = (dict["W"] as? PdfObj.Arr)?.items?.mapNotNull { (it as? PdfObj.Num)?.asInt }
                ?: return (dict["Prev"] as? PdfObj.Num)?.asLong
            if (wArr.size != 3) return (dict["Prev"] as? PdfObj.Num)?.asLong
            val (w0, w1, w2) = Triple(wArr[0], wArr[1], wArr[2])
            val rowSize = w0 + w1 + w2
            if (rowSize <= 0 || rowSize > 32) return (dict["Prev"] as? PdfObj.Num)?.asLong

            val size = (dict["Size"] as? PdfObj.Num)?.asInt ?: 0
            val indexPairs: List<Pair<Int, Int>> = (dict["Index"] as? PdfObj.Arr)?.items
                ?.mapNotNull { (it as? PdfObj.Num)?.asInt }
                ?.chunked(2)
                ?.filter { it.size == 2 }
                ?.map { it[0] to it[1] }
                ?: listOf(0 to size)

            val decoded = decodeStream(obj) ?: return (dict["Prev"] as? PdfObj.Num)?.asLong
            var pos = 0
            for ((firstObj, count) in indexPairs) {
                for (i in 0 until count) {
                    if (pos + rowSize > decoded.size) break
                    val type = if (w0 == 0) 1L else readBigEndianUInt(decoded, pos, w0)
                    val f2 = readBigEndianUInt(decoded, pos + w0, w1)
                    val f3 = readBigEndianUInt(decoded, pos + w0 + w1, w2)
                    pos += rowSize
                    val objNum = firstObj + i
                    when (type) {
                        1L -> xref.putIfAbsent(objNum, XrefEntry.Uncompressed(f2))
                        2L -> xref.putIfAbsent(objNum, XrefEntry.Compressed(f2.toInt(), f3.toInt()))
                    }
                }
            }
            return (dict["Prev"] as? PdfObj.Num)?.asLong
        }

        private fun resolve(obj: PdfObj?): PdfObj? {
            var current = obj
            var depth = 0
            while (current is PdfObj.Ref && depth < 12) {
                depth++
                current = loadObject(current.objNum)
            }
            return current
        }

        private fun loadObject(objNum: Int): PdfObj? {
            objectCache[objNum]?.let { return it }
            val entry = xref[objNum] ?: return null
            val loaded = when (entry) {
                is XrefEntry.Uncompressed -> readIndirectObjectAt(entry.offset)
                is XrefEntry.Compressed -> loadFromObjStm(entry.objStmNum, objNum)
            } ?: PdfObj.Null
            if (objectCache.size < 16_384) {
                objectCache[objNum] = loaded
            }
            return loaded
        }

        private fun loadFromObjStm(objStmNum: Int, targetObjNum: Int): PdfObj? {
            objStmCache[objStmNum]?.let { return it[targetObjNum] }
            val streamObj = loadObject(objStmNum) as? PdfObj.Stream ?: return null
            val n = (streamObj.dict["N"] as? PdfObj.Num)?.asInt ?: return null
            val first = (streamObj.dict["First"] as? PdfObj.Num)?.asInt ?: return null
            if (n <= 0 || n > 10_000 || first < 0) return null
            val decoded = decodeStream(streamObj) ?: return null
            if (first > decoded.size) return null

            val headerLexer = PdfLexer(decoded, 0, first)
            val offsets = ArrayList<Pair<Int, Int>>(n)
            for (i in 0 until n) {
                val id = headerLexer.readInt() ?: break
                val relOff = headerLexer.readInt() ?: break
                offsets += id to (first + relOff)
            }
            val parsedMap = HashMap<Int, PdfObj>(offsets.size)
            for (i in offsets.indices) {
                val (id, start) = offsets[i]
                val end = if (i + 1 < offsets.size) offsets[i + 1].second else decoded.size
                if (start in 0..decoded.size && end >= start) {
                    val objLexer = PdfLexer(decoded, start, minOf(end, decoded.size))
                    objLexer.readObject()?.let { parsedMap[id] = it }
                }
            }
            if (objStmCache.size < 256) {
                objStmCache[objStmNum] = parsedMap
            }
            return parsedMap[targetObjNum]
        }

        private fun readIndirectObjectAt(offset: Long): PdfObj? {
            if (offset < 0L || offset >= source.length) return null
            val initialChunk = source.readAt(offset, 64 * 1024)
            val lexer = PdfLexer(initialChunk)
            lexer.readInt() ?: return null
            lexer.readInt() ?: return null
            if (lexer.readKeyword() != "obj") return null
            val value = lexer.readObject() ?: return null
            if (value is PdfObj.Dict) {
                lexer.skipWhitespaceAndComments()
                if (lexer.peekKeyword("stream")) {
                    lexer.readKeyword()
                    lexer.skipStreamHeaderNewline()
                    val streamStartInFile = offset + lexer.position
                    val declaredLen = (resolve(value["Length"]) as? PdfObj.Num)?.asInt
                    val streamBytes = if (declaredLen != null && declaredLen in 0..MAX_STREAM_READ_BYTES) {
                        source.readAt(streamStartInFile, declaredLen)
                    } else {
                        // Fallback: scan up to endstream in bounded window
                        val fallbackBuf = source.readAt(streamStartInFile, minOf(256 * 1024, (source.length - streamStartInFile).toInt()))
                        val endIdx = findAscii(fallbackBuf, "endstream")
                        if (endIdx >= 0) fallbackBuf.copyOf(trimTrailingEol(fallbackBuf, endIdx)) else ByteArray(0)
                    }
                    return PdfObj.Stream(value, streamBytes)
                }
            }
            return value
        }

        private fun decodeStream(stream: PdfObj.Stream): ByteArray? {
            val filterObj = resolve(stream.dict["Filter"])
            val filters: List<String> = when (filterObj) {
                null, PdfObj.Null -> emptyList()
                is PdfObj.Name -> listOf(filterObj.value)
                is PdfObj.Arr -> filterObj.items.mapNotNull { (resolve(it) as? PdfObj.Name)?.value }
                else -> return null
            }
            val decodeParmsObj = resolve(stream.dict["DecodeParms"])
            val parmsList: List<PdfObj.Dict?> = when (decodeParmsObj) {
                is PdfObj.Dict -> listOf(decodeParmsObj)
                is PdfObj.Arr -> decodeParmsObj.items.map { resolve(it) as? PdfObj.Dict }
                else -> emptyList()
            }

            var data = stream.rawData
            for ((idx, filter) in filters.withIndex()) {
                when (filter) {
                    "FlateDecode", "Fl" -> {
                        data = inflateBounded(data) ?: return null
                        val parms = parmsList.getOrNull(idx)
                        if (parms != null) {
                            data = applyPredictor(data, parms) ?: return null
                        }
                    }
                    else -> return null
                }
            }
            return data
        }

        private fun extractMetadata(catalog: PdfObj.Dict): PdfCatalogMetadata {
            val info = resolve(trailerEntries["Info"]) as? PdfObj.Dict
            val xmpRaw = (resolve(catalog["Metadata"]) as? PdfObj.Stream)?.let { xmpStream ->
                val raw = decodeStream(xmpStream) ?: return@let null
                if (raw.size <= MAX_XMP_BYTES) {
                    String(raw, StandardCharsets.UTF_8).trim().takeIf { it.isNotEmpty() }
                } else {
                    String(raw, 0, MAX_XMP_BYTES, StandardCharsets.UTF_8).trim().takeIf { it.isNotEmpty() }
                }
            }
            return PdfCatalogMetadata(
                title = info?.get("Title")?.let(::decodePdfString),
                author = info?.get("Author")?.let(::decodePdfString),
                subject = info?.get("Subject")?.let(::decodePdfString),
                keywords = info?.get("Keywords")?.let(::decodePdfString),
                creator = info?.get("Creator")?.let(::decodePdfString),
                producer = info?.get("Producer")?.let(::decodePdfString),
                xmpRaw = xmpRaw,
            )
        }

        private fun buildPageMap(catalog: PdfObj.Dict): Map<Int, Int> {
            val pagesRef = catalog["Pages"] as? PdfObj.Ref ?: return emptyMap()
            val result = HashMap<Int, Int>()
            val visited = HashSet<Int>()

            fun walk(ref: PdfObj.Ref, depth: Int) {
                if (depth > MAX_PAGE_TREE_DEPTH || !visited.add(ref.objNum)) return
                val dict = loadObject(ref.objNum) as? PdfObj.Dict ?: return
                val type = (resolve(dict["Type"]) as? PdfObj.Name)?.value
                when (type) {
                    "Page" -> result[ref.objNum] = result.size
                    "Pages", null -> {
                        val kids = resolve(dict["Kids"]) as? PdfObj.Arr ?: return
                        for (kid in kids.items) {
                            if (kid is PdfObj.Ref) walk(kid, depth + 1)
                        }
                    }
                }
            }

            walk(pagesRef, 0)
            return result
        }

        private fun buildNamedDestinations(
            catalog: PdfObj.Dict,
            pageObjToIndex: Map<Int, Int>,
        ): Map<String, Int> {
            val destMap = HashMap<String, Int>()

            // PDF 1.1 /Dests dictionary directly on Catalog
            (resolve(catalog["Dests"]) as? PdfObj.Dict)?.entries?.forEach { (name, target) ->
                resolveDestPageIndex(target, pageObjToIndex, emptyMap())?.let { page ->
                    destMap[name] = page
                }
            }

            // PDF 1.2+ /Names -> /Dests name tree
            val namesDict = resolve(catalog["Names"]) as? PdfObj.Dict
            val destsTree = resolve(namesDict?.get("Dests")) as? PdfObj.Dict
            if (destsTree != null) {
                val visited = HashSet<Int>()
                var count = 0
                fun walkTree(node: PdfObj.Dict, depth: Int) {
                    if (depth > 32 || count >= MAX_NAME_TREE_NODES) return
                    val namesArr = resolve(node["Names"]) as? PdfObj.Arr
                    if (namesArr != null) {
                        var i = 0
                        while (i + 1 < namesArr.items.size && count < MAX_NAME_TREE_NODES) {
                            val key = decodePdfString(namesArr.items[i])
                            val value = namesArr.items[i + 1]
                            if (key != null) {
                                resolveDestPageIndex(value, pageObjToIndex, emptyMap())?.let { page ->
                                    destMap[key] = page
                                    count++
                                }
                            }
                            i += 2
                        }
                    }
                    val kidsArr = resolve(node["Kids"]) as? PdfObj.Arr
                    if (kidsArr != null) {
                        for (kid in kidsArr.items) {
                            if (count >= MAX_NAME_TREE_NODES) break
                            val kidRef = kid as? PdfObj.Ref
                            if (kidRef != null && !visited.add(kidRef.objNum)) continue
                            val kidDict = resolve(kid) as? PdfObj.Dict ?: continue
                            walkTree(kidDict, depth + 1)
                        }
                    }
                }
                walkTree(destsTree, 0)
            }

            return destMap
        }

        private fun extractOutlines(
            catalog: PdfObj.Dict,
            pageObjToIndex: Map<Int, Int>,
            namedDests: Map<String, Int>,
        ): List<TocEntry> {
            val outlinesDict = resolve(catalog["Outlines"]) as? PdfObj.Dict ?: return emptyList()
            val firstRef = outlinesDict["First"] as? PdfObj.Ref ?: return emptyList()
            val visited = HashSet<Int>()
            var nodeCounter = 0

            fun walkSiblings(startRef: PdfObj.Ref, level: Int): List<TocEntry> {
                if (level > MAX_OUTLINE_DEPTH || nodeCounter >= MAX_OUTLINE_NODES) return emptyList()
                val entries = mutableListOf<TocEntry>()
                var currentRef: PdfObj.Ref? = startRef
                while (currentRef != null && nodeCounter < MAX_OUTLINE_NODES) {
                    if (!visited.add(currentRef.objNum)) break
                    val dict = loadObject(currentRef.objNum) as? PdfObj.Dict ?: break
                    nodeCounter++

                    val rawTitle = decodePdfString(dict["Title"])?.trim().orEmpty()
                    val pageIndex = resolveOutlineItemPage(dict, pageObjToIndex, namedDests)
                    val childFirst = dict["First"] as? PdfObj.Ref
                    val children = if (childFirst != null) walkSiblings(childFirst, level + 1) else emptyList()

                    val resolvedPage = pageIndex ?: children.firstOrNull()?.pageIndex ?: 0
                    if (rawTitle.isNotEmpty()) {
                        entries += TocEntry(
                            id = "outline-${currentRef.objNum}",
                            title = rawTitle,
                            pageIndex = resolvedPage.coerceAtLeast(0),
                            level = level,
                            children = children,
                        )
                    } else if (children.isNotEmpty()) {
                        entries += children
                    }

                    currentRef = dict["Next"] as? PdfObj.Ref
                }
                return entries
            }

            return walkSiblings(firstRef, 0)
        }

        private fun resolveOutlineItemPage(
            item: PdfObj.Dict,
            pageObjToIndex: Map<Int, Int>,
            namedDests: Map<String, Int>,
        ): Int? {
            item["Dest"]?.let { dest ->
                resolveDestPageIndex(dest, pageObjToIndex, namedDests)?.let { return it }
            }
            val action = resolve(item["A"]) as? PdfObj.Dict ?: return null
            val actionType = (resolve(action["S"]) as? PdfObj.Name)?.value
            if (actionType == "GoTo" || actionType == null) {
                val target = action["D"] ?: return null
                return resolveDestPageIndex(target, pageObjToIndex, namedDests)
            }
            return null
        }

        private fun resolveDestPageIndex(
            destObj: PdfObj,
            pageObjToIndex: Map<Int, Int>,
            namedDests: Map<String, Int>,
        ): Int? {
            return when (val resolved = resolve(destObj)) {
                is PdfObj.Arr -> {
                    val first = resolved.items.firstOrNull() ?: return null
                    when (first) {
                        is PdfObj.Ref -> pageObjToIndex[first.objNum]
                        is PdfObj.Num -> first.asInt
                        else -> null
                    }
                }
                is PdfObj.Dict -> {
                    val inner = resolved["D"] ?: return null
                    resolveDestPageIndex(inner, pageObjToIndex, namedDests)
                }
                is PdfObj.Name -> namedDests[resolved.value]
                is PdfObj.Str -> decodePdfString(resolved)?.let { namedDests[it] }
                else -> null
            }
        }

        private fun decodePdfString(obj: PdfObj?): String? {
            val resolved = resolve(obj)
            val bytes = when (resolved) {
                is PdfObj.Str -> resolved.rawBytes
                is PdfObj.Name -> return resolved.value
                else -> return null
            }
            if (bytes.isEmpty()) return ""
            // UTF-16BE BOM
            if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFE && (bytes[1].toInt() and 0xFF) == 0xFF) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE).cleanControlChars()
            }
            // UTF-16LE BOM
            if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xFE) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE).cleanControlChars()
            }
            // UTF-8 BOM
            if (bytes.size >= 3 &&
                (bytes[0].toInt() and 0xFF) == 0xEF &&
                (bytes[1].toInt() and 0xFF) == 0xBB &&
                (bytes[2].toInt() and 0xFF) == 0xBF
            ) {
                return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8).cleanControlChars()
            }
            // PDFDocEncoding
            val sb = StringBuilder(bytes.size)
            for (b in bytes) {
                val u = b.toInt() and 0xFF
                val mapped = PDF_DOC_ENCODING_EXTRA[u]
                if (mapped != null) sb.append(mapped) else sb.append(u.toChar())
            }
            return sb.toString().cleanControlChars()
        }

        private fun String.cleanControlChars(): String =
            replace(Regex("""[\u0000-\u0008\u000B\u000C\u000E-\u001F]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
    }

    // ---- Lightweight PDF tokenizer / recursive-descent parser ------------------

    private class PdfLexer(
        private val data: ByteArray,
        start: Int = 0,
        private val limit: Int = data.size,
    ) {
        var position: Int = start
            private set

        fun eof(): Boolean = position >= limit

        fun skipWhitespaceAndComments() {
            while (position < limit) {
                val b = data[position].toInt() and 0xFF
                if (isWhitespace(b)) {
                    position++
                } else if (b == '%'.code) {
                    while (position < limit && data[position] != '\n'.code.toByte() && data[position] != '\r'.code.toByte()) {
                        position++
                    }
                } else {
                    break
                }
            }
        }

        fun skipStreamHeaderNewline() {
            if (position < limit && data[position] == '\r'.code.toByte()) position++
            if (position < limit && data[position] == '\n'.code.toByte()) position++
        }

        fun peekKeyword(expected: String): Boolean {
            skipWhitespaceAndComments()
            if (position + expected.length > limit) return false
            for (i in expected.indices) {
                if ((data[position + i].toInt() and 0xFF) != expected[i].code) return false
            }
            val after = position + expected.length
            return after >= limit || isDelimiterOrWhitespace(data[after].toInt() and 0xFF)
        }

        fun readKeyword(): String? {
            skipWhitespaceAndComments()
            if (position >= limit) return null
            val start = position
            while (position < limit && !isDelimiterOrWhitespace(data[position].toInt() and 0xFF)) {
                position++
            }
            if (position == start) return null
            return String(data, start, position - start, StandardCharsets.ISO_8859_1)
        }

        fun readInt(): Int? = readKeyword()?.toIntOrNull()
        fun readLong(): Long? = readKeyword()?.toLongOrNull()

        fun readObject(depth: Int = 0): PdfObj? {
            if (depth > 32) return null
            skipWhitespaceAndComments()
            if (position >= limit) return null
            val b = data[position].toInt() and 0xFF
            return when {
                b == '<'.code && position + 1 < limit && data[position + 1] == '<'.code.toByte() -> readDict(depth + 1)
                b == '<'.code -> readHexString()
                b == '('.code -> readLiteralString()
                b == '['.code -> readArray(depth + 1)
                b == '/'.code -> readName()
                else -> readPrimitiveOrRef()
            }
        }

        private fun readDict(depth: Int): PdfObj.Dict {
            position += 2 // skip <<
            val map = LinkedHashMap<String, PdfObj>()
            while (position < limit) {
                skipWhitespaceAndComments()
                if (position + 1 < limit && data[position] == '>'.code.toByte() && data[position + 1] == '>'.code.toByte()) {
                    position += 2
                    break
                }
                val keyObj = readObject(depth) as? PdfObj.Name ?: break
                val valObj = readObject(depth) ?: break
                map[keyObj.value] = valObj
            }
            return PdfObj.Dict(map)
        }

        private fun readArray(depth: Int): PdfObj.Arr {
            position++ // skip [
            val items = mutableListOf<PdfObj>()
            while (position < limit) {
                skipWhitespaceAndComments()
                if (position < limit && data[position] == ']'.code.toByte()) {
                    position++
                    break
                }
                val item = readObject(depth) ?: break
                items += item
            }
            return PdfObj.Arr(items)
        }

        private fun readName(): PdfObj.Name {
            position++ // skip /
            val sb = StringBuilder()
            while (position < limit) {
                val c = data[position].toInt() and 0xFF
                if (isDelimiterOrWhitespace(c)) break
                if (c == '#'.code && position + 2 < limit) {
                    val h1 = hexVal(data[position + 1].toInt() and 0xFF)
                    val h2 = hexVal(data[position + 2].toInt() and 0xFF)
                    if (h1 >= 0 && h2 >= 0) {
                        sb.append(((h1 shl 4) or h2).toChar())
                        position += 3
                        continue
                    }
                }
                sb.append(c.toChar())
                position++
            }
            return PdfObj.Name(sb.toString())
        }

        private fun readLiteralString(): PdfObj.Str {
            position++ // skip (
            val out = ByteArrayOutputStream()
            var parenDepth = 1
            while (position < limit && parenDepth > 0) {
                val c = data[position++].toInt() and 0xFF
                when (c) {
                    '('.code -> {
                        parenDepth++
                        out.write(c)
                    }
                    ')'.code -> {
                        parenDepth--
                        if (parenDepth > 0) out.write(c)
                    }
                    '\\'.code -> {
                        if (position >= limit) break
                        val esc = data[position++].toInt() and 0xFF
                        when (esc) {
                            'n'.code -> out.write('\n'.code)
                            'r'.code -> out.write('\r'.code)
                            't'.code -> out.write('\t'.code)
                            'b'.code -> out.write('\b'.code)
                            'f'.code -> out.write(0x0C)
                            '('.code, ')'.code, '\\'.code -> out.write(esc)
                            '\r'.code -> {
                                if (position < limit && data[position] == '\n'.code.toByte()) position++
                            }
                            '\n'.code -> Unit
                            in '0'.code..'7'.code -> {
                                var octal = esc - '0'.code
                                repeat(2) {
                                    if (position < limit) {
                                        val next = data[position].toInt() and 0xFF
                                        if (next in '0'.code..'7'.code) {
                                            octal = (octal shl 3) or (next - '0'.code)
                                            position++
                                        }
                                    }
                                }
                                out.write(octal and 0xFF)
                            }
                            else -> out.write(esc)
                        }
                    }
                    else -> out.write(c)
                }
            }
            return PdfObj.Str(out.toByteArray())
        }

        private fun readHexString(): PdfObj.Str {
            position++ // skip <
            val out = ByteArrayOutputStream()
            var high = -1
            while (position < limit) {
                val c = data[position++].toInt() and 0xFF
                if (c == '>'.code) break
                val v = hexVal(c)
                if (v < 0) continue
                if (high < 0) {
                    high = v
                } else {
                    out.write((high shl 4) or v)
                    high = -1
                }
            }
            if (high >= 0) out.write(high shl 4)
            return PdfObj.Str(out.toByteArray())
        }

        private fun readPrimitiveOrRef(): PdfObj? {
            val kw = readKeyword() ?: return null
            return when (kw) {
                "null" -> PdfObj.Null
                "true" -> PdfObj.Bool(true)
                "false" -> PdfObj.Bool(false)
                else -> {
                    val intVal = kw.toIntOrNull()
                    if (intVal != null && intVal >= 0) {
                        val saved = position
                        val gen = readInt()
                        if (gen != null && gen >= 0 && peekKeyword("R")) {
                            readKeyword()
                            return PdfObj.Ref(intVal, gen)
                        }
                        position = saved
                        return PdfObj.Num(intVal.toDouble())
                    }
                    kw.toDoubleOrNull()?.let { PdfObj.Num(it) }
                }
            }
        }
    }

    // ---- Stream decoding & helpers ---------------------------------------------

    private fun inflateBounded(compressed: ByteArray): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream(minOf(compressed.size * 2, 64 * 1024))
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    total += count
                    if (total > MAX_DECOMPRESSED_BYTES) return null
                    out.write(buf, 0, count)
                }
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun applyPredictor(data: ByteArray, parms: PdfObj.Dict): ByteArray? {
        val predictor = (parms["Predictor"] as? PdfObj.Num)?.asInt ?: 1
        if (predictor <= 1) return data
        val columns = (parms["Columns"] as? PdfObj.Num)?.asInt ?: 1
        val colors = (parms["Colors"] as? PdfObj.Num)?.asInt ?: 1
        val bpc = (parms["BitsPerComponent"] as? PdfObj.Num)?.asInt ?: 8
        val bpp = maxOf(1, (colors * bpc + 7) / 8)
        val rowBytes = (columns * colors * bpc + 7) / 8
        if (rowBytes <= 0) return data

        if (predictor == 2) {
            // TIFF Predictor 2 (horizontal differencing, 8-bit)
            if (bpc != 8) return data
            val out = data.copyOf()
            var rowStart = 0
            while (rowStart + rowBytes <= out.size) {
                for (i in bpp until rowBytes) {
                    out[rowStart + i] = ((out[rowStart + i].toInt() + out[rowStart + i - bpp].toInt()) and 0xFF).toByte()
                }
                rowStart += rowBytes
            }
            return out
        }

        if (predictor in 10..15) {
            // PNG Predictors: each row has 1 filter byte + rowBytes payload
            val stride = rowBytes + 1
            val rows = data.size / stride
            if (rows <= 0) return ByteArray(0)
            val out = ByteArray(rows * rowBytes)
            val prev = ByteArray(rowBytes)
            val curr = ByteArray(rowBytes)

            for (r in 0 until rows) {
                val srcOffset = r * stride
                val filterType = data[srcOffset].toInt() and 0xFF
                for (i in 0 until rowBytes) {
                    val raw = data[srcOffset + 1 + i].toInt() and 0xFF
                    val left = if (i >= bpp) curr[i - bpp].toInt() and 0xFF else 0
                    val up = prev[i].toInt() and 0xFF
                    val upLeft = if (i >= bpp) prev[i - bpp].toInt() and 0xFF else 0
                    val decoded = when (filterType) {
                        0 -> raw
                        1 -> (raw + left) and 0xFF
                        2 -> (raw + up) and 0xFF
                        3 -> (raw + ((left + up) ushr 1)) and 0xFF
                        4 -> (raw + paeth(left, up, upLeft)) and 0xFF
                        else -> raw
                    }
                    curr[i] = decoded.toByte()
                }
                System.arraycopy(curr, 0, out, r * rowBytes, rowBytes)
                System.arraycopy(curr, 0, prev, 0, rowBytes)
            }
            return out
        }

        return data
    }

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return when {
            pa <= pb && pa <= pc -> a
            pb <= pc -> b
            else -> c
        }
    }

    private fun readBigEndianUInt(buf: ByteArray, offset: Int, width: Int): Long {
        var value = 0L
        for (i in 0 until width) {
            value = (value shl 8) or (buf[offset + i].toInt() and 0xFF).toLong()
        }
        return value
    }

    private fun findAscii(haystack: ByteArray, needle: String): Int {
        val nBytes = needle.toByteArray(StandardCharsets.ISO_8859_1)
        if (nBytes.isEmpty() || haystack.size < nBytes.size) return -1
        outer@ for (i in 0..(haystack.size - nBytes.size)) {
            for (j in nBytes.indices) {
                if (haystack[i + j] != nBytes[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun trimTrailingEol(buf: ByteArray, endIdx: Int): Int {
        var e = endIdx
        if (e > 0 && buf[e - 1] == '\n'.code.toByte()) e--
        if (e > 0 && buf[e - 1] == '\r'.code.toByte()) e--
        return e
    }

    private fun isWhitespace(b: Int): Boolean =
        b == 0x00 || b == 0x09 || b == 0x0A || b == 0x0C || b == 0x0D || b == 0x20

    private fun isDelimiterOrWhitespace(b: Int): Boolean =
        isWhitespace(b) ||
            b == '('.code || b == ')'.code || b == '<'.code || b == '>'.code ||
            b == '['.code || b == ']'.code || b == '{'.code || b == '}'.code ||
            b == '/'.code || b == '%'.code

    private fun hexVal(c: Int): Int = when (c) {
        in '0'.code..'9'.code -> c - '0'.code
        in 'a'.code..'f'.code -> c - 'a'.code + 10
        in 'A'.code..'F'.code -> c - 'A'.code + 10
        else -> -1
    }

    // PDFDocEncoding mapping for 0x80..0x9F (ISO 32000-1 Annex D.2)
    private val PDF_DOC_ENCODING_EXTRA: Map<Int, Char> = mapOf(
        0x80 to '\u2022', 0x81 to '\u2020', 0x82 to '\u2021', 0x83 to '\u2026',
        0x84 to '\u2014', 0x85 to '\u2013', 0x86 to '\u0192', 0x87 to '\u2044',
        0x88 to '\u2039', 0x89 to '\u203A', 0x8A to '\u2212', 0x8B to '\u2030',
        0x8C to '\u201E', 0x8D to '\u201C', 0x8E to '\u201D', 0x8F to '\u2018',
        0x90 to '\u2019', 0x91 to '\u201A', 0x92 to '\u2122', 0x93 to '\uFB01',
        0x94 to '\uFB02', 0x95 to '\u0141', 0x96 to '\u0152', 0x97 to '\u0160',
        0x98 to '\u0178', 0x99 to '\u017D', 0x9A to '\u0131', 0x9B to '\u0142',
        0x9C to '\u0153', 0x9D to '\u0161', 0x9E to '\u017E', 0xA0 to '\u20AC',
    )
}
