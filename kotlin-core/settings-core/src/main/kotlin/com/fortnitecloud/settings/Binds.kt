/**
 * Keyboard and mouse bindings and mouse sensitivity, as the settings editor shows them.
 *
 * A line-for-line port of `fa11y_settings/client_settings_binds.py`. Bindings live in
 * UserBindingsPerSubGame, a map from game mode to a list of FortActionKeyMapping. An action with an
 * axis appears once per direction, told apart by InputScale, and "None" means no key. The game also
 * keeps actions its keyboard menu never shows, such as Reset Camera, which is listed first under
 * Camera; the gyro actions come last.
 *
 * The data tables are in `BindsTables.kt`. Every one of them is still reached as `SettingsBinds.X`,
 * so no caller changed.
 */
package com.fortnitecloud.settings

import java.math.BigDecimal
import java.math.RoundingMode

object SettingsBinds {
    const val BIND = "bind"
    const val SENS = "sens"
    const val BINDINGS = "UserBindingsPerSubGame"
    const val MENU_LIST = "ESubGame::Athena"
    const val SHARED_LIST = "ESubGame::Invalid"
    const val UNBOUND = "None"

    val SENSITIVITY: List<SensSpec> = BindsTables.SENSITIVITY

    val SENS_DESCRIPTIONS: Map<String, String> = BindsTables.SENS_DESCRIPTIONS

    /** Key names Fortnite stores (Unreal's FKey names) and how to say them. */
    val KEYS: List<Pair<String, String>> = BindsTables.KEYS

    val KEY_LABELS: Map<String, String> = BindsTables.KEY_LABELS

    /**
     * Actions Fortnite's Keyboard Controls menu leaves out (checked against 42.40's menu): Reset
     * Camera goes first under Camera, the gyro actions last.
     */
    const val CAMERA_HEADING = "Camera"
    const val GYRO_HEADING = "Gyro Aiming"

    val CAMERA: Map<String, String> = BindsTables.CAMERA

    val GYRO: Map<String, String> = BindsTables.GYRO

    /** Actions left off this list: forced walking and jogging speeds, and the look axes. */
    val LEFT_OUT: Set<String> = BindsTables.LEFT_OUT

    val NOTES: Map<String, String> = BindsTables.NOTES

    const val GYRO_NOTE = BindsTables.GYRO_NOTE

    /** Menu names for actions, keyed by (ActionName, InputScale) where an axis has two directions. */
    val LABELS: List<Pair<Any, String>> = BindsTables.LABELS

    private val labelGrid: Map<Pair<String, Double>, String> = BindsTables.labelGrid

    private val labelSingle: Map<String, String> = BindsTables.labelSingle

    /** Fortnite's internal group names and code names, as the menu's section headings. */
    val GROUPS: List<Pair<String, String>> = BindsTables.GROUPS

    val SENS_PROPERTIES: Set<String> = BindsTables.SENS_PROPERTIES

    // Shared field helpers ---------------------------------------------------------------------

    /** The property with this name, or null when the struct does not hold one. */
    internal fun fieldOrNull(struct: Any?, name: String): Prop? {
        val props = (struct as? Struct)?.props as? List<*> ?: return null
        return props.filterIsInstance<Prop>().firstOrNull { it.name.text == name }
    }

    /** The property with this name, or a NoSuchElementException as Python's `next()` raises. */
    internal fun field(struct: Any?, name: String): Prop =
        fieldOrNull(struct, name) ?: throw NoSuchElementException("no property named $name")

    /** The struct properties, as the mutable list the Python module edits in place. */
    @Suppress("UNCHECKED_CAST")
    internal fun props(struct: Struct): MutableList<Prop> =
        struct.props as? MutableList<Prop> ?: throw ClassCastException("struct has no property list")

    internal fun scaleOf(value: Any?): Double =
        if (value is Int || value is Long || value is Double || value is Float) pyStr(value).toDouble() else 1.0

