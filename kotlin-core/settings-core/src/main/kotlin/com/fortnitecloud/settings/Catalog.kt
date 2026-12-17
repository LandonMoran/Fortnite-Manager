/**
 * Fortnite's own settings as the settings editor shows them.
 *
 * A line-for-line port of `fa11y_settings/client_settings_catalog.py`. The settings are the ones
 * Fortnite's settings menu has on PC, in the menu's tabs and sections and with its names. Types come
 * from `data/client_settings_schema_4230.json`, and the game's defaults from
 * `data/client_settings_defaults.json`; both are read at run time from [dataDirectory].
 *
 * Fortnite only saves settings that differ from its defaults, so a setting can be missing from the
 * file. Missing on/off settings and choices then show as "Game default", and missing numbers as an
 * empty box. Choosing "Game default", or clearing the box, takes the setting out of the file again.
 */
package com.fortnitecloud.settings

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path

object SettingsCatalog {
    const val RECORD = "record"
    const val VOLUME = "volume"
    const val DEFAULT = "default"
    const val ENUM_PACKAGE = "/Script/FortniteGame"

    /** Number types and whether they hold whole numbers. */
    val NUMBER_TYPES: Map<String, Boolean> = linkedMapOf(
        "IntProperty" to true,
        "FloatProperty" to false,
        "DoubleProperty" to false,
    )

    val CURATED: List<Curated> = CatalogData.CURATED
    val BOOL_LABELS: Map<String, Pair<String, String>> = CatalogData.BOOL_LABELS
    val VOLUMES: List<Pair<String, String>> = CatalogData.VOLUMES
    val CHOICE_LABELS: Map<String, List<Pair<String, String>>> = CatalogData.CHOICE_LABELS
    val PROPERTY_CHOICES: Map<String, List<Pair<String, String>>> = CatalogData.PROPERTY_CHOICES
    val NOT_CHOICES: Set<String> = CatalogData.NOT_CHOICES
    val TABS: List<String> = CatalogData.TABS
    const val VOLUME_MAP = CatalogData.VOLUME_MAP
    const val LOOK_HEADING = CatalogData.LOOK_HEADING
    const val VOICE_METHOD = CatalogData.VOICE_METHOD
    const val VOICE_LEGACY = CatalogData.VOICE_LEGACY
    const val VOICE_SELF_MUTED = CatalogData.VOICE_SELF_MUTED
    const val NOT_SHOWN = CatalogData.NOT_SHOWN

    /** Where the game's data JSON files are read from: the app's data folder by default. */
    @Volatile
    var dataDirectory: Path = Path.of("app", "src", "main", "python", "data")

    @Volatile
    private var schemaPath: Path? = null

    @Volatile
    private var schemaCache: Map<String, Any?>? = null

    @Volatile
    private var defaultsPath: Path? = null

    @Volatile
    private var defaultsCache: Map<String, Any?>? = null

    /** The game's class layout: `{"enums": {name: [...]}, "settings": {name: {...}}, "source": ...}`. */
    fun loadSchema(): Map<String, Any?> {
        val path = dataDirectory.resolve("client_settings_schema_4230.json")
        if (path != schemaPath || schemaCache == null) {
            schemaCache = plain(JsonParser.parseString(Files.readString(path)).asJsonObject) as Map<String, Any?>
            schemaPath = path
        }
        return schemaCache!!
    }

    /**
     * The game's defaults, or an empty map when the file is missing.
     *
     * A read that failed is not a file with no defaults: nothing is kept, so the next call reads
     * again instead of showing every default as unknown until the app restarts.
     */
    fun loadDefaults(): Map<String, Any?> {
        val path = dataDirectory.resolve("client_settings_defaults.json")
        val cached = defaultsCache
        if (path == defaultsPath && cached != null) return cached
        val loaded = try {
            plain(JsonParser.parseString(Files.readString(path))) as Map<String, Any?>
        } catch (e: java.nio.file.NoSuchFileException) {
            // A missing file is not cached, so the next call reads it once it is there.
            return emptyMap()
        }
        // A corrupt file throws, so the editor reports the app data is not ready
        // instead of opening with silently missing defaults.
        defaultsCache = loaded
        defaultsPath = path
        return loaded
    }

