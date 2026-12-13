/**
 * Controller settings, as the settings editor shows them.
 *
 * A line-for-line port of `fa11y_settings/client_settings_gamepad.py`. Look sensitivity lives in
 * the struct GamepadUserOptions {Basic, Advanced}: Basic holds the preset and the build and edit
 * multipliers, Advanced the speeds the menu's Advanced Options show, turned on by
 * Basic.bUseAdvancedOptions. Controller bindings are CustomGamepadActionBindings and are only used
 * with the Custom preset, so changing one switches to it.
 *
 * The data tables are in `GamepadTables.kt`. Every one of them is still reached as
 * `SettingsGamepad.X`, so no caller changed.
 */
package com.fortnitecloud.settings

object SettingsGamepad {
    const val LOOK = GamepadTables.LOOK
    const val PAD_BIND = GamepadTables.PAD_BIND
    const val PAD_PRESET = GamepadTables.PAD_PRESET
    const val USER_OPTIONS = GamepadTables.USER_OPTIONS
    const val LOCAL_OPTIONS = GamepadTables.LOCAL_OPTIONS
    const val PAD_BINDINGS = GamepadTables.PAD_BINDINGS
    const val PRESET = GamepadTables.PRESET
    const val CUSTOM_PRESET = GamepadTables.CUSTOM_PRESET
    const val FG = GamepadTables.FG
    const val DEFAULT = GamepadTables.DEFAULT

    const val SENSITIVITY_ENUM = GamepadTables.SENSITIVITY_ENUM

    val SENSITIVITY_PRESETS: List<String> = GamepadTables.SENSITIVITY_PRESETS

    const val CURVE_ENUM = GamepadTables.CURVE_ENUM

    /** The menu stops at 100 (or less); larger values are accepted for testing. */
    const val UINT_HIGH = GamepadTables.UINT_HIGH

    /** struct, field, label, kind, description. Kind: 'bool', 'uint', 'float', or an enum name. */
    val LOOK_OPTIONS: List<LookOption> = GamepadTables.LOOK_OPTIONS

    val ENUM_CHOICES: Map<String, List<String>> = GamepadTables.ENUM_CHOICES

    /** Gamepad key names and how to say them (Xbox name, then PlayStation). */
    val PAD_KEYS: List<Pair<String, String>> = GamepadTables.PAD_KEYS

    val PAD_KEY_LABELS: Map<String, String> = GamepadTables.PAD_KEY_LABELS

    val PAD_LABELS: Map<String, String> = GamepadTables.PAD_LABELS

    val PAD_NOTES: Map<String, String> = GamepadTables.PAD_NOTES

    /** The menu's five presets in its order (ConfigF_Athena shows as Combat Pro in 42.40). */
    val PRESETS: List<Pair<String, String>> = GamepadTables.PRESETS

    // Look options -----------------------------------------------------------------------------

    private fun structType(name: String): TypeName =
        TypeName("StructProperty", listOf(TypeName(name, listOf(TypeName(FG)))))

    private fun fieldType(kind: String): TypeName = when (kind) {
        "bool" -> TypeName("BoolProperty")
        "uint" -> TypeName("UInt32Property")
        "float" -> TypeName("FloatProperty")
        else -> TypeName("EnumProperty", listOf(TypeName(kind, listOf(TypeName(FG))), TypeName("ByteProperty")))
    }

    private fun spec(key: String): LookOption =
        LOOK_OPTIONS.firstOrNull { "${it.part}.${it.name}" == key }
            ?: throw SettingsValueError("Unknown setting.")

    private fun inner(save: Save, holder: String, part: String): Struct? {
        val prop = save.get(holder) ?: return null
        val top = prop.value as? Struct ?: return null
        val sub = SettingsBinds.props(top).firstOrNull { it.name.text == part } ?: return null
        return sub.value as? Struct
    }

    fun lookValue(save: Save, key: String): Any? {
        val option = spec(key)
        val options = inner(save, USER_OPTIONS, option.part) ?: return null
        val prop = SettingsBinds.props(options).firstOrNull { it.name.text == option.name }
        return prop?.value
    }