    /** The bind lists by game mode. */
    internal fun lists(save: Save): MutableMap<String, MutableList<Any?>> {
        val prop = save.get(BINDINGS)
        val map = prop?.value as? MapValue ?: return mutableMapOf()
        val out = mutableMapOf<String, MutableList<Any?>>()
        for ((sub, value) in map.items) {
            if (value is Struct) {
                val items = (value.props as? List<*>)?.filterIsInstance<Prop>()?.firstOrNull()?.value as? Array
                // The parsed items are a mutable list, so the turning rows can add and remove entries
                // in place, as the Python module does.
                @Suppress("UNCHECKED_CAST")
                val list = items?.items as? MutableList<Any?>
                // An existing but empty list stays in the map, as it does in Python: the turn
                // rows add their entry to it.
                if (list != null) out[pyStr(sub)] = list
            }
        }
        return out
    }

    fun bindId(action: String, scale: Double, slot: Int): String = "$action@${pyG(scale)}#$slot"

    fun parseBindId(key: String): Triple<String, Double, Int> {
        val match = Regex("(.+)@(-?[0-9.]+)#([12])").matchEntire(key)
            ?: throw SettingsValueError("Unknown setting.")
        return Triple(match.groupValues[1], match.groupValues[2].toDouble(), match.groupValues[3].toInt())
    }

    private fun matching(save: Save, action: String, scale: Double): List<Struct> {
        val lists = lists(save)
        val out = mutableListOf<Struct>()
        for (sub in listOf(MENU_LIST, SHARED_LIST)) {
            for (item in lists[sub] ?: continue) {
                if (pyStr(field(item, "ActionName").value) == action &&
                    scaleOf(field(item, "InputScale").value) == scale
                ) {
                    out.add(item as Struct)
                }
            }
        }
        return out
    }

    private fun keyProp(item: Struct, slot: Int): Prop =
        field(field(item, "KeyBind$slot").value, "KeyName")

    fun currentKey(save: Save, action: String, scale: Double, slot: Int): String? {
        for (item in matching(save, action, scale)) return pyStr(keyProp(item, slot).value)
        return null
    }

    fun actionLabel(action: String, scale: Double): String {
        for (row in SettingsTurning.DIRECTIONS) {
            if (action == row.axis && Math.copySign(1.0, scale) == row.sign) return row.label
        }
        val label = labelGrid[action to scale] ?: labelSingle[action]
        if (label != null && label.isNotEmpty()) return label
        val words = SettingsCatalog.splitWords(action.replace('.', ' '))
        return words + if (scale < 0) " (reverse)" else ""
    }

    /** The section the game's own grouping puts an action in. Keys only clash within one. */
    private fun headingOf(item: Struct): String =
        groupHeading(pyStr(field(item, "ActionGroup").value).split("::").last())

    /**
     * Actions in mine's section that also use the key in mine's slot: other actions in either
     * slot, and mine in its other slot.
     */
    fun usersOf(
        items: List<Any?>,
        mine: Struct,
        slot: Int,
        label: ((Any?) -> String)? = null,
    ): List<String> {
        val nameOf = label ?: { i: Any? ->
            actionLabel(pyStr(field(i, "ActionName").value), scaleOf(field(i, "InputScale").value))
        }
        val key = pyStr(keyProp(mine, slot).value)
        if (key.isEmpty() || key == UNBOUND) return emptyList()

        fun ident(item: Any?): Pair<String, Double> =
            pyStr(field(item, "ActionName").value) to Math.copySign(1.0, scaleOf(field(item, "InputScale").value))

        val out = mutableListOf<String>()
        for (item in items) {
            if (ident(item).first in LEFT_OUT - setOf("Turn", "LookUp") || headingOf(item as Struct) != headingOf(mine)) {
                continue
            }
            val slots = if (ident(item) == ident(mine)) listOf(3 - slot) else listOf(1, 2)
            if (slots.any { pyStr(keyProp(item, it).value) == key } && nameOf(item) !in out) {
                out.add(nameOf(item))
            }
        }
        return out
    }

