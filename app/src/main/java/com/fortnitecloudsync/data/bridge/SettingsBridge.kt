/**
 * The settings editor, in Kotlin.
 *
 * This is the Kotlin replacement for `fortnite_settings_backend.py` and answers with the same
 * JSON text, so the app's parser and screens do not change:
 *
 * * [openSettings] reads a ClientSettings.Sav from cloud storage and builds the editor state.
 * * [applySetting] changes one setting and answers with the rows whose value changed.
 * * [discardChanges] starts again from the file as it was downloaded.
 * * [buildFile] returns the edited file, ready to upload.
 *
 * Fortnite saves only values that differ from its defaults, so choosing the game default removes
 * the setting from the file again.
 */
package com.fortnitecloudsync.data.bridge

import com.fortnitecloud.settings.SettingsCatalog
import com.fortnitecloud.settings.SettingsGamepad
import com.fortnitecloud.settings.SettingsView
import com.fortnitecloud.settings.SettingsValueError
import com.fortnitecloud.settings.buildBytes
import com.fortnitecloud.settings.parseFileRecovering
import com.fortnitecloud.settings.stoppedAtSentence
import com.fortnitecloudsync.data.SettingsEditorWords
import java.io.File
import java.nio.file.Files

object SettingsBridge {

    /** Everything the editor keeps between calls, as `_session` does on the Python side. */
    private class Session(
        val raw: ByteArray,
        var draft: com.fortnitecloud.settings.SettingsFile,
        val view: SettingsView,
        var entries: List<LinkedHashMap<String, Any?>>,
        var values: Map<String, Any?>,
        val initial: Map<String, Any?>,
        /** True when the file stopped partway and the rest could not be read. */
        val partial: Boolean = false,
        /** How many settings were kept before the read stopped, or 0 for a whole file. */
        val kept: Int = 0,
    )

    private val lock = Any()

    @Volatile
    private var session: Session? = null

    /** Where `client_settings_schema_4230.json` and `client_settings_defaults.json` live. */
    fun configure(dataDirectory: File) {
        SettingsCatalog.dataDirectory = dataDirectory.toPath()
    }

    // Settings that are read from and written to the cloud file ---------------------------------

    /** Start editing a ClientSettings.Sav downloaded from cloud storage. */
    fun openSettings(data: ByteArray): String {
        val started = System.nanoTime()
        synchronized(lock) {
            if (!dataReady()) {
                session = null
                return error(SettingsEditorWords.SETTINGS_DATA_NOT_READY)
            }
            val state = try {
                start(data)
            } catch (error: Exception) {
                session = null
                return error(readingError(error))
            }
            val payload = try {
                full(state)
            } catch (error: Exception) {
                session = null
                return error("Could not list the settings in this file.")
            }
            session = state
            // Every setting the editor keeps but does not show says one line in the log: its
            // key, and the reason FA11y hides it. No row is added for it, and its bytes stay
            // in the file on save.
            com.fortnitecloud.settings.SettingsHidden.logLines(state.draft.save)
                .forEach { line -> com.fortnitecloud.settings.SettingsLog.sink(line) }
            payload["ms"] = millis(started)
            return json(payload)
        }
    }

    fun hasSettings(): Boolean = session != null

    /** Throw the draft away. Returns true, never null: a null would fail the caller's check. */
    fun closeSettings(): Boolean {
        synchronized(lock) { session = null }
        return true
    }

    /** The whole draft again: every setting, plus what has changed. Rarely needed. */
    fun stateJson(): String = synchronized(lock) {
        val state = session ?: return error("Open your Fortnite settings first.")
        try {
            return json(full(state))
        } catch (error: SettingsValueError) {
            return error(error.message ?: "Could not list the settings in this file.")
        } catch (error: Exception) {
            return error("Could not list the settings in this file.")
        }
    }