    fun display(kind: String, value: Any?): String {
        if (value == null) return if (kind != "uint" && kind != "float") DEFAULT else ""
        return when {
            kind == "bool" -> if (pyTruthy(value)) "on" else "off"
            // A value of another type is shown as the text it holds, not as a crash.
            kind == "float" -> {
                val number = pyNumber(value) ?: return pyStr(value)
                val text = pyFixed(number.toDouble(), 4).trimEnd('0').trimEnd('.')
                text.ifEmpty { "0" }
            }
            kind == "uint" -> pyNumber(value)?.toLong()?.toString() ?: pyStr(value)
            else -> pyStr(value)
        }
    }

    fun lookEntries(
        save: Save,
        skipped: MutableList<String>? = null,
    ): List<Pair<String, List<LinkedHashMap<String, Any?>>>> {
        val defaults = SettingsCatalog.loadDefaults()[USER_OPTIONS] as? Map<*, *> ?: emptyMap<String, Any?>()
        val groups = linkedMapOf<String, MutableList<LinkedHashMap<String, Any?>>>()
        for (option in LOOK_OPTIONS) {
            val entry = runCatching { lookEntry(save, option, defaults) }.getOrNull()
            if (entry == null) {
                skipped?.add(option.label)
                continue
            }
            val heading = if (option.part == "Basic") "Look Sensitivity" else "Advanced Look Options"
            groups.getOrPut(heading) { mutableListOf() }.add(entry)
        }
        return groups.entries.map { it.key to it.value.toList() }
    }

    /** One look option's row, or a throw when the file holds something it cannot describe. */
    private fun lookEntry(
        save: Save,
        option: LookOption,
        defaults: Map<*, *>,
    ): LinkedHashMap<String, Any?> {
        val key = "${option.part}.${option.name}"
        val value = display(option.kind, lookValue(save, key))
        val known = defaults[key]
        val entry = linkedMapOf<String, Any?>(
            "id" to "$LOOK/$key",
            "section" to LOOK,
            "key" to key,
            "label" to option.label,
            "description" to option.description,
            "show_description" to true,
            "default" to null,
        )
        if (option.kind == "bool") {
            val shown = if (known !is Boolean) "" else if (known) " (On)" else " (Off)"
            entry.putAll(
                linkedMapOf(
                    "kind" to "choice",
                    "value" to value,
                    "choices" to listOf(
                        linkedMapOf("value" to DEFAULT, "label" to "Game default$shown"),
                        linkedMapOf("value" to "on", "label" to "On"),
                        linkedMapOf("value" to "off", "label" to "Off"),
                    ),
                )
            )
        } else if (option.kind in ENUM_CHOICES) {
            val kind = option.kind
            fun choiceLabel(n: String): String {
                val text = SettingsCatalog.splitWords(n).replace(" plus", "+")
                if (kind == SENSITIVITY_ENUM) {
                    // The menu counts the presets 1 to 10 (1 Slow ... 10 Insane).
                    return "${SENSITIVITY_PRESETS.indexOf(n) + 1} $text"
                }
                return text
            }
            val shown = if (known is String) " (${choiceLabel(known.split("::").last())})" else ""
            val choices = mutableListOf(linkedMapOf<String, Any?>("value" to DEFAULT, "label" to "Game default$shown"))
            for (n in ENUM_CHOICES.getValue(kind)) {
                choices.add(linkedMapOf("value" to "$kind::$n", "label" to choiceLabel(n)))
            }
            entry.putAll(linkedMapOf("kind" to "choice", "value" to value, "choices" to choices))
        } else {
            if (known is Number && known !is Boolean) entry["default"] = display(option.kind, known)
            entry.putAll(linkedMapOf("kind" to "text", "value" to value))
        }
        return entry
    }