    /** True only when both app data files exist and parse as JSON objects. */
    fun validateData(): Boolean = try {
        val schema = loadSchema()
        val defaults = loadDefaults()
        schema.isNotEmpty() && defaults.isNotEmpty()
    } catch (e: Exception) {
        false
    }

    /** The game's default for a setting, or null when it isn't known. */
    fun defaultValue(name: String): Any? = (loadDefaults()["values"] as? Map<*, *>)?.get(name)

    /** `'bAutoOpenDoorsNonMobile' -> 'Auto open doors non mobile'`. */
    fun splitWords(name: String): String {
        var text = name
        if (text.length >= 2 && text[0] == 'b' && text[1] in 'A'..'Z') text = text.substring(1)
        val words = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")
            .replace(text, " ")
            .replace('_', ' ')
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        val joined = words.joinToString(" ")
        return if (joined.isEmpty()) name
        else joined.substring(0, 1).uppercase() + joined.substring(1).lowercase()
    }

    /** The tag type for a setting that is not in the file yet. */
    fun typeName(spec: Map<String, Any?>, existing: TypeName?): TypeName {
        if (existing != null) return existing
        val kind = spec["type"] as String
        if (kind == "EnumProperty") {
            return TypeName(
                "EnumProperty",
                listOf(
                    TypeName(spec["enum"] as String, listOf(TypeName(ENUM_PACKAGE))),
                    TypeName((spec["inner"] as? String) ?: "ByteProperty"),
                ),
            )
        }
        return TypeName(kind)
    }

    /** A number as a box shows it: six decimals at most, without trailing zeros. */
    fun numberText(value: Any?): String {
        if (value is Double) {
            return pyFixed(value, 6).trimEnd('0').trimEnd('.').ifEmpty { "0" }
        }
        return pyStr(value)
    }

    /** Gson's tree as plain Python-like values: ordered maps, lists, Long or Double, Boolean, String. */
    private fun plain(element: JsonElement): Any? = when {
        element.isJsonNull -> null
        element.isJsonObject -> {
            val out = linkedMapOf<String, Any?>()
            for ((key, value) in element.asJsonObject.entrySet()) out[key] = plain(value)
            out
        }
        element.isJsonArray -> element.asJsonArray.map { plain(it) }
        element.isJsonPrimitive -> {
            val primitive = element.asJsonPrimitive
            when {
                primitive.isBoolean -> primitive.asBoolean
                primitive.isNumber -> {
                    val text = primitive.asString
                    if (text.contains('.') || text.contains('e') || text.contains('E')) text.toDouble()
                    else text.toLong()
                }
                else -> primitive.asString
            }
        }
        else -> null
    }

    /** The settings and enums from the schema file. */
    @Suppress("UNCHECKED_CAST")
    fun specs(): Map<String, Map<String, Any?>> =
        (loadSchema()["settings"] as? Map<String, Map<String, Any?>>) ?: emptyMap()

    @Suppress("UNCHECKED_CAST")
    fun enums(): Map<String, List<String>> =
        (loadSchema()["enums"] as? Map<String, List<String>>) ?: emptyMap()
}

/** The editor over one loaded settings file: what to show, and applying the user's changes. */
class SettingsView(val save: Save, val original: Save, val controller: Boolean = false) {
    private val specs: Map<String, Map<String, Any?>> = SettingsCatalog.specs()
    private val enums: Map<String, List<String>> = SettingsCatalog.enums()
    private val curated: Set<String> = SettingsCatalog.CURATED.map { it.property }.toSet()

    // Describing --------------------------------------------------------------------------------

    /**
     * Plain names of the rows the last [schema] call could not read.
     *
     * One odd entry in the file is left out and named here, so the screen can say which one and
     * still show every other tab.
     */
    val skippedRows: MutableList<String> = mutableListOf()