    /**
     * Set one setting. [settingId] is `<section>/<key>` from the setting's schema entry.
     *
     * [value] is what the control holds: `on`/`off`, `default`, an enum value such as
     * `EFortRarity::Item::Rare`, a number as text, or `` for the game's default.
     *
     * The answer lists only the settings that changed, so a tap costs one small message.
     */
    fun applySetting(settingId: String, value: String?): String {
        val started = System.nanoTime()
        synchronized(lock) {
            val state = session ?: return error("Open your Fortnite settings first.")
            val view = state.view
            val slash = settingId.indexOf('/')
            val section = if (slash >= 0) settingId.substring(0, slash) else ""
            val key = if (slash >= 0) settingId.substring(slash + 1) else ""
            if (section.isEmpty() || key.isEmpty()) return error("Unknown setting.")
            val text = if (value == null) "" else value
            val shown = try {
                view.apply(section, key, text)
            } catch (error: SettingsValueError) {
                return error(error.message ?: "Could not change that setting.")
            } catch (error: Exception) {
                return error("Could not change that setting.")
            }
            val entries = try {
                entries(view)
            } catch (error: Exception) {
                return error("Could not list the settings in this file.")
            }
            val values = values(entries)
            val before = state.values
            val changed = entries.filter { before[it["id"]] != values[it["id"]] }
            state.entries = entries
            state.values = values
            val changes = changedLabels(entries, values, state.initial)
            val changedIds = changedIdList(entries, values, state.initial)
            return json(
                linkedMapOf<String, Any?>(
                    "ok" to true,
                    "id" to settingId,
                    "value" to shown,
                    "tabs" to tabs(changed),
                    "changes" to changes,
                    "changed_ids" to changedIds,
                    "status" to status(changes),
                    "ms" to millis(started),
                )
            )
        }
    }

    /** Throw the draft away and start again from the file as it was downloaded. */
    fun discardChanges(): String {
        val started = System.nanoTime()
        synchronized(lock) {
            val raw = session?.raw ?: return error("Open your Fortnite settings first.")
            val state = try {
                start(raw)
            } catch (error: Exception) {
                return error("Could not read the settings file again.")
            }
            val payload = try {
                full(state)
            } catch (error: Exception) {
                return error("Could not read the settings file again.")
            }
            session = state
            payload["ms"] = millis(started)
            return json(payload)
        }
    }

    /** The edited file, ready to upload to Epic's cloud storage. */
    fun buildFile(): ByteArray = synchronized(lock) {
        val state = session ?: throw IllegalStateException("Open your Fortnite settings first.")
        if (state.partial) throw IllegalStateException(SettingsEditorWords.PARTIAL_SAVE_REFUSED)
        try {
            return state.draft.buildBytes()
        } catch (error: Exception) {
            throw IllegalStateException("Could not build the settings file: ${error.message}")
        }
    }

    // The editor state --------------------------------------------------------------------------

    /** Parse the file and build the editor state once. */
    private fun start(raw: ByteArray): Session {
        // Read twice: one copy is the draft the editor changes, the other is the file as it
        // arrived, so a discard and every diff compare against the untouched bytes.
        val asArrived = parseFileRecovering(raw)
        val draftCopy = parseFileRecovering(raw)
        val view = SettingsView(draftCopy.file.save, asArrived.file.save)
        val entries = entries(view)
        val values = values(entries)
        return Session(
            raw,
            draftCopy.file,
            view,
            entries,
            values,
            LinkedHashMap(values),
            partial = !asArrived.recovered.complete,
            kept = asArrived.recovered.kept,
        )
    }

    /** The one sentence for a file that stopped partway, or an empty string for a whole file. */
    internal fun stoppingSentence(): String = synchronized(lock) { stoppingSentenceOf(session) }

    private fun stoppingSentenceOf(state: Session?): String {
        val kept = state?.kept ?: 0
        return if (state?.partial == true) stoppedAtSentence(kept + 1) else ""
    }

    private fun full(state: Session): LinkedHashMap<String, Any?> {
        val changes = changedLabels(state.entries, state.values, state.initial)
        val changedIds = changedIdList(state.entries, state.values, state.initial)
        val stopped = stoppingSentenceOf(state)
        val skipped = skippedSentence(state.view.skippedRows)
        val base = if (stopped.isEmpty()) status(changes) else stopped + " " + SettingsEditorWords.PARTIAL_SAVE_REFUSED
        val status = if (skipped.isEmpty()) base else "$skipped $base"
        return linkedMapOf(
            "ok" to true,
            "tabs" to tabs(state.entries),
            "changes" to changes,
            "changed_ids" to changedIds,
            "status" to status,
            "partial" to state.partial,
            "stopped" to stopped,
            "kept" to state.kept.toLong(),
        )
    }