    fun groupHeading(group: String): String {
        for ((prefix, heading) in GROUPS) if (group == prefix) return heading
        for ((prefix, heading) in GROUPS) if (group.startsWith(prefix)) return heading
        return SettingsCatalog.splitWords(group)
    }

    /** Python's `KEY_LABELS.get(name or UNBOUND, name or '')`: an empty name means not bound. */
    fun keyLabel(name: String?): String {
        val chosen = if (name.isNullOrEmpty()) UNBOUND else name
        return KEY_LABELS[chosen] ?: chosen
    }

    /**
     * A key row's control: a button that waits for a key or mouse button and shows the key's name.
     * The window sends back the Fortnite name of what was pressed.
     */
    fun keyFields(current: String?): Map<String, Any?> = linkedMapOf(
        "kind" to "keybind",
        "capture" to "key",
        // Python's `current or UNBOUND`: an empty key name counts as no key.
        "value" to (if (current.isNullOrEmpty()) UNBOUND else current),
        "display" to keyLabel(current),
    )

    /**
     * The menu list's actions, two key rows each, grouped under the menu's headings: Camera first,
     * Gyro Aiming last.
     *
     * One entry the file cannot describe is left out and named in [skipped], so it never takes
     * the whole tab with it.
     */
    fun bindGroups(
        save: Save,
        skipped: MutableList<String>? = null,
    ): List<Pair<String, List<LinkedHashMap<String, Any?>>>> {
        val groups = linkedMapOf<String, MutableList<LinkedHashMap<String, Any?>>>()
        val seen = mutableSetOf<Pair<String, Double>>()
        for (item in lists(save)[MENU_LIST] ?: emptyList<Any?>()) {
            val struct = item as? Struct
            if (struct == null) {
                skipped?.add("A keyboard binding")
                continue
            }
            val rows = runCatching { bindRows(struct, seen) }.getOrNull()
            if (rows == null) {
                skipped?.add(bindName(struct))
                continue
            }
            for ((heading, row) in rows) groups.getOrPut(heading) { mutableListOf() }.add(row)
        }
        val camera = groups.remove(CAMERA_HEADING)
        val gyro = groups.remove(GYRO_HEADING)
        return (if (camera != null) listOf(CAMERA_HEADING to camera) else emptyList()) +
            groups.entries.map { it.key to it.value.toList() } +
            (if (gyro != null) listOf(GYRO_HEADING to gyro) else emptyList())
    }

    /** The two rows one binding entry makes, or none when it is a repeat or left out. */
    private fun bindRows(
        struct: Struct,
        seen: MutableSet<Pair<String, Double>>,
    ): List<Pair<String, LinkedHashMap<String, Any?>>> {
        val action = pyStr(field(struct, "ActionName").value)
        val scale = scaleOf(field(struct, "InputScale").value)
        if (action to scale in seen || action in LEFT_OUT) return emptyList()
        seen.add(action to scale)
        val heading = when {
            action in CAMERA -> CAMERA_HEADING
            action in GYRO -> GYRO_HEADING
            else -> groupHeading(pyStr(field(struct, "ActionGroup").value).split("::").last())
        }
        val label = actionLabel(action, scale)
        val note = if (action in GYRO) GYRO_NOTE else NOTES[action] ?: ""
        val rows = mutableListOf<Pair<String, LinkedHashMap<String, Any?>>>()
        for (slot in listOf(1, 2)) {
            val key = pyStr(keyProp(struct, slot).value)
            val row = linkedMapOf<String, Any?>(
                "id" to "$BIND/${bindId(action, scale, slot)}",
                "section" to BIND,
                "key" to bindId(action, scale, slot),
                "label" to if (slot == 1) label else "$label, second key",
                "description" to if (slot == 1) note else "",
                "show_description" to (note.isNotEmpty() && slot == 1),
            )
            row.putAll(keyFields(key))
            row["default"] = null
            rows.add(heading to row)
        }
        return rows
    }

    /** A plain name for a binding entry the file cannot describe. */
    private fun bindName(struct: Struct): String {
        val action = fieldOrNull(struct, "ActionName")?.value ?: return "A keyboard binding"
        return actionLabel(pyStr(action), 1.0)
    }