    fun schema(): List<LinkedHashMap<String, Any?>> {
        skippedRows.clear()
        val tabs = linkedMapOf<String, MutableMap<String, MutableList<LinkedHashMap<String, Any?>>>>()
        for (tab in SettingsCatalog.TABS) tabs[tab] = linkedMapOf()
        for (item in SettingsCatalog.CURATED) {
            if (item.property in specs) {
                val added = runCatching {
                    tabs.getValue(item.tab).getOrPut(item.group) { mutableListOf() }
                        .add(entry(item.property, item.label, item.description))
                }
                if (added.isFailure) skippedRows.add(item.label)
            }
        }
        val volumes = runCatching { volumeEntries() }.getOrElse {
            skippedRows.add("Volume")
            emptyList()
        }
        if (volumes.isNotEmpty()) {
            val audio = tabs.getValue("Audio")
            tabs["Audio"] = linkedMapOf("Volume" to volumes.toMutableList()).also { it.putAll(audio) }
        }
        val sensitivity = runCatching { SettingsBinds.sensEntries(save, skippedRows) }.getOrElse {
            skippedRows.add("Mouse sensitivity")
            emptyList()
        }
        if (sensitivity.isNotEmpty()) {
            val mouse = tabs.getValue("Mouse and Keyboard")
            val previous = mouse.remove("Sensitivity") ?: mutableListOf()
            tabs["Mouse and Keyboard"] = linkedMapOf("Sensitivity" to (sensitivity + previous).toMutableList())
                .also { it.putAll(mouse) }
        }
        val keybinds = linkedMapOf<String, MutableList<LinkedHashMap<String, Any?>>>()
        val bindGroups = runCatching { SettingsBinds.bindGroups(save, skippedRows) }.getOrElse {
            skippedRows.add("Keyboard bindings")
            emptyList()
        }
        for ((heading, entries) in bindGroups) keybinds[heading] = entries.toMutableList()
        val camera = keybinds.remove(SettingsBinds.CAMERA_HEADING) ?: mutableListOf()
        val turning = runCatching { SettingsTurning.rows(save) }.getOrElse {
            skippedRows.add("Turning keys")
            emptyList()
        }
        tabs["Keybinds"] = linkedMapOf(
            SettingsBinds.CAMERA_HEADING to (turning + camera).toMutableList(),
        ).also { it.putAll(keybinds) }
        // The look options go first in Look Sensitivity, with Advanced Look Options right after it.
        var looks = linkedMapOf<String, MutableList<LinkedHashMap<String, Any?>>>()
        val lookEntries = runCatching { SettingsGamepad.lookEntries(save, skippedRows) }.getOrElse {
            skippedRows.add("Controller look settings")
            emptyList()
        }
        for ((heading, entries) in lookEntries) looks[heading] = entries.toMutableList()
        val controllerGroups = linkedMapOf<String, MutableList<LinkedHashMap<String, Any?>>>()
        for ((heading, entries) in tabs.getValue("Controller")) {
            val lookRows = looks.remove(heading) ?: mutableListOf()
            controllerGroups[heading] = (lookRows + entries).toMutableList()
            if (heading == SettingsCatalog.LOOK_HEADING) {
                controllerGroups.putAll(looks)
                looks = linkedMapOf()
            }
        }
        controllerGroups.putAll(looks)
        tabs["Controller"] = controllerGroups
        if (controller) {
            val binds = linkedMapOf<String, MutableList<LinkedHashMap<String, Any?>>>()
            val padGroups = runCatching { SettingsGamepad.padGroups(save, skippedRows) }.getOrElse {
                skippedRows.add("Controller buttons")
                emptyList()
            }
            for ((heading, entries) in padGroups) binds[heading] = entries.toMutableList()
            tabs["Controller Binds"] = binds
        }
        return tabs.entries.filter { it.value.isNotEmpty() }.map { (name, groups) ->
            linkedMapOf<String, Any?>(
                "name" to name,
                "groups" to groups.entries.filter { it.value.isNotEmpty() }.map {
                    linkedMapOf<String, Any?>("heading" to it.key, "settings" to it.value.toList())
                },
            )
        }
    }

