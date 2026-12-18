package com.fortnitecloudsync.eosparties

// A small JSON reader and writer.
//
// The modules carry no JSON dependency, and some bodies must match the
// reference implementation byte for byte, so the writer copies Python's
// json.dumps(separators=(",", ":"), ensure_ascii=True): no spaces, keys in
// insertion order, and every non-ASCII character written as \uXXXX.
object Json {

    fun write(value: Any?): String = StringBuilder().also { writeTo(it, value) }.toString()

    fun writeTo(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is String -> writeString(out, value)
            is Boolean -> out.append(if (value) "true" else "false")
            is Int, is Long -> out.append(value.toString())
            is Double -> out.append(if (value == Math.floor(value) && !value.isInfinite() && Math.abs(value) < 1e16) {
                value.toLong().toString() + ".0"
            } else {
                value.toString()
            })
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) out.append(',')
                    first = false
                    writeString(out, key.toString())
                    out.append(':')
                    writeTo(out, item)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) out.append(',')
                    writeTo(out, item)
                }
                out.append(']')
            }
            else -> writeString(out, value.toString())
        }
    }

    fun writeString(out: StringBuilder, text: String) {
        out.append('"')
        var index = 0
        while (index < text.length) {
            val c = text[index]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == '\u000C' -> out.append("\\f")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append(String.format("\\u%04x", c.code))
                c.code < 0x7f -> out.append(c)
                else -> {
                    // Python's ensure_ascii writes a character outside the
                    // basic plane as two escapes, one for each half of its
                    // surrogate pair, and everything else as one.
                    val code: Int
                    if (Character.isHighSurrogate(c) && index + 1 < text.length &&
                        Character.isLowSurrogate(text[index + 1])
                    ) {
                        code = Character.toCodePoint(c, text[index + 1])
                        index++
                        out.append(String.format("\\u%04x\\u%04x", (code ushr 16) and 0xffff, code and 0xffff))
                    } else {
                        code = c.code
                        out.append(String.format("\\u%04x", code))
                    }
                }
            }
            index++
        }
        out.append('"')
    }

    class JsonError(message: String) : Exception(message)

    /** Deepest object or array nesting this reader accepts. */
    const val MAX_DEPTH = 128

    fun parse(text: String): Any? {
        val reader = Reader(text)
        val value = reader.readValue()
        reader.skipSpace()
        if (!reader.done()) throw JsonError("trailing text at ${reader.position}")
        return value
    }

    // Helpers for the callers, which know the shape they expect.
    fun mapOrNull(value: Any?): Map<String, Any?>? = value as? Map<String, Any?>

    fun listOrNull(value: Any?): List<Any?>? = value as? List<Any?>

    fun text(value: Any?): String? = value as? String

    private class Reader(private val text: String) {
        var position = 0
        private var depth = 0

        private fun nested(read: () -> Any?): Any? {
            depth++
            if (depth > MAX_DEPTH) throw JsonError("nesting is too deep")
            try {
                return read()
            } finally {
                depth--
            }
        }

        fun done() = position >= text.length

        fun skipSpace() {
            while (position < text.length && text[position].isWhitespace()) position++
        }

        fun readValue(): Any? {
            skipSpace()
            if (done()) throw JsonError("unexpected end of input")
            return when (val c = text[position]) {
                '{' -> nested { readObject() }
                '[' -> nested { readArray() }
                '"' -> readString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) readNumber() else throw JsonError("unexpected '$c' at $position")
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, position)) throw JsonError("unexpected text at $position")
            position += word.length
            return value
        }

        private fun readObject(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            position++ // {
            skipSpace()
            if (!done() && text[position] == '}') {
                position++
                return out
            }
            while (true) {
                skipSpace()
                val key = readString()
                skipSpace()
                if (done() || text[position] != ':') throw JsonError("expected ':' at $position")
                position++
                out[key] = readValue()
                skipSpace()
                if (done()) throw JsonError("unexpected end of object")
                when (text[position]) {
                    ',' -> position++
                    '}' -> {
                        position++
                        return out
                    }
                    else -> throw JsonError("expected ',' or '}' at $position")
                }
            }
        }

        private fun readArray(): List<Any?> {
            val out = ArrayList<Any?>()
            position++ // [
            skipSpace()
            if (!done() && text[position] == ']') {
                position++
                return out
            }
            while (true) {
                out.add(readValue())
                skipSpace()
                if (done()) throw JsonError("unexpected end of array")
                when (text[position]) {
                    ',' -> position++
                    ']' -> {
                        position++
                        return out
                    }
                    else -> throw JsonError("expected ',' or ']' at $position")
                }
            }
        }

        private fun readString(): String {
            if (done() || text[position] != '"') throw JsonError("expected a string at $position")
            position++
            val out = StringBuilder()
            while (true) {
                if (done()) throw JsonError("unterminated string")
                val c = text[position++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (done()) throw JsonError("unterminated escape")
                        when (val e = text[position++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (position + 4 > text.length) throw JsonError("short escape")
                                out.append(text.substring(position, position + 4).toInt(16).toChar())
                                position += 4
                            }
                            else -> throw JsonError("bad escape '$e'")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun readNumber(): Number {
            val start = position
            if (!done() && text[position] == '-') position++
            while (!done() && text[position].isDigit()) position++
            var isDouble = false
            if (!done() && text[position] == '.') {
                isDouble = true
                position++
                while (!done() && text[position].isDigit()) position++
            }
            if (!done() && (text[position] == 'e' || text[position] == 'E')) {
                isDouble = true
                position++
                if (!done() && (text[position] == '+' || text[position] == '-')) position++
                while (!done() && text[position].isDigit()) position++
            }
            val slice = text.substring(start, position)
            return if (isDouble) slice.toDouble() else slice.toLong()
        }
    }
}