    private fun ensureInner(save: Save, holder: String, part: String): Struct {
        var prop = save.get(holder)
        if (prop == null) {
            prop = save.set(
                holder,
                structType("FortGamepadUserOptions"),
                Struct("FortGamepadUserOptions", mutableListOf<Prop>()),
            )
        }
        val outer = prop.value as? Struct ?: throw ClassCastException("gamepad options are not a struct")
        val props = SettingsBinds.props(outer)
        var sub = props.firstOrNull { it.name.text == part }
        if (sub == null) {
            val structName = if (part == "Basic") "FortGamepadBasicOptions" else "FortGamepadAdvancedOptions"
            sub = Prop(FStr(part, false), structType(structName), 0, Struct(structName, mutableListOf<Prop>()))
            // Basic comes before Advanced, as the game writes them.
            if (part == "Basic") props.add(0, sub) else props.add(sub)
        }
        return sub.value as Struct
    }

    private fun setField(inner: Struct, name: String, kind: String, value: Any?) {
        val props = SettingsBinds.props(inner)
        val prop = props.firstOrNull { it.name.text == name }
        if (value == null) {
            props.removeAll { it.name.text == name }
            return
        }
        if (prop == null) {
            props.add(Prop(FStr(name, false), fieldType(kind), 0, value))
        } else {
            prop.value = value
        }
    }

    private fun prune(save: Save, holder: String) {
        val prop = save.get(holder) ?: return
        val struct = prop.value as? Struct ?: return
        // Python checks the type before it touches the list: a struct kept as raw bytes is left
        // alone, not a crash.
        val props = struct.props as? MutableList<Prop> ?: return
        props.removeAll { p ->
            val value = p.value
            value is Struct && value.props is List<*> && (value.props as List<*>).isEmpty()
        }
        if (props.isEmpty()) save.remove(holder)
    }

    fun applyLook(save: Save, key: String, value: Any?): String {
        val option = spec(key)
        val text = pyStr(value ?: "").trim()
        val stored: Any? = when {
            text.isEmpty() || text == DEFAULT -> null
            option.kind == "bool" -> {
                if (text != "on" && text != "off") throw SettingsValueError("Choose Game default, On or Off.")
                text == "on"
            }
            option.kind in ENUM_CHOICES -> {
                if (text !in ENUM_CHOICES.getValue(option.kind).map { "${option.kind}::$it" }) {
                    throw SettingsValueError("That isn't one of the choices.")
                }
                FStr(text, false)
            }
            else -> {
                val number = pyFloat(text) ?: throw SettingsValueError("Enter a number.")
                if (!number.isFinite() || number < 0) {
                    throw SettingsValueError("Enter a number of 0 or more.")
                }
                if (option.kind == "uint") {
                    if (number != Math.floor(number) || number > UINT_HIGH) {
                        throw SettingsValueError("Enter a whole number from 0 to $UINT_HIGH.")
                    }
                    number.toLong()
                } else {
                    number
                }
            }
        }
        for (holder in listOf(USER_OPTIONS, LOCAL_OPTIONS)) {
            if (holder == LOCAL_OPTIONS && save.get(LOCAL_OPTIONS) == null) {
                continue // the game keeps a local copy only sometimes; mirror it when it's there
            }
            if (stored == null) {
                val options = inner(save, holder, option.part)
                if (options != null) {
                    setField(options, option.name, option.kind, null)
                    prune(save, holder)
                }
            } else {
                setField(ensureInner(save, holder, option.part), option.name, option.kind, stored)
            }
        }
        return display(option.kind, stored)
    }

    fun lookLabel(key: String): String = spec(key).label

