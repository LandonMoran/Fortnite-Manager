/** JSON helpers that keep the order and the number text of the server's response. */
package com.fortnitecloud.cloudsync

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonParser

internal object JsonValue {
    /** Deepest object or array nesting this reader accepts. */
    private const val MAX_DEPTH = 128

    private fun checkDepth(text: String) {
        var depth = 0
        var inString = false
        var escaped = false
        for (ch in text) {
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{', '[' -> {
                    depth++
                    if (depth > MAX_DEPTH) throw IllegalStateException("nesting is too deep")
                }
                '}', ']' -> if (depth > 0) depth--
            }
        }
    }

    /**
     * `response.json()`, as plain Kotlin values.
     *
     * Objects become [LinkedHashMap], so their key order stays the order the server sent and
     * the message text the Python module builds keeps that order too.
     */
    fun parse(text: String): Any? {
        val element = try {
            if (text.isBlank()) throw IllegalStateException("empty")
            checkDepth(text)
            JsonParser.parseString(text)
        } catch (exc: Exception) {
            // `requests` raises its own JSONDecodeError, which the Python module catches as a
            // RequestException and turns into "Failed to ...: <message>". An empty body (a
            // 204, or a page that is not JSON) gets Python's own sentence and position.
            val python = pythonDecodeError(text)
            throw CloudRequestException(
                python ?: "JSON decode error: ${exc.message}",
            )
        }
        return convert(element)
    }

    /**
     * Python's `json.JSONDecodeError` text when the body does not start with a value at all:
     * an empty answer, or a page (an error page starts with `<`). Null when the body starts
     * like JSON and the break is somewhere inside it.
     */
    private fun pythonDecodeError(text: String): String? {
        var index = 0
        while (index < text.length && text[index].isWhitespace()) index++
        if (index < text.length && text[index] in "{[\"-0123456789tfn") return null
        val before = text.substring(0, index)
        val line = before.count { it == '\n' } + 1
        val column = index - before.lastIndexOf('\n')
        return "Expecting value: line $line column $column (char $index)"
    }

    fun convert(element: JsonElement?): Any? = when {
        element == null || element is JsonNull -> null
        element.isJsonObject -> {
            val map = LinkedHashMap<String, Any?>()
            for ((key, value) in element.asJsonObject.entrySet()) {
                map[key] = convert(value)
            }
            map
        }
        element.isJsonArray -> element.asJsonArray.toList().map { convert(it) }
        else -> {
            val primitive = element.asJsonPrimitive
            when {
                primitive.isBoolean -> primitive.asBoolean
                primitive.isNumber -> PyNumber(primitive.asString)
                primitive.isString -> primitive.asString
                else -> null
            }
        }
    }

    /** Python `str(value)` for a value that came out of the JSON body. */
    fun pyText(value: Any?): String = when (value) {
        null -> "None"
        is String -> value
        is Boolean -> if (value) "True" else "False"
        is Number -> value.toString()
        else -> value.toString()
    }

    fun asStringMap(value: Any?): Map<String, Any?>? =
        (value as? Map<*, *>)?.entries?.associateTo(LinkedHashMap()) { it.key.toString() to it.value }

    fun stringOrNull(value: Any?): String? = value as? String
}

/**
 * A number from the response, kept as the exact text the server sent.
 *
 * Python's `json.loads` keeps `1` and `1.0` apart, and `json.dumps` writes `1.0` back with the
 * `.0`, so the port must not turn the text into a `Double` on the way through.
 */
internal class PyNumber(private val raw: String) : Number() {
    /** True when Python's `json.loads` makes this a `float`, not an `int`. */
    val isFloat: Boolean = raw.any { it == '.' || it == 'e' || it == 'E' }

    /** What Python writes back: `5e2` becomes `500.0`, a plain integer stays as it is. */
    private val text: String = if (isFloat) PyCompat.pythonFloatText(raw) else raw

    override fun toByte(): Byte = raw.toDouble().toInt().toByte()
    override fun toDouble(): Double = raw.toDouble()
    override fun toFloat(): Float = raw.toFloat()
    override fun toInt(): Int = raw.toDouble().toInt()
    override fun toLong(): Long = raw.toDouble().toLong()
    override fun toShort(): Short = raw.toDouble().toInt().toShort()
    override fun toString(): String = text
}