    fun searchEntries(): List<LinkedHashMap<String, Any?>> {
        val entries = mutableListOf<LinkedHashMap<String, Any?>>()
        for (tab in schema()) {
            val name = tab["name"] as String
            @Suppress("UNCHECKED_CAST")
            for (group in tab["groups"] as List<Map<String, Any?>>) {
                @Suppress("UNCHECKED_CAST")
                for (s in group["settings"] as List<Map<String, Any?>>) {
                    entries.add(
                        linkedMapOf(
                            "id" to s["id"],
                            "label" to s["label"],
                            "tab" to name,
                            "tab_name" to name,
                            "map" to null,
                            "description" to s["description"],
                            "hay" to "${s["label"]} ${s["key"]} ${s["description"]}".lowercase(),
                            "text" to "${s["label"]}, $name",
                        )
                    )
                }
            }
        }
        return entries
    }

    fun entry(name: String, label: String, description: String): LinkedHashMap<String, Any?> {
        val spec = specs.getValue(name)
        val prop = save.get(name)
        val value = if (prop == null || prop.value is Raw) null else prop.value
        val out = linkedMapOf<String, Any?>(
            "id" to "${SettingsCatalog.RECORD}/$name",
            "section" to SettingsCatalog.RECORD,
            "key" to name,
            "label" to label,
            "description" to description,
            "show_description" to description.isNotEmpty(),
        )
        val kind = spec["type"] as String
        val known = SettingsCatalog.defaultValue(name)
        out["default"] = null
        if (prop != null && prop.value is Raw) {
            out.putAll(linkedMapOf("kind" to "text", "value" to "(can't be edited here)"))
        } else if (kind == "BoolProperty") {
            val labels = SettingsCatalog.BOOL_LABELS[name] ?: ("On" to "Off")
            val defaultLabel = "Game default" + if (known == null) "" else if (pyTruthy(known)) " (${labels.first})" else " (${labels.second})"
            out.putAll(
                linkedMapOf(
                    "kind" to "choice",
                    "value" to if (value == null) SettingsCatalog.DEFAULT else if (pyTruthy(value)) "on" else "off",
                    "choices" to listOf(
                        linkedMapOf("value" to SettingsCatalog.DEFAULT, "label" to defaultLabel),
                        linkedMapOf("value" to "on", "label" to labels.first),
                        linkedMapOf("value" to "off", "label" to labels.second),
                    ),
                )
            )
        } else if (kind == "EnumProperty") {
            val enum = spec["enum"] as String
            var names = (enums[enum] ?: emptyList()).filter { it.lowercase() !in SettingsCatalog.NOT_CHOICES }
            val named: Map<String, String>
            if (name in SettingsCatalog.PROPERTY_CHOICES) {
                named = SettingsCatalog.PROPERTY_CHOICES.getValue(name).toMap()
                names = named.keys.filter { it in names }
            } else {
                named = SettingsCatalog.CHOICE_LABELS[enum]?.toMap() ?: emptyMap()
                names = named.keys.filter { it in names } + names.filter { it !in named }
            }
            fun choiceLabel(value: String): String = named[value] ?: SettingsCatalog.splitWords(value)
            val shown = if (known is String) " (${choiceLabel(known.split("::").last())})" else ""
            val choices = mutableListOf<LinkedHashMap<String, Any?>>(
                linkedMapOf("value" to SettingsCatalog.DEFAULT, "label" to "Game default$shown"),
            )
            for (n in names) {
                choices.add(linkedMapOf("value" to "$enum::$n", "label" to choiceLabel(n)))
            }
            var current = if (value != null) pyStr(value) else SettingsCatalog.DEFAULT
            if (name == SettingsCatalog.VOICE_METHOD) current = voiceMethod(current)
            if (current != SettingsCatalog.DEFAULT && current !in choices.map { it["value"] }) {
                choices.add(linkedMapOf("value" to current, "label" to choiceLabel(current.split("::").last())))
            }
            out.putAll(linkedMapOf("kind" to "choice", "value" to current, "choices" to choices))
        } else if (kind in SettingsCatalog.NUMBER_TYPES) {
            // The default goes beside the box; the box itself stays empty while the setting isn't set.
            if (known is Number && known !is Boolean) out["default"] = SettingsCatalog.numberText(known)
            if (value != null) {
                val integer = SettingsCatalog.NUMBER_TYPES.getValue(kind)
                val number = pyNumber(value)
                if (number == null) {
                    // A value of another type is shown as the text it holds, not as a crash.
                    out.putAll(linkedMapOf("kind" to "text", "value" to pyStr(value)))
                } else {
                    out.putAll(
                        linkedMapOf(
                            "kind" to "number",
                            "value" to if (integer) value else pyRound(number.toDouble(), 6),
                            "min" to -1e9,
                            "max" to 1e9,
                            "step" to if (integer) 1 else 0.01,
                            "decimals" to if (integer) 0 else 4,
                        )
                    )
                }
            } else {
                out.putAll(linkedMapOf("kind" to "text", "value" to ""))
            }
        } else {
            out.putAll(
                linkedMapOf("kind" to "text", "value" to if (value == null) "" else SettingsCatalog.numberText(value))
            )
        }
        return out
    }


