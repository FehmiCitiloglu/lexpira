package com.lexpira.feature.research

/**
 * Minimal deterministic JSON codec used by the fallback research backup service.
 *
 * Supports plain JSON values only: objects (string keys, insertion order
 * preserved), arrays, strings, booleans, null and numbers (integers round-trip as
 * [Long], everything else as [Double]). No pretty-printing, no lenient extensions —
 * output is byte-deterministic for a given input value, which the export
 * determinism tests rely on.
 *
 * This exists so the research module compiles and works standalone while the real
 * `JsonBackupService` (core:annotation, kotlinx-serialization) is authored in
 * parallel; see `ExportContracts.kt`.
 */
object MiniJson {

    /** Raised by [parse] on malformed input. */
    class MalformedJsonException(message: String) : IllegalArgumentException(message)

    /** Serialises [value] to a compact JSON document. */
    fun write(value: Any?): String {
        val out = StringBuilder()
        writeValue(value, out)
        return out.toString()
    }

    /** Parses a JSON document; throws [MalformedJsonException] on bad input. */
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw MalformedJsonException("Trailing content at offset ${parser.position}")
        return value
    }

    private fun writeValue(value: Any?, out: StringBuilder) {
        when (value) {
            null -> out.append("null")
            is Boolean -> out.append(if (value) "true" else "false")
            is String -> writeString(value, out)
            is Int, is Long, is Short, is Byte -> out.append(value.toString())
            is Float -> out.append(if (value.isFinite()) value.toString() else "null")
            is Double -> out.append(if (value.isFinite()) value.toString() else "null")
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, entry) in value) {
                    if (key !is String) throw IllegalArgumentException("JSON object keys must be strings")
                    if (!first) out.append(',')
                    first = false
                    writeString(key, out)
                    out.append(':')
                    writeValue(entry, out)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                for ((index, entry) in value.withIndex()) {
                    if (index > 0) out.append(',')
                    writeValue(entry, out)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException("Unsupported JSON value: ${value::class}")
        }
    }

    private fun writeString(value: String, out: StringBuilder) {
        out.append('"')
        for (char in value) {
            when {
                char == '"' -> out.append("\\\"")
                char == '\\' -> out.append("\\\\")
                char == '\n' -> out.append("\\n")
                char == '\r' -> out.append("\\r")
                char == '\t' -> out.append("\\t")
                char == '\b' -> out.append("\\b")
                char == '\u000C' -> out.append("\\f")
                char < '\u0020' -> out.append("\\u").append(String.format("%04x", char.code))
                else -> out.append(char)
            }
        }
        out.append('"')
    }

    private class Parser(private val source: String) {
        var position: Int = 0
            private set

        fun atEnd(): Boolean = position >= source.length

        fun skipWhitespace() {
            while (position < source.length && source[position].isWhitespace()) position++
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (atEnd()) throw MalformedJsonException("Unexpected end of input")
            return when (val char = source[position]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw MalformedJsonException("Unexpected character '$char' at offset $position")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                position++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                map[key] = parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> position++
                    '}' -> {
                        position++
                        return map
                    }
                    else -> throw MalformedJsonException("Expected ',' or '}' at offset $position")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                position++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> position++
                    ']' -> {
                        position++
                        return list
                    }
                    else -> throw MalformedJsonException("Expected ',' or ']' at offset $position")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val builder = StringBuilder()
            while (true) {
                if (atEnd()) throw MalformedJsonException("Unterminated string")
                when (val char = source[position++]) {
                    '"' -> return builder.toString()
                    '\\' -> {
                        if (atEnd()) throw MalformedJsonException("Unterminated escape")
                        when (val escape = source[position++]) {
                            '"' -> builder.append('"')
                            '\\' -> builder.append('\\')
                            '/' -> builder.append('/')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'u' -> {
                                if (position + 4 > source.length) {
                                    throw MalformedJsonException("Truncated \\u escape")
                                }
                                val hex = source.substring(position, position + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw MalformedJsonException("Bad \\u escape '$hex'")
                                builder.append(code.toChar())
                                position += 4
                            }
                            else -> throw MalformedJsonException("Bad escape '\\$escape'")
                        }
                    }
                    else -> builder.append(char)
                }
            }
        }

        private fun parseNumber(): Any {
            val start = position
            while (position < source.length &&
                (source[position].isDigit() || source[position] in "-+.eE")
            ) {
                position++
            }
            val token = source.substring(start, position)
            token.toLongOrNull()?.let { return it }
            token.toDoubleOrNull()?.let { if (it.isFinite()) return it }
            throw MalformedJsonException("Bad number '$token' at offset $start")
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (!source.startsWith(literal, position)) {
                throw MalformedJsonException("Bad literal at offset $position")
            }
            position += literal.length
            return value
        }

        private fun peek(): Char {
            if (atEnd()) throw MalformedJsonException("Unexpected end of input")
            return source[position]
        }

        private fun expect(char: Char) {
            if (atEnd() || source[position] != char) {
                throw MalformedJsonException("Expected '$char' at offset $position")
            }
            position++
        }
    }
}