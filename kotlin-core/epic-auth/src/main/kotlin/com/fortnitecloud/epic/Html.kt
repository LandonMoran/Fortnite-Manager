/**
 * Python `html.unescape`, with Python's own entity table.
 *
 * The WebView can hand a page back as source, where the quotes around Epic's JSON are written
 * as `&quot;`. The Python module unescapes that before it reads the JSON, so the port must make
 * the same text. The table and the invalid-code-point rules are copied from Python into
 * `html_entities_1.json.gz` and `html_entities_2.json.gz` by `tools/generate_fixtures.py`.
 */
package com.fortnitecloud.epic

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.zip.GZIPInputStream

internal object Html {
    private class Tables(
        val entities: Map<String, String>,
        val invalidCharrefs: Map<Int, String>,
        val invalidCodepoints: List<Int>,
    )

    /**
     * Python's five XML entities and the non-breaking space.
     *
     * They are read even when the table files are missing. The files are jar
     * resources, and this repository has already found that a jar resource can
     * arrive empty inside an APK: the locker name map is loaded from an asset for
     * that reason. With an empty table `&quot;` stayed as it was, Epic's JSON was
     * never found, and the screen said the page could not be read while the code
     * was on it.
     */
    internal val CORE_ENTITIES: Map<String, String> = linkedMapOf(
        "quot" to "\"",
        "quot;" to "\"",
        "amp" to "&",
        "amp;" to "&",
        "lt" to "<",
        "lt;" to "<",
        "gt" to ">",
        "gt;" to ">",
        "apos" to "'",
        "apos;" to "'",
        "nbsp" to "\u00A0",
        "nbsp;" to "\u00A0"
    )

    /** Test only: true hides the table files, as an APK can. */
    private var coreOnly = false
    private var cached: Tables? = null

    /** Test only: hide the table files, or show them again. */
    internal fun useCoreEntitiesOnlyForTest(on: Boolean) {
        coreOnly = on
        cached = null
    }

    private fun tables(): Tables = cached ?: buildTables().also { cached = it }

    private fun buildTables(): Tables {
        val first = if (coreOnly) emptyMap<String, Any?>() else load("html_entities_1.json.gz")
        val second = if (coreOnly) emptyMap<String, Any?>() else load("html_entities_2.json.gz")
        val entities = linkedMapOf<String, String>()
        entities.putAll(CORE_ENTITIES)
        for (raw in listOf(first, second)) {
            for ((name, value) in (raw["entities"] as? Map<*, *>)?.entries ?: emptyList<Map.Entry<*, *>>()) {
                entities[name as String] = value as String
            }
        }
        val invalid = (first["invalid_charrefs"] as? Map<*, *>)?.entries?.associate {
            (it.key as String).toInt() to (it.value as String)
        } ?: emptyMap()
        val codepoints = (first["invalid_codepoints"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }
            ?: emptyList()
        return Tables(entities, invalid, codepoints)
    }

    private fun load(name: String): Map<String, Any?> {
        val stream = Html::class.java.getResourceAsStream("/com/fortnitecloud/epic/$name")
            ?: return emptyMap()
        val type = object : TypeToken<Map<String, Any?>>() {}.type
        return GZIPInputStream(stream).use { input ->
            Gson().fromJson<Map<String, Any?>>(input.reader(Charsets.UTF_8), type)
        } ?: emptyMap()
    }

    private class Ref(val numeric: Int?, val name: String?, val end: Int)

    fun unescape(text: String): String {
        if ('&' !in text) return text
        val out = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val amp = text.indexOf('&', index)
            if (amp < 0) {
                out.append(text, index, text.length)
                break
            }
            out.append(text, index, amp)
            val ref = referenceAt(text, amp)
            if (ref == null) {
                out.append('&')
                index = amp + 1
            } else {
                out.append(replacement(ref))
                index = ref.end
            }
        }
        return out.toString()
    }

    private fun referenceAt(text: String, amp: Int): Ref? {
        var pos = amp + 1
        if (pos < text.length && text[pos] == '#') {
            if (pos + 2 < text.length && (text[pos + 1] == 'x' || text[pos + 1] == 'X')) {
                var scan = pos + 2
                val digits = scan
                while (scan < text.length && isHex(text[scan])) scan++
                if (scan == digits) return null
                var end = scan
                if (end < text.length && text[end] == ';') end++
                val value = text.substring(digits, scan).toLongOrNull(16) ?: return null
                return Ref(value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), null, end)
            }
            var scan = pos + 1
            val digits = scan
            while (scan < text.length && text[scan] in '0'..'9') scan++
            if (scan == digits) return null
            var end = scan
            if (end < text.length && text[end] == ';') end++
            val value = text.substring(digits, scan).toLongOrNull() ?: return null
            return Ref(value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), null, end)
        }

        var scan = pos
        val limit = minOf(text.length, pos + 32)
        while (scan < limit && !isNameStop(text[scan])) scan++
        if (scan == pos) return null
        var end = scan
        if (end < text.length && text[end] == ';') end++
        return Ref(null, text.substring(pos, end), end)
    }

    private fun replacement(ref: Ref): String {
        val numeric = ref.numeric
        if (numeric != null) {
            tables().invalidCharrefs[numeric]?.let { return it }
            if (numeric in 0xD800..0xDFFF || numeric < 0 || numeric > 0x10FFFF) return "\uFFFD"
            if (numeric in tables().invalidCodepoints) return ""
            return String(Character.toChars(numeric))
        }
        val name = ref.name ?: return "&"
        tables().entities[name]?.let { return it }
        for (length in name.length - 1 downTo 2) {
            val prefix = name.substring(0, length)
            tables().entities[prefix]?.let { return it + name.substring(length) }
        }
        return "&" + name
    }

    private fun isHex(ch: Char): Boolean =
        ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'

    private fun isNameStop(ch: Char): Boolean =
        ch == '\t' || ch == '\n' || ch == '\u000C' || ch == ' ' || ch == '<' || ch == '&' ||
            ch == '#' || ch == ';'
}