    /**
     * Voice Chat Method as the game's menu reads it, except that Open mic with self mute switched on
     * (how the game stores Mute) is Mute.
     */
    private fun voiceMethod(current: String): String {
        val props = listOf(SettingsCatalog.VOICE_METHOD, SettingsCatalog.VOICE_LEGACY, SettingsCatalog.VOICE_SELF_MUTED)
            .map { save.get(it) }
        if (props.any { it != null && it.value is Raw }) return current
        val muted = props[2] != null && props[2]!!.value == true
        val method: Any? = if (props[0] != null) pyStr(props[0]!!.value) else SettingsCatalog.defaultValue(SettingsCatalog.VOICE_METHOD)
        if (method == null || (props[0] == null && props[1] == null && !muted)) return current
        val text = method as String
        return if (text.endsWith("::OpenMic") && muted) text.split("::")[0] + "::Mute" else text
    }

    fun volumeEntries(): List<LinkedHashMap<String, Any?>> {
        val volumes = save.get(SettingsCatalog.VOLUME_MAP)?.value as? MapValue ?: return emptyList()
        val values = linkedMapOf<String, Any?>()
        for ((key, value) in volumes.items) values[pyStr(key)] = value
        val known = SettingsCatalog.VOLUMES.toMap()
        val names = SettingsCatalog.VOLUMES.map { it.first }.filter { it in values } +
            values.keys.filter { it !in known }.sorted()
        return names.mapNotNull { key ->
            val value = values[key]
            if (value !is Double) return@mapNotNull null
            linkedMapOf<String, Any?>(
                "id" to "${SettingsCatalog.VOLUME}/$key",
                "section" to SettingsCatalog.VOLUME,
                "key" to key,
                "label" to (known[key] ?: SettingsCatalog.splitWords(key)),
                "description" to "",
                "show_description" to false,
                "kind" to "number",
                "value" to pyRoundInt(value * 100).toInt(),
                "min" to 0,
                "max" to 100,
                "step" to 1,
                "decimals" to 0,
                "default" to null,
            )
        }
    }

    fun label(section: String, key: String): String {
        when (section) {
            SettingsBinds.BIND -> return SettingsBinds.bindLabel(key)
            SettingsBinds.SENS -> return SettingsBinds.sensLabel(key)
            SettingsGamepad.LOOK -> return SettingsGamepad.lookLabel(key)
            SettingsTurning.TURN -> return SettingsTurning.label(key)
            SettingsGamepad.PAD_BIND, SettingsGamepad.PAD_PRESET ->
                return SettingsGamepad.padEntryLabel(save, section, key)
            SettingsCatalog.VOLUME -> return SettingsCatalog.VOLUMES.toMap()[key] ?: SettingsCatalog.splitWords(key)
        }
        for (item in SettingsCatalog.CURATED) if (item.property == key) return item.label
        return SettingsCatalog.splitWords(key)
    }

    // Changing ----------------------------------------------------------------------------------