    /**
     * A number that the file does not have yet: FA11y shows an empty text box, but a phone has a
     * number field, so give it one. The game default stays beside it in `default`.
     */
    private fun numberEntry(entry: LinkedHashMap<String, Any?>, specs: Map<String, Map<String, Any?>>): LinkedHashMap<String, Any?> {
        if (entry["kind"] != "text" || entry["section"] != SettingsCatalog.RECORD || entry["value"] != "") return entry
        val spec = specs[entry["key"]] ?: return entry
        val kind = spec["type"] as? String ?: return entry
        val integer = SettingsCatalog.NUMBER_TYPES[kind] ?: return entry
        val out = LinkedHashMap(entry)
        out["kind"] = "number"
        out["value"] = ""
        out["min"] = -1e9
        out["max"] = 1e9
        out["step"] = if (integer) 1L else 0.01
        out["decimals"] = if (integer) 0L else 4L
        return out
    }

    /**
     * Give the curved look and turn speed rows their decimal places, so the phone
     * shows a decimal keyboard and keeps the right precision for float values.
     */
    private fun decimalEntry(entry: LinkedHashMap<String, Any?>): LinkedHashMap<String, Any?> {
        val id = entry["id"] as? String ?: return entry
        val decimals: Long? = when {
            id.startsWith("turn/speed:") -> 1L
            id.startsWith("look/") && entry["kind"] == "text" -> {
                val key = entry["key"] as? String ?: return entry
                val option = SettingsGamepad.LOOK_OPTIONS
                    .firstOrNull { it.part + "." + it.name == key }
                when (option?.kind) {
                    "float" -> 4L
                    "uint" -> 0L
                    else -> null
                }
            }
            else -> null
        } ?: return entry
        val out = LinkedHashMap(entry)
        out["decimals"] = decimals
        return out
    }

    /** Every setting as a flat list. Each one remembers its tab and group. */
    private fun entries(view: SettingsView): List<LinkedHashMap<String, Any?>> {
        val specs = SettingsCatalog.specs()
        val out = ArrayList<LinkedHashMap<String, Any?>>()
        for (tab in view.schema()) {
            val tabName = tab["name"] as String
            @Suppress("UNCHECKED_CAST")
            for (group in tab["groups"] as List<Map<String, Any?>>) {
                val heading = group["heading"] as String
                @Suppress("UNCHECKED_CAST")
                for (setting in group["settings"] as List<LinkedHashMap<String, Any?>>) {
                    val entry = decimalEntry(numberEntry(LinkedHashMap(setting), specs))
                    entry["tab"] = tabName
                    entry["group"] = heading
                    out.add(entry)
                }
            }
        }
        return out
    }