    fun lookValues(save: Save): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for (option in LOOK_OPTIONS) {
            val key = "${option.part}.${option.name}"
            out[key] = display(option.kind, lookValue(save, key))
        }
        return out
    }

    // Controller bindings ----------------------------------------------------------------------

    private fun padItems(save: Save): List<Struct> {
        val prop = save.get(PAD_BINDINGS) ?: return emptyList()
        val array = prop.value as? Array ?: return emptyList()
        return array.items.filterIsInstance<Struct>()
    }

    fun padLabel(action: String, scale: Double): String {
        PAD_LABELS[action]?.let { return it }
        val name = if (action.startsWith("Gamepad")) action.substring("Gamepad".length) else action
        return SettingsCatalog.splitWords(name.replace("_Gamepad", "").replace('.', ' ')) +
            (if (scale < 0) " (reverse)" else "")
    }

    /** A button row's control: it waits for a controller button and shows the button's name. */
    fun padKeyFields(current: String?): Map<String, Any?> {
        val name = if (current.isNullOrEmpty()) SettingsBinds.UNBOUND else current
        return linkedMapOf(
            "kind" to "keybind",
            "capture" to "controller",
            "value" to name,
            "display" to (PAD_KEY_LABELS[name] ?: name),
        )
    }

    fun preset(save: Save): String {
        val prop = save.get(PRESET) ?: return ""
        return pyStr(prop.value)
    }

    fun presetEntry(save: Save): LinkedHashMap<String, Any?> {
        val current = preset(save)
        val choices = PRESETS.mapTo(mutableListOf<LinkedHashMap<String, Any?>>()) {
            linkedMapOf("value" to it.first, "label" to it.second)
        }
        if (current.isEmpty()) {
            // The row shows "default" when the file has no preset, so the choice is offered too
            // and the write below takes it.
            choices.add(0, linkedMapOf("value" to DEFAULT, "label" to "Game default"))
        }
        if (current.isNotEmpty() && current !in PRESETS.map { it.first }) {
            choices.add(linkedMapOf("value" to current, "label" to current))
        }
        return linkedMapOf(
            "id" to "$PAD_PRESET/$PRESET",
            "section" to PAD_PRESET,
            "key" to PRESET,
            "label" to "Controller Preset",
            "description" to "Which button layout the game uses. Your own buttons on this tab only count with " +
                "Custom; changing one switches to Custom.",
            "show_description" to true,
            "kind" to "choice",
            "value" to current.ifEmpty { DEFAULT },
            "choices" to choices,
            "default" to null,
        )
    }

    /**
     * Reset Camera first (under Camera), then the preset, then every button under the menu's
     * headings. One entry the file cannot describe is left out and named in [skipped].
     */
    fun padGroups(
        save: Save,
        skipped: MutableList<String>? = null,
    ): List<Pair<String, List<LinkedHashMap<String, Any?>>>> {
        val groups = linkedMapOf<String, MutableList<LinkedHashMap<String, Any?>>>(
            SettingsBinds.CAMERA_HEADING to mutableListOf(),
            "Preset" to mutableListOf(presetEntry(save)),
        )
        val seen = mutableSetOf<Pair<String, Double>>()
        for (item in padItems(save)) {
            val read = runCatching { padRow(item, seen) }
            if (read.isFailure) {
                skipped?.add(padName(item))
                continue
            }
            val row = read.getOrNull() ?: continue
            groups.getOrPut(row.first) { mutableListOf() }.add(row.second)
        }
        return groups.entries.filter { it.value.isNotEmpty() }.map { it.key to it.value.toList() }
    }

    /** One button's heading and row, or null when the entry repeats one already read. */
    private fun padRow(
        item: Struct,
        seen: MutableSet<Pair<String, Double>>,
    ): Pair<String, LinkedHashMap<String, Any?>>? {
        val action = pyStr(SettingsBinds.field(item, "ActionName").value)
        val scale = SettingsBinds.scaleOf(SettingsBinds.field(item, "InputScale").value)
        if (action to scale in seen) return null
        seen.add(action to scale)
        val heading = if (action in SettingsBinds.CAMERA) SettingsBinds.CAMERA_HEADING
        else SettingsBinds.groupHeading(pyStr(SettingsBinds.field(item, "ActionGroup").value).split("::").last())
        val label = padLabel(action, scale)
        val key = pyStr(SettingsBinds.field(SettingsBinds.field(item, "KeyBind1").value, "KeyName").value)
        val note = PAD_NOTES[action] ?: ""
        val row = linkedMapOf<String, Any?>(
            "id" to "$PAD_BIND/${SettingsBinds.bindId(action, scale, 1)}",
            "section" to PAD_BIND,
            "key" to SettingsBinds.bindId(action, scale, 1),
            "label" to label,
            "description" to note,
            "show_description" to note.isNotEmpty(),
        )
        row.putAll(padKeyFields(key))
        row["default"] = null
        return heading to row
    }

    /** A plain name for a button entry the file cannot describe. */
    private fun padName(item: Any?): String {
        val struct = item as? Struct ?: return "A controller button"
        val action = SettingsBinds.fieldOrNull(struct, "ActionName")?.value ?: return "A controller button"
        return padLabel(pyStr(action), 1.0)
    }

    /** Set a controller button. Returns what to show and whether the preset was switched to Custom. */
    fun applyPadBind(save: Save, key: String, value: Any?): Pair<String, Boolean> {
        val (action, scale, slot) = SettingsBinds.parseBindId(key)
        val name = pyStr(value ?: "").trim().ifEmpty { SettingsBinds.UNBOUND }
        val items = padItems(save).filter {
            pyStr(SettingsBinds.field(it, "ActionName").value) == action &&
                SettingsBinds.scaleOf(SettingsBinds.field(it, "InputScale").value) == scale
        }
        if (items.isEmpty()) throw SettingsValueError("Unknown setting.")
        if (name !in PAD_KEY_LABELS && name !in items.map {
                pyStr(SettingsBinds.field(SettingsBinds.field(it, "KeyBind$slot").value, "KeyName").value)
            }
        ) {
            throw SettingsValueError("That isn't one of the buttons.")
        }
        for (item in items) {
            val prop = SettingsBinds.field(SettingsBinds.field(item, "KeyBind$slot").value, "KeyName")
            val old = prop.value
            prop.value = FStr(name, (old as? FStr)?.wide, (old as? FStr)?.emptyZero ?: false)
        }
        val switched = preset(save) != CUSTOM_PRESET
        if (switched) applyPreset(save, CUSTOM_PRESET)
        return name to switched
    }

    fun applyPreset(save: Save, value: Any?): String {
        val text = pyStr(value ?: "").trim()
        // The row offers "default" when the file has no preset, so the write must take it: it
        // removes the setting, as every other Game default choice does.
        if (text == DEFAULT) {
            save.remove(PRESET)
            return DEFAULT
        }
        if (text !in PRESETS.map { it.first } && text != preset(save)) {
            throw SettingsValueError("That isn't one of the presets.")
        }
        val prop = save.get(PRESET)
        save.set(PRESET, TypeName("StrProperty"), FStr(text, (prop?.value as? FStr)?.wide ?: false))
        return text
    }

    fun padValues(save: Save): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        for ((_heading, entries) in padGroups(save)) {
            for (e in entries) out[e["id"] as String] = e["value"]
        }
        return out
    }

    fun padEntryLabel(save: Save, section: String, key: String): String {
        if (section == PAD_PRESET) return "Controller Preset"
        val (action, scale, _slot) = SettingsBinds.parseBindId(key)
        return padLabel(action, scale)
    }

    /** Other controller actions in the same section that use the button this row now has. */
    fun padConflicts(save: Save, key: String): List<String> {
        val (action, scale, slot) = SettingsBinds.parseBindId(key)
        val items = padItems(save)
        val mine = items.firstOrNull {
            pyStr(SettingsBinds.field(it, "ActionName").value) == action &&
                SettingsBinds.scaleOf(SettingsBinds.field(it, "InputScale").value) == scale
        } ?: return emptyList()
        return SettingsBinds.usersOf(items, mine, slot) { i ->
            padLabel(
                pyStr(SettingsBinds.field(i, "ActionName").value),
                SettingsBinds.scaleOf(SettingsBinds.field(i, "InputScale").value),
            )
        }
    }

    // Is a controller connected? -----------------------------------------------------------------

    /**
     * The Python module asks Windows (XInput, then the joystick API) whether a controller is
     * plugged in. A plain JVM has no such call, so this reports false; the Android app decides
     * whether to show the controller tab itself.
     */
    fun controllerConnected(): Boolean = false
}