    fun bindLabel(key: String): String {
        val (action, scale, slot) = parseBindId(key)
        val label = actionLabel(action, scale)
        return if (slot == 1) label else "$label, second key"
    }

    fun applyBind(save: Save, key: String, value: Any?): String {
        val (action, scale, slot) = parseBindId(key)
        val name = pyStr(value ?: "").trim().ifEmpty { UNBOUND }
        val items = matching(save, action, scale)
        if (items.isEmpty()) throw SettingsValueError("Unknown setting.")
        val allowed = KEY_LABELS.keys + items.map { pyStr(keyProp(it, slot).value) }
        if (name !in allowed) throw SettingsValueError("That isn't one of the keys.")
        for (item in items) {
            val prop = keyProp(item, slot)
            val old = prop.value
            prop.value = FStr(name, (old as? FStr)?.wide, (old as? FStr)?.emptyZero ?: false)
        }
        return name
    }

    fun bindValues(save: Save): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>()
        for ((_heading, entries) in bindGroups(save)) {
            for (e in entries) out[e["key"] as String] = e["value"]
        }
        return out
    }

    /** Other actions in the same section that use the key this row now has. */
    fun conflicts(save: Save, key: String): List<String> {
        val (action, scale, slot) = parseBindId(key)
        val mine = matching(save, action, scale).firstOrNull() ?: return emptyList()
        return usersOf(lists(save)[MENU_LIST] ?: emptyList<Any?>(), mine, slot)
    }

    // Sensitivity ------------------------------------------------------------------------------

    private fun sensSpec(key: String): SensSpec =
        SENSITIVITY.firstOrNull { it.key == key } ?: throw SettingsValueError("Unknown setting.")

    fun sensValue(save: Save, key: String): Double? {
        val spec = sensSpec(key)
        val prop = save.get(spec.props[0])
        val value = prop?.value
        if (value !is Double || value < 0) return null
        return pyRound(value * spec.factor, 3)
    }

    fun sensEntries(save: Save, skipped: MutableList<String>? = null): List<LinkedHashMap<String, Any?>> {
        val entries = mutableListOf<LinkedHashMap<String, Any?>>()
        for (spec in SENSITIVITY) {
            val read = runCatching { sensValue(save, spec.key) }
            if (read.isFailure) {
                skipped?.add(spec.label)
                continue
            }
            // A setting the file does not have is simply not shown, as in the Python.
            val value = read.getOrNull() ?: continue
            entries.add(
                linkedMapOf(
                    "id" to "$SENS/${spec.key}",
                    "section" to SENS,
                    "key" to spec.key,
                    "label" to spec.label,
                    "description" to SENS_DESCRIPTIONS.getValue(spec.key),
                    "show_description" to true,
                    "kind" to "number",
                    "value" to value,
                    "min" to spec.low,
                    "max" to spec.high,
                    "step" to 0.1,
                    "decimals" to 2,
                    "default" to null,
                )
            )
        }
        return entries
    }

    fun sensLabel(key: String): String = sensSpec(key).label

    fun applySens(save: Save, key: String, value: Any?): Double {
        val spec = sensSpec(key)
        val text = if (value is String) value.trim() else pyStr(value)
        val percent = pyFloat(text)
            ?: throw SettingsValueError("Enter a percent from ${pyG(spec.low)} to ${pyG(spec.high)}.")
        if (!percent.isFinite() || percent < spec.low || percent > spec.high) {
            throw SettingsValueError("Enter a percent from ${pyG(spec.low)} to ${pyG(spec.high)}.")
        }
        val stored = percent / spec.factor
        for (name in spec.props) {
            val prop = save.get(name)
            if (prop != null) prop.value = stored
        }
        return pyRound(percent, 3)
    }

    /** Python's `round(percent, 3)` keeps the stored value a clean float. */
    internal fun round3(value: Double): Double = BigDecimal(value).setScale(3, RoundingMode.HALF_EVEN).toDouble()
}
