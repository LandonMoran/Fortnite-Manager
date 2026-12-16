package com.fortnitecloudsync.data

/** One slot group, as the Locker tab speaks it: the label and what is equipped. */
data class LockerSlotLine(
    val key: String,
    val label: String,
    val equipped: String
)

/** One owned item in a slot, with its archived flag and whether it has styles. */
data class LockerItemLine(
    val templateId: String,
    val name: String,
    val archived: Boolean,
    val hasStyles: Boolean
)

/** One style choice on an item. */
data class LockerStyleChoice(val channel: String, val tag: String, val selected: Boolean)

/**
 * One saved preset.
 *
 * [key] is unique in the list. The game numbers presets inside each loadout
 * type, so two presets can share an index; a shared list key made Compose throw
 * and closed the app. [index] is the position the Equip button uses. [group] is
 * the type's readable name, which the list says and each row draws.
 */
data class LockerPresetLine(
    val index: Int,
    val name: String,
    val key: String = "preset-$index-$name",
    val group: String = ""
)

/** Everything the Locker tab draws. The view model owns it. */
data class LockerUiState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val slots: List<LockerSlotLine> = emptyList(),
    val presets: List<LockerPresetLine> = emptyList(),
    // The open slot, when one is open.
    val openKey: String? = null,
    val openLabel: String = "",
    val openEquipped: String = "",
    // The row inside the open slot: emotes and wraps have more than one.
    val rows: List<String> = emptyList(),
    val row: Int = 0,
    val query: String = "",
    val items: List<LockerItemLine> = emptyList(),
    val itemsBusy: Boolean = false,
    /** True when the last item read stopped early, so the list may be short. */
    val itemsFailed: Boolean = false,
    /** True while an equip, style change or preset write runs. */
    val writeBusy: Boolean = false,
    /** How many items the last whole read found. Zero means no read yet. */
    val itemsCount: Int = 0,
    val archivedCount: Int = 0,
    // The style chooser, when it is open.
    val stylesFor: String? = null,
    val stylesForName: String = "",
    val styles: List<LockerStyleChoice> = emptyList(),
    val notice: String = "",
    val noticeId: Long = 0L
)

/** Every locker action the screen can take. The screen only draws and calls these. */
data class LockerActions(
    val load: () -> Unit = {},
    val refresh: () -> Unit = {},
    val openSlot: (String) -> Unit = {},
    val closeSlot: () -> Unit = {},
    val pickRow: (Int) -> Unit = {},
    val query: (String) -> Unit = {},
    val equip: (String) -> Unit = {},
    /** One tap on a cosmetic row: say its name and open its styles. */
    val openItem: (String) -> Unit = {},
    /** Read the items again after a page did not arrive. */
    val tryAgain: () -> Unit = {},
    val openStyles: (String) -> Unit = {},
    val chooseStyle: (String, String) -> Unit = { _, _ -> },
    val closeStyles: () -> Unit = {},
    val usePreset: (Int) -> Unit = {},
    val unarchive: (String) -> Unit = {},
    val unarchiveAll: () -> Unit = {}
)
