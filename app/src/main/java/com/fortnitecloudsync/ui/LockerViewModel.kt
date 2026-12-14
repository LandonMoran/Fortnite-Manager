package com.fortnitecloudsync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.data.LockerUiState
import com.fortnitecloudsync.locker.AthenaProfile
import com.fortnitecloudsync.locker.CosmeticItem
import com.fortnitecloudsync.locker.LockerCatalog
import com.fortnitecloudsync.locker.LockerException
import com.fortnitecloudsync.locker.LockerGroup
import com.fortnitecloudsync.locker.LockerPreset
import com.fortnitecloudsync.locker.LockerService
import com.fortnitecloudsync.locker.LockerSlotKind
import com.fortnitecloudsync.locker.LockerSlots
import com.fortnitecloudsync.locker.LockerVariant
import com.fortnitecloudsync.locker.itemFor
import com.fortnitecloudsync.locker.ProfileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Locker tab.
 *
 * The loadout group and the presets are read when the tab opens. The owned
 * cosmetics and the athena profile are read the first time a slot opens,
 * because they are 34 pages and a full profile. All of it is kept for the
 * session; Refresh reads it again. Nothing polls.
 */
class LockerViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(LockerUiState())
    val state: StateFlow<LockerUiState> = _state.asStateFlow()

    private val access = LockerAccess { speak(it) }

    private var group: LockerGroup = LockerGroup.EMPTY
    private var presets: List<LockerPreset> = emptyList()

    /** The same presets, folded into their game types, as last read. */
    private var presetGroups: List<com.fortnitecloudsync.locker.PresetGroup> = emptyList()
    private var cosmetics: List<CosmeticItem>? = null
    private var profile: MutableMap<String, ProfileItem>? = null
    private var noticeSeq = 0L

    /** Say one sentence once. The screen says it as soon as [LockerUiState.noticeId] changes. */
    private fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
    }

    // Reading -----------------------------------------------------------------

    fun load() {
        if (_state.value.loaded || _state.value.busy) return
        refresh()
    }

    /** Read the group and the presets again. The item list follows on its own. */
    fun refresh() {
        val account = access.accountId() ?: run {
            speak("Sign in to Epic, then open the Locker tab.")
            return
        }
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch {
            val bearer = withContext(Dispatchers.IO) { access.token() }
            if (bearer == null) {
                _state.value = _state.value.copy(busy = false)
                return@launch
            }
            val service = LockerService(access.api(account, bearer))
            try {
                val freshGroup = withContext(Dispatchers.IO) { service.group() }
                // A preset list that does not answer is said in one sentence of its
                // own, so the loadout above it is still shown and used.
                val freshPresets = withContext(Dispatchers.IO) { runCatching { service.presetGroups() } }
                group = freshGroup
                val groups = freshPresets.getOrElse { emptyList() }
                presets = groups.flatMap { it.presets }
                cosmetics = null
                profile = null
                _state.value = _state.value.copy(
                    loaded = true,
                    busy = false,
                    slots = slotLines(),
                    presets = lockerPresetLines(presets)
                )
                if (freshPresets.isSuccess) {
                    presetGroups = groups
                    speak(presetSpeech(groups))
                } else {
                    presetGroups = emptyList()
                    speak(com.fortnitecloudsync.locker.PresetWords.READ_FAILED)
                }
                val open = _state.value.openKey
                if (open != null) ensureSlotItems(LockerSlots.byKey(open))
            } catch (e: LockerException) {
                _state.value = _state.value.copy(busy = false)
                speak(e.speakable)
            } catch (e: Exception) {
                _state.value = _state.value.copy(busy = false)
                speak("Could not read your locker. Check your connection, then refresh.")
            }
        }
    }

    private fun slotLines(): List<LockerSlotLine> = lockerSlotLines(group)

    /**
     * True when the item list was read, so the account holds items. A write then
     * refuses an empty loadout read: it would wipe his saved loadout.
     */
    private fun accountHasItems(): Boolean =
        cosmetics?.isNotEmpty() == true || profile?.isNotEmpty() == true

    // One slot ----------------------------------------------------------------

    fun openSlot(key: String) {
        val kind = LockerSlots.byKey(key) ?: return
        _state.value = _state.value.copy(
            openKey = kind.key,
            openLabel = kind.label,
            openEquipped = equippedName(kind, 0),
            row = 0,
            rows = lockerRowLabels(kind),
            query = "",
            stylesFor = null,
            styles = emptyList()
        )
        ensureSlotItems(kind)
    }

    fun closeSlot() {
        _state.value = _state.value.copy(
            openKey = null,
            openLabel = "",
            openEquipped = "",
            rows = emptyList(),
            items = emptyList(),
            stylesFor = null,
            styles = emptyList()
        )
    }

    fun pickRow(row: Int) {
        val kind = openKind() ?: return
        // A slot group with no rows has nothing to choose; coercing into an
        // empty range throws, and that error closed the app.
        if (kind.rows == 0) return
        val chosen = row.coerceIn(0, kind.rows - 1)
        _state.value = _state.value.copy(row = chosen, openEquipped = equippedName(kind, chosen))
        rebuildItems()
    }

    fun query(text: String) {
        _state.value = _state.value.copy(query = text)
        rebuildItems()
    }

    private fun openKind(): LockerSlotKind? = _state.value.openKey?.let { LockerSlots.byKey(it) }

    private fun equippedName(kind: LockerSlotKind, row: Int): String =
        lockerEquippedName(group, kind, row)

    /** Read the owned items and the profile once, then show this slot's list. */
    private fun ensureSlotItems(kind: LockerSlotKind?) {
        if (kind == null) return
        if (cosmetics != null && profile != null) {
            rebuildItems()
            return
        }
        val account = access.accountId() ?: return
        _state.value = _state.value.copy(itemsBusy = true)
        viewModelScope.launch {
            val bearer = withContext(Dispatchers.IO) { access.token() }
            if (bearer == null) {
                _state.value = _state.value.copy(itemsBusy = false)
                return@launch
            }
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val owned = LockerCatalog(access.api(account, bearer)).read()
                    val itemsProfile = AthenaProfile(access.connection, { bearer }, account).items()
                    owned to itemsProfile
                }
                cosmetics = loaded.first.items
                profile = loaded.second.toMutableMap()
                rebuildItems()
                // A read that stopped at the page limit says so, so the list is
                // never taken as his whole locker.
                loaded.first.notice.takeIf { it.isNotBlank() }?.let { speak(it) }
            } catch (e: LockerException) {
                _state.value = _state.value.copy(itemsBusy = false)
                speak(e.speakable)
            } catch (e: Exception) {
                _state.value = _state.value.copy(itemsBusy = false)
                speak("Could not read your items. Check your connection, then choose the slot again.")
            }
        }
    }

    private fun rebuildItems() {
        val kind = openKind() ?: return
        val owned = cosmetics ?: return
        _state.value = _state.value.copy(
            items = lockerItemLines(kind, owned, profile, _state.value.query),
            itemsBusy = false,
            archivedCount = lockerArchivedCount(profile)
        )
    }

    // Writing -----------------------------------------------------------------

    /** One tap equips the item. A cosmetic is not destructive, so it asks nothing. */
    fun equip(templateId: String) {
        val kind = openKind() ?: return
        val row = _state.value.row
        val account = access.accountId() ?: return
        val name = lockerSpokenName(templateId)
        viewModelScope.launch {
            val bearer = withContext(Dispatchers.IO) { access.token() } ?: return@launch
            try {
                val updated = withContext(Dispatchers.IO) {
                    LockerService(access.api(account, bearer))
                        .equip(kind, row, templateId, accountHasItems())
                }
                group = updated
                _state.value = _state.value.copy(
                    slots = slotLines(),
                    openEquipped = equippedName(kind, row)
                )
                speak("Equipped $name. It is on your character now.")
            } catch (e: LockerException) {
                speak(e.speakable)
            } catch (e: Exception) {
                speak("Could not equip $name. Check your connection, then try again.")
            }
        }
    }

    fun openStyles(templateId: String) {
        val kind = openKind() ?: return
        val record = profile?.itemFor(templateId)
        val choices = lockerStyleChoices(record) { channel ->
            currentStyle(kind, templateId, channel)
        }
        if (choices.isEmpty()) {
            speak("Could not open the styles of ${lockerSpokenName(templateId)}. This item has none.")
            return
        }
        _state.value = _state.value.copy(
            stylesFor = templateId,
            stylesForName = lockerSpokenName(templateId),
            styles = choices
        )
    }

    fun closeStyles() {
        _state.value = _state.value.copy(stylesFor = null, styles = emptyList())
    }

    /** Pick one style tag. The other channels on the item are kept. */
    fun chooseStyle(channel: String, tag: String) {
        val kind = openKind() ?: return
        val templateId = _state.value.stylesFor ?: return
        val account = access.accountId() ?: return
        val row = _state.value.row
        val kept = lockerKeptVariants(group, kind, row, channel)
        val variants = kept + LockerVariant(channel, tag)
        val name = lockerSpokenName(templateId)
        viewModelScope.launch {
            val bearer = withContext(Dispatchers.IO) { access.token() } ?: return@launch
            try {
                val updated = withContext(Dispatchers.IO) {
                    LockerService(access.api(account, bearer))
                        .equipWithStyles(kind, row, templateId, variants, accountHasItems())
                }
                group = updated
                _state.value = _state.value.copy(
                    slots = slotLines(),
                    openEquipped = equippedName(kind, row),
                    styles = _state.value.styles.map { choice ->
                        choice.copy(selected = choice.tag == tag)
                    }
                )
                speak("Equipped $name with the ${styleWord(tag)} style. It is on your character now.")
            } catch (e: LockerException) {
                speak(e.speakable)
            } catch (e: Exception) {
                speak("Could not change the style of $name. Check your connection, then try again.")
            }
        }
    }

    private fun currentStyle(kind: LockerSlotKind, templateId: String, channel: String): String? =
        lockerCurrentStyle(group, kind, templateId, _state.value.row, channel)

    /** Put one saved preset's whole slot list back. */
    fun usePreset(index: Int) {
        val preset = presets.getOrNull(index) ?: return
        val account = access.accountId() ?: return
        val name = preset.shownName
        viewModelScope.launch {
            val bearer = withContext(Dispatchers.IO) { access.token() } ?: return@launch
            try {
                val updated = withContext(Dispatchers.IO) {
                    LockerService(access.api(account, bearer))
                        .applyPreset(preset, accountHasItems())
                }
                group = updated
                _state.value = _state.value.copy(slots = slotLines())
                val kind = openKind()
                if (kind != null) _state.value = _state.value.copy(openEquipped = equippedName(kind, _state.value.row))
                speak("Equipped the preset $name. Every item in it is on your character now.")
            } catch (e: LockerException) {
                // A preset the code refuses is not one he can use: it is taken off
                // the list, so a second tap cannot fail again the same way.
                dropPreset(index)
                speak(e.speakable)
            } catch (e: Exception) {
                speak("Could not equip the preset $name. Check your connection, then try again.")
            }
        }
    }

    /** The preset list as it was last read, group by group. */
    fun lastPresetSpeech(): String = presetSpeech(presetGroups)

    /**
     * Take one preset off the list after the service or the code refused it.
     * The spoken groups are rebuilt with the rows, so a refused preset is not said
     * again when the list is asked for.
     */
    private fun dropPreset(index: Int) {
        val before = PresetList(presets = presets, groups = presetGroups)
        val after = presetListWithout(before, index)
        if (after === before) return
        presets = after.presets
        presetGroups = after.groups
        _state.value = _state.value.copy(presets = lockerPresetLines(after.presets))
    }

    // Archived -----------------------------------------------------------------

    private val archived = LockerArchived(
        access = access,
        profile = { profile },
        setProfile = { profile = it },
        refreshItems = { rebuildItems() },
        say = { speak(it) },
        scope = viewModelScope
    )

    /** Unarchive one item. */
    fun unarchive(templateId: String) = archived.unarchive(templateId)

    /** Unarchive every archived item in one batch call. */
    fun unarchiveAll() = archived.unarchiveAll()
}