    /** Set one setting from what its control holds. Returns what the control should show. */
    fun apply(section: String, key: String, value: Any?, target: Save? = null): Any? {
        val save = target ?: this.save
        when (section) {
            SettingsCatalog.VOLUME -> return applyVolume(save, key, value)
            SettingsBinds.BIND -> return SettingsBinds.applyBind(save, key, value)
            SettingsBinds.SENS -> return SettingsBinds.applySens(save, key, value)
            SettingsGamepad.LOOK -> return SettingsGamepad.applyLook(save, key, value)
            SettingsTurning.TURN -> return SettingsTurning.apply(save, key, value)
            SettingsGamepad.PAD_BIND -> return SettingsGamepad.applyPadBind(save, key, value).first
            SettingsGamepad.PAD_PRESET -> return SettingsGamepad.applyPreset(save, value)
        }
        if (section != SettingsCatalog.RECORD || key !in specs) throw SettingsValueError("Unknown setting.")
        if (key !in curated) throw SettingsValueError(SettingsCatalog.NOT_SHOWN)
        val spec = specs.getValue(key)
        val prop = save.get(key)
        if (prop != null && prop.value is Raw) throw SettingsValueError("This setting can't be edited here.")
        val kind = spec["type"] as String
        val text = if (value == null) "" else pyStr(value).trim()
        if (key == SettingsCatalog.VOICE_METHOD) return applyVoiceMethod(save, text)
        if (text.isEmpty() || text == SettingsCatalog.DEFAULT) {
            save.remove(key)
            return if (kind == "BoolProperty" || kind == "EnumProperty") SettingsCatalog.DEFAULT else ""
        }
        if (kind == "BoolProperty") {
            if (text != "on" && text != "off") throw SettingsValueError("Choose Game default, On or Off.")
            save.set(key, SettingsCatalog.typeName(spec, prop?.type), text == "on")
            return text
        }
        if (kind == "EnumProperty") {
            val allowed = mutableSetOf<String>()
            for (n in enums[spec["enum"] as String] ?: emptyList()) allowed.add("${spec["enum"]}::$n")
            if (prop != null) allowed.add(pyStr(prop.value))
            if (text !in allowed) throw SettingsValueError("That isn't one of the choices.")
            save.set(key, SettingsCatalog.typeName(spec, prop?.type), FStr(text, false))
            return text
        }
        if (kind in SettingsCatalog.NUMBER_TYPES) {
            var number = pyFloat(text) ?: throw SettingsValueError("Enter a number.")
            if (!number.isFinite()) throw SettingsValueError("Enter a number.")
            if (SettingsCatalog.NUMBER_TYPES.getValue(kind)) {
                if (number != Math.floor(number) || Math.abs(number) >= 2147483648.0) {
                    throw SettingsValueError("Enter a whole number.")
                }
                save.set(key, SettingsCatalog.typeName(spec, prop?.type), number.toLong())
                // A text box (a setting that wasn't in the file) gets text back; a number box a number.
                return if (value is String) SettingsCatalog.numberText(number.toLong()) else number.toLong()
            }
            save.set(key, SettingsCatalog.typeName(spec, prop?.type), number)
            return if (value is String) SettingsCatalog.numberText(number) else number
        }
        if (kind == "StrProperty" || kind == "NameProperty") {
            save.set(
                key,
                SettingsCatalog.typeName(spec, prop?.type),
                FStr(text, (prop?.value as? FStr)?.wide ?: false),
            )
            return text
        }
        throw SettingsValueError("This setting can't be edited here.")
    }

    /** Set Voice Chat Method the way the game's own setter does (see VOICE_METHOD). */
    private fun applyVoiceMethod(save: Save, text: String): String {
        val names = listOf(SettingsCatalog.VOICE_METHOD, SettingsCatalog.VOICE_LEGACY, SettingsCatalog.VOICE_SELF_MUTED)
        if (names.any { save.get(it)?.value is Raw }) {
            throw SettingsValueError("This setting can't be edited here.")
        }
        if (text.isEmpty() || text == SettingsCatalog.DEFAULT) {
            for (n in names) save.remove(n)
            return SettingsCatalog.DEFAULT
        }
        val enum = specs.getValue(SettingsCatalog.VOICE_METHOD)["enum"] as String
        val choice = text.split("::").last()
        if (text != "$enum::$choice" || choice !in setOf("OpenMic", "PTT", "Mute")) {
            throw SettingsValueError("That isn't one of the choices.")
        }
        val mute = choice == "Mute"
        for ((n, v) in listOf(
            SettingsCatalog.VOICE_METHOD to FStr("$enum::${if (mute) "OpenMic" else choice}", false),
            SettingsCatalog.VOICE_LEGACY to FStr(text, false),
            SettingsCatalog.VOICE_SELF_MUTED to mute,
        )) {
            val prop = save.get(n)
            save.set(n, SettingsCatalog.typeName(specs.getValue(n), prop?.type), v)
        }
        return text
    }