    private fun values(entries: List<LinkedHashMap<String, Any?>>): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (entry in entries) out[entry["id"] as String] = entry["value"]
        return out
    }

    /**
     * One plain sentence naming the rows the file could not describe, or an empty string.
     *
     * A row that cannot be read is left out of its tab and named here, so he hears which one
     * and still gets every other setting.
     */
    private fun skippedSentence(names: List<String>): String {
        val distinct = names.distinct()
        if (distinct.isEmpty()) return ""
        val shown = distinct.take(3).joinToString(", ")
        val more = if (distinct.size > 3) " and ${distinct.size - 3} more" else ""
        return "Some settings could not be read and were left out: $shown$more."
    }

    private fun status(changes: List<String>): String {
        if (changes.isEmpty()) return "No unsaved changes."
        val names = changes.take(5).joinToString(", ") + if (changes.size > 5) ", and ${changes.size - 5} more" else ""
        return "${changes.size} unsaved change${if (changes.size != 1) "s" else ""}: $names."
    }

    /** Labels of the settings whose value differs from the file as it was loaded. */
    private fun changedLabels(
        entries: List<LinkedHashMap<String, Any?>>,
        values: Map<String, Any?>,
        initial: Map<String, Any?>,
    ): List<String> = entries.filter { entry ->
        val id = entry["id"] as String
        id in initial && values[id] != initial[id]
    }.map { it["label"] as String }

    /** Ids of the settings whose value differs from the file as it was loaded. */
    private fun changedIdList(
        entries: List<LinkedHashMap<String, Any?>>,
        values: Map<String, Any?>,
        initial: Map<String, Any?>,
    ): List<String> = entries.filter { entry ->
        val id = entry["id"] as String
        id in initial && values[id] != initial[id]
    }.map { it["id"] as String }

    /** The tab/group tree the screen shows, built from the flat list. */
    private fun tabs(entries: List<LinkedHashMap<String, Any?>>): List<Map<String, Any?>> {
        val tabs = ArrayList<Map<String, Any?>>()
        val byName = LinkedHashMap<String, MutableMap<String, Any?>>()
        val groups = LinkedHashMap<String, MutableMap<String, Any?>>()
        for (entry in entries) {
            val item = LinkedHashMap<String, Any?>()
            for ((key, value) in entry) if (key != "tab" && key != "group") item[key] = value
            val name = entry["tab"] as String
            val tab = byName.getOrPut(name) {
                @Suppress("UNCHECKED_CAST")
                val fresh = linkedMapOf<String, Any?>("name" to name, "groups" to ArrayList<Map<String, Any?>>())
                tabs.add(fresh)
                fresh
            }
            val heading = entry["group"] as String
            val group = groups.getOrPut("$name\u0000$heading") {
                @Suppress("UNCHECKED_CAST")
                val fresh = linkedMapOf<String, Any?>("heading" to heading, "settings" to ArrayList<Map<String, Any?>>())
                (tab["groups"] as ArrayList<Map<String, Any?>>).add(fresh)
                fresh
            }
            @Suppress("UNCHECKED_CAST")
            (group["settings"] as ArrayList<Map<String, Any?>>).add(item)
        }
        return tabs
    }

    // Text ------------------------------------------------------------------------------------

    private fun dataReady(): Boolean {
        val dir = SettingsCatalog.dataDirectory
        if (!Files.isRegularFile(dir.resolve("client_settings_schema_4230.json")) ||
            !Files.isRegularFile(dir.resolve("client_settings_defaults.json"))
        ) return false
        // Both files must parse. A truncated or corrupt app data file is reported as
        // app data not ready, never as a bad settings file or a file with no defaults.
        return SettingsCatalog.validateData()
    }

    private fun readingError(error: Exception): String {
        if (!dataReady() || error is java.nio.file.NoSuchFileException) {
            val reason = error.message ?: error.javaClass.simpleName
            com.fortnitecloud.settings.SettingsLog.sink("The settings data is not ready: $reason")
            return SettingsEditorWords.SETTINGS_DATA_NOT_READY
        }
        // The reason is a code or a byte offset, so it stays in the log. What he hears is one
        // full sentence that is always true, whatever part failed.
        val reason = error.message ?: error.javaClass.simpleName
        com.fortnitecloud.settings.SettingsLog.sink("Could not read the settings file: $reason")
        return com.fortnitecloud.settings.UNREADABLE_SENTENCE
    }

    private fun millis(started: Long): Double = (System.nanoTime() - started) / 1_000_000.0

    private fun error(message: String): String = json(linkedMapOf<String, Any?>("ok" to false, "error" to message))

    /** Python `json.dumps`: `, ` and `: ` separators, and `\uXXXX` for everything above ASCII. */
    private fun json(value: Any?): String = StringBuilder().also { writeJson(it, value) }.toString()

    private fun writeJson(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Boolean -> out.append(if (value) "true" else "false")
            is String -> writeString(out, value)
            is Char -> writeString(out, value.toString())
            is Int, is Long, is Short, is Byte -> out.append(value.toString())
            is Double -> out.append(pyFloat(value))
            is Float -> out.append(pyFloat(value.toDouble()))
            is Number -> out.append(value.toString())
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) out.append(", ")
                    first = false
                    writeString(out, key.toString())
                    out.append(": ")
                    writeJson(out, item)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (item in value) {
                    if (!first) out.append(", ")
                    first = false
                    writeJson(out, item)
                }
                out.append(']')
            }
            is Array<*> -> writeJson(out, value.asList())
            else -> writeString(out, value.toString())
        }
    }

    /** Python writes a whole float with its `.0`, and keeps the plain form below 1e16. */
    private fun pyFloat(value: Double): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "Infinity" else "-Infinity"
        if (value == Math.floor(value) && Math.abs(value) < 1e16) {
            return java.lang.String.format(java.util.Locale.ROOT, "%.1f", value)
        }
        return value.toString()
    }

    private fun writeString(out: StringBuilder, text: String) {
        out.append('"')
        for (ch in text) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> {
                    val code = ch.code
                    if (code < 0x20 || code > 0x7E) {
                        out.append("\\u").append(hex4(code))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        out.append('"')
    }

    private fun hex4(value: Int): String {
        val digits = "0123456789abcdef"
        return buildString(4) {
            append(digits[(value ushr 12) and 0x0F])
            append(digits[(value ushr 8) and 0x0F])
            append(digits[(value ushr 4) and 0x0F])
            append(digits[value and 0x0F])
        }
    }
}
