/**
 * A strict JSON value reader that can start anywhere in a page.
 *
 * `epic_redirect.py` uses `json.JSONDecoder.raw_decode` to read Epic's reply out of a larger
 * page, so the port needs the same "read one value, report where it ended" behaviour. Gson's
 * public parser reads a whole document and does not report the end offset.
 */
package com.fortnitecloud.epic

internal object MiniJson {
    /** Deepest object or array nesting this reader accepts. */
    private const val MAX_DEPTH = 128

    /** One value at [start], and the index just after it, or null when there is no value. */
    fun rawDecode(text: String, start: Int): Pair<Any?, Int>? = try {
        val reader = Reader(text, start)
        val value = reader.value()
        value to reader.pos
    } catch (error: JsonError) {
        null
    }

    private class JsonError : Exception()

    private class Reader(private val text: String, var pos: Int) {
        private var depth = 0

        private fun nested(read: () -> Any?): Any? {
            depth++
            if (depth > MAX_DEPTH) throw JsonError()
            try {
                return read()
            } finally {
                depth--
            }
        }

        fun value(): Any? {
            whitespace()
            if (pos >= text.length) fail()
            return when (text[pos]) {
                '{' -> nested { objectValue() }
                '[' -> nested { arrayValue() }
                '"' -> stringValue()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                // Python's json also reads these constants, so a page it can read must not
                // stop this reader.
                'N' -> literal("NaN", Double.NaN)
                'I' -> literal("Infinity", Double.POSITIVE_INFINITY)
                '-' -> if (text.startsWith("-Infinity", pos)) {
                    pos += "-Infinity".length
                    Double.NEGATIVE_INFINITY
                } else {
                    numberValue()
                }
                in '0'..'9' -> numberValue()
                else -> fail()
            }
        }

        private fun objectValue(): LinkedHashMap<String, Any?> {
            expect('{')
            val out = LinkedHashMap<String, Any?>()
            whitespace()
            if (peek('}')) {
                pos++
                return out
            }
            while (true) {
                whitespace()
                if (!peek('"')) fail()
                val key = stringValue()
                whitespace()
                expect(':')
                out[key] = value()
                whitespace()
                if (peek(',')) {
                    pos++
                    continue
                }
                expect('}')
                return out
            }
        }

        private fun arrayValue(): MutableList<Any?> {
            expect('[')
            val out = mutableListOf<Any?>()
            whitespace()
            if (peek(']')) {
                pos++
                return out
            }
            while (true) {
                out.add(value())
                whitespace()
                if (peek(',')) {
                    pos++
                    continue
                }
                expect(']')
                return out
            }
        }

        private fun stringValue(): String {
            expect('"')
            val out = StringBuilder()
            while (pos < text.length) {
                val ch = text[pos++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (pos >= text.length) fail()
                        when (val escaped = text[pos++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) fail()
                                var code = 0
                                repeat(4) {
                                    val digit = hex(text[pos++])
                                    if (digit < 0) fail()
                                    code = code * 16 + digit
                                }
                                out.append(code.toChar())
                            }
                            else -> fail()
                        }
                    }
                    in '\u0000'..'\u001F' -> fail()
                    else -> out.append(ch)
                }
            }
            fail()
        }

        private fun numberValue(): Any {
            val start = pos
            if (peek('-')) pos++
            if (peek('0')) {
                pos++
            } else {
                if (pos >= text.length || text[pos] !in '1'..'9') fail()
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            var floating = false
            if (peek('.')) {
                floating = true
                pos++
                if (pos >= text.length || text[pos] !in '0'..'9') fail()
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            if (peek('e') || peek('E')) {
                floating = true
                pos++
                if (peek('+') || peek('-')) pos++
                if (pos >= text.length || text[pos] !in '0'..'9') fail()
                while (pos < text.length && text[pos] in '0'..'9') pos++
            }
            val raw = text.substring(start, pos)
            return if (floating) raw.toDoubleOrNull() ?: failValue() else raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: failValue()
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, pos)) fail()
            pos += word.length
            return value
        }

        private fun whitespace() {
            while (pos < text.length && (text[pos] == ' ' || text[pos] == '\t' || text[pos] == '\n' || text[pos] == '\r')) {
                pos++
            }
        }

        private fun peek(ch: Char): Boolean = pos < text.length && text[pos] == ch

        private fun expect(ch: Char) {
            if (!peek(ch)) fail()
            pos++
        }

        private fun hex(ch: Char): Int = when (ch) {
            in '0'..'9' -> ch - '0'
            in 'a'..'f' -> ch - 'a' + 10
            in 'A'..'F' -> ch - 'A' + 10
            else -> -1
        }

        private fun fail(): Nothing = throw JsonError()

        private fun failValue(): Nothing = throw JsonError()
    }
}