    private fun applyVolume(save: Save, key: String, value: Any?): Int {
        val volumes = save.get(SettingsCatalog.VOLUME_MAP)?.value as? MapValue
            ?: throw SettingsValueError("Unknown setting.")
        val number = when (value) {
            is Number -> value.toDouble()
            is String -> pyFloat(value.trim())
            else -> null
        } ?: throw SettingsValueError("Enter a number from 0 to 100.")
        if (!number.isFinite()) throw SettingsValueError("Enter a number from 0 to 100.")
        val percent = pyRoundInt(number).coerceIn(0, 100).toInt()
        val items = volumes.items.toMutableList()
        for (index in items.indices) {
            val (k, v) = items[index]
            if (pyStr(k) == key) {
                items[index] = k to percent / 100.0
                (save.get(SettingsCatalog.VOLUME_MAP) ?: throw SettingsValueError("Unknown setting.")).value =
                    MapValue(items, volumes.removed)
                return percent
            }
        }
        throw SettingsValueError("Unknown setting.")
    }

    /** What the setting's control showed when the file was loaded. */
    fun originalValue(section: String, key: String): Any? {
        val view = SettingsView(original, original)
        when (section) {
            SettingsBinds.BIND -> {
                val (action, scale, slot) = SettingsBinds.parseBindId(key)
                return SettingsBinds.currentKey(original, action, scale, slot)
            }
            SettingsBinds.SENS -> return SettingsBinds.sensValue(original, key)
            SettingsGamepad.LOOK -> return SettingsGamepad.lookValues(original).getValue(key)
            SettingsTurning.TURN -> return SettingsTurning.values(original).getValue(key)
            SettingsGamepad.PAD_BIND ->
                return SettingsGamepad.padValues(original)["${SettingsGamepad.PAD_BIND}/$key"]
            SettingsGamepad.PAD_PRESET -> return SettingsGamepad.preset(original)
            SettingsCatalog.VOLUME -> {
                for (entry in view.volumeEntries()) if (entry["key"] == key) return entry["value"]
                throw SettingsValueError("Unknown setting.")
            }
        }
        return view.entry(key, key, "")["value"]
    }

    /** Labels of the settings that differ from the file as loaded. */
    fun changes(): List<String> {
        val old = SettingsView(original, original)
        val changed = mutableListOf<String>()
        for (item in SettingsCatalog.CURATED) {
            if (item.property !in specs) continue
            if (old.entry(item.property, item.property, "")["value"] != entry(item.property, item.property, "")["value"]) {
                changed.add(label(SettingsCatalog.RECORD, item.property))
            }
        }
        for (entry in SettingsBinds.sensEntries(save)) {
            if (SettingsBinds.sensValue(original, entry["key"] as String) != entry["value"]) {
                changed.add(entry["label"] as String)
            }
        }
        val oldBinds = SettingsBinds.bindValues(original)
        for ((key, value) in SettingsBinds.bindValues(save)) {
            if (oldBinds[key] != value) changed.add(SettingsBinds.bindLabel(key))
        }
        val oldTurn = SettingsTurning.values(original)
        for ((key, value) in SettingsTurning.values(save)) {
            if (oldTurn[key] != value) changed.add(SettingsTurning.label(key))
        }
        val oldLook = SettingsGamepad.lookValues(original)
        for ((key, value) in SettingsGamepad.lookValues(save)) {
            if (oldLook[key] != value) changed.add(SettingsGamepad.lookLabel(key))
        }
        val oldPad = SettingsGamepad.padValues(original)
        for ((entryId, value) in SettingsGamepad.padValues(save)) {
            if (oldPad[entryId] != value) {
                val section = entryId.substringBefore('/')
                val key = entryId.substringAfter('/')
                changed.add(SettingsGamepad.padEntryLabel(save, section, key))
            }
        }
        val oldVolumes = old.volumeEntries().associate { it["key"] to it["value"] }
        for (entry in volumeEntries()) {
            if (oldVolumes[entry["key"]] != entry["value"]) changed.add(entry["label"] as String)
        }
        return changed
    }
}
