package com.fortnitecloudsync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.data.LockerUiState
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.locker.AthenaProfile
import com.fortnitecloudsync.locker.CosmeticItem
import com.fortnitecloudsync.locker.CosmeticNames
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * The Locker tab.
 *
 * Three reads, in the order that keeps the screen moving:
 *
 * 1. the cache on disk, so the slots and the preset rows are drawn with no
 *    network at all;
 * 2. the loadout group and the saved presets, which are small calls;
 * 3. the owned cosmetics and the athena profile, which are big reads and load on
 *    their own, after the slots are already on screen.
 *
 * The item read never holds the screen. Every read keeps what it already has, and
 * a page that does not arrive says so in one sentence. Nothing polls.
 */
class LockerViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(LockerUiState())
    val state: StateFlow<LockerUiState> = _state.asStateFlow()

    private val access = LockerAccess { speak(it) }

    private val cache = LockerCache(application.filesDir)

    init {
        // The name map ships as an Android asset. Only the app installs this
        // reader; the JVM tests keep the jar reader inside CosmeticNames.
        CosmeticNames.useLoader {
            application.assets.open(NAME_ASSET)
        }
        // The name map is large. Read it once on IO, so the first tap on a
        // cosmetic never reads the asset on the UI thread.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                CosmeticNames.knownNames
            } catch (e: Exception) {
                SessionLog.add(
                    "Locker item names could not be loaded.",
                    e.message ?: e::class.java.simpleName
                )
            }
        }
    }

    private var loading = false
    private var rebuildSeq = 0L
    @Volatile
    private var generation = 0L
    // A style screen opened before a row, slot or other style change is stale.
    private var styleOpenSeq = 0L
    // Bumped by every write, so a read that overlapped a write is dropped.
    @Volatile
    private var writeEpoch = 0L
    private val jobs = mutableListOf<Job>()

    private fun track(job: Job) {
        synchronized(jobs) { jobs += job }
        job.invokeOnCompletion { synchronized(jobs) { jobs.remove(job) } }
    }

    private fun launchTracked(block: suspend (Long) -> Unit) {
        val gen = generation
        val job = viewModelScope.launch { block(gen) }
        track(job)
    }

    private var group: LockerGroup = LockerGroup.EMPTY
    private var presets: List<LockerPreset> = emptyList()

    /** The same presets, folded into their game types, as last read. */
    private var presetGroups: List<com.fortnitecloudsync.locker.PresetGroup> = emptyList()
    private var cosmetics: List<CosmeticItem>? = null
    private var profile: MutableMap<String, ProfileItem>? = null

    /** The item ids from the cache, so a slot opens before the item read answers. */
    private var cachedItemIds: List<String> = emptyList()
    private val noticeSeq = AtomicLong(0L)

    /** Say one sentence once. The screen says it as soon as [LockerUiState.noticeId] changes. */
    private fun speak(sentence: String) {
        // Speech can start on an IO thread (the token path). The state change runs
        // on the main dispatcher, so ids and state writes stay in order.
        val gen = generation
        viewModelScope.launch {
            if (gen != generation) return@launch
            val id = noticeSeq.incrementAndGet()
            _state.update { it.copy(notice = sentence, noticeId = id) }
        }
    }

    // Reading -----------------------------------------------------------------

    /** Sign-out or account change: forget every row and cache for the last account. */
    fun reset() {
        generation += 1
        synchronized(jobs) {
            jobs.forEach { it.cancel() }
            jobs.clear()
        }
        archived.reset()
        loading = false
        rebuildSeq += 1
        styleOpenSeq += 1
        writeEpoch += 1
        group = LockerGroup.EMPTY
        presets = emptyList()
        presetGroups = emptyList()
        cosmetics = null
        profile = null
        cachedItemIds = emptyList()
        access.clearToken()
        _state.value = LockerUiState()
    }

    fun load() {
        if (_state.value.loaded || _state.value.busy || loading) return
        loading = true
        launchTracked { gen ->
            val account = withContext(Dispatchers.IO) { access.accountId() }
            if (gen != generation) return@launchTracked
            if (account == null) {
                loading = false
                speak("Sign in to Epic, then open the Locker tab.")
                return@launchTracked
            }
            // The cache is read off the UI thread: the tab opens at once, with the
            // names it already knows, and the main thread never waits on disk.
            val cached = withContext(Dispatchers.IO) { cache.read(account) }
            if (gen != generation) return@launchTracked
            if (cached != null) {
                // Restore the group with the cached rows, so opening a slot
                // offline shows the same item the cached row says.
                cached.group?.let { group = it }
                val rows = withContext(Dispatchers.IO) {
                    cached.slots.ifEmpty { slotLines() }
                }
                if (gen != generation) return@launchTracked
                cachedItemIds = cached.itemIds
                _state.value = _state.value.copy(
                    loaded = true,
                    slots = rows,
                    presets = cached.presets,
                    itemsCount = cached.itemIds.size
                )
                speak(LockerWords.FROM_CACHE)
            }
            if (gen != generation) return@launchTracked
            loading = false
            readSlots(quiet = cached != null)
        }
    }

    /**
     * He pressed Refresh. The slots and the presets are read again, and the item
     * list follows on its own. Nothing is cleared while it runs.
     */
    fun refresh() = readSlots(quiet = false)

    private fun readSlots(quiet: Boolean) {
        if (_state.value.busy || loading || _state.value.writeBusy) return
        val writeAtStart = writeEpoch
        _state.value = _state.value.copy(busy = true)
        if (!quiet) speak(LockerWords.SLOTS_STARTED)
        launchTracked { gen ->
            val account = withContext(Dispatchers.IO) { access.accountId() }
            if (gen != generation) return@launchTracked
            if (account == null) {
                _state.value = _state.value.copy(busy = false)
                speak("Sign in to Epic, then open the Locker tab.")
                return@launchTracked
            }
            val token = withContext(Dispatchers.IO) { access.token { gen == generation } }
            if (gen != generation) return@launchTracked
            val bearer = token.bearer
            if (bearer == null) {
                _state.value = _state.value.copy(busy = false)
                return@launchTracked
            }
            val service = LockerService(access.api(account, bearer) { gen == generation })
            val freshGroup = withContext(Dispatchers.IO) { runCatching { service.group() } }
            if (gen != generation) return@launchTracked
            if (writeAtStart != writeEpoch) {
                _state.value = _state.value.copy(busy = false)
                return@launchTracked
            }
            val failed = freshGroup.exceptionOrNull()
            if (freshGroup.isFailure) {
                // The rows from before stay: a failed refresh never empties the tab.
                _state.value = _state.value.copy(busy = false)
                speak(
                    if (failed is LockerException && failed.status != null) failed.speakable
                    else LockerWords.readFailed(statusOf(failed), "your loadout")
                )
                return@launchTracked
            }
            // A preset list that does not answer is said in one sentence of its
            // own, so the loadout above it is still shown and used.
            val freshPresets = withContext(Dispatchers.IO) { runCatching { service.presetGroups() } }
            if (gen != generation) return@launchTracked
            if (writeAtStart != writeEpoch) {
                _state.value = _state.value.copy(busy = false)
                return@launchTracked
            }
            val newGroup = freshGroup.getOrThrow()
            // A failed preset read keeps the cached presets instead of replacing
            // them with an empty list.
            val groups = if (freshPresets.isSuccess) freshPresets.getOrThrow() else presetGroups
            val newSlots = withContext(Dispatchers.IO) { lockerSlotLines(newGroup) }
            val newPresets = if (freshPresets.isSuccess) groups.flatMap { it.presets } else presets
            val newPresetLines = if (freshPresets.isSuccess) {
                withContext(Dispatchers.IO) { lockerPresetLines(newPresets) }
            } else {
                _state.value.presets
            }
            if (gen != generation) return@launchTracked
            if (writeAtStart != writeEpoch) {
                _state.value = _state.value.copy(busy = false)
                return@launchTracked
            }
            val changed = newSlots != _state.value.slots || newPresetLines != _state.value.presets
            group = newGroup
            if (freshPresets.isSuccess) {
                presets = newPresets
                presetGroups = groups
            }
            _state.value = _state.value.copy(
                loaded = true,
                busy = false,
                slots = newSlots,
                presets = newPresetLines
            )
            refreshOpenSlot()
            writeCache(account)
            val readLine: String? = if (freshPresets.isSuccess) {
                // An automatic read says nothing when nothing changed.
                if (!quiet || changed) presetSpeech(groups) else null
            } else {
                com.fortnitecloudsync.locker.PresetWords.READ_FAILED
            }
            // The item names follow on their own, so the slots never wait for them.
            // One state change carries the preset sentence and the item read sentence,
            // so the first sentence is never lost to StateFlow conflation.
            val open = _state.value.openKey
            val startedItems = if (open != null) {
                ensureSlotItems(LockerSlots.byKey(open), opening = readLine)
            } else if (cosmetics == null && !quiet) {
                // A first read: the item list is fetched in the background, so the
                // first slot he opens already has its names.
                ensureSlotItems(LockerSlots.all.firstOrNull(), opening = readLine)
            } else {
                false
            }
            if (!startedItems && !readLine.isNullOrBlank()) speak(readLine)
        }
    }

    private fun slotLines(): List<LockerSlotLine> = lockerSlotLines(group)

    /**
     * True when the item list was read, so the account holds items. A write then
     * refuses an empty loadout read: it would wipe his saved loadout.
     */
    private fun accountHasItems(): Boolean =
        cosmetics?.isNotEmpty() == true ||
            profile?.isNotEmpty() == true ||
            cachedItemIds.isNotEmpty()

    /** Epic's status from a failure, or null when no answer arrived. */
    private fun statusOf(failure: Throwable?): Int? =
        (failure as? LockerException)?.status?.takeIf { it != 0 }

    // One slot ----------------------------------------------------------------

    fun openSlot(key: String) {
        val kind = LockerSlots.byKey(key) ?: return
        styleOpenSeq += 1
        val (equipped, rows) = lockerOpenSlot(group, kind, _state.value.slots)
        _state.value = _state.value.copy(
            openKey = kind.key,
            openLabel = kind.label,
            openEquipped = equipped,
            row = 0,
            rows = rows,
            query = "",
            stylesFor = null,
            styles = emptyList()
        )
        // The cached rows are drawn before the read starts, so the slot is never
        // an empty screen. The rows are built off the UI thread.
        if (cachedItemIds.isNotEmpty() && cosmetics == null) {
            rebuildItems()
        }
        ensureSlotItems(kind)
    }

    fun closeSlot() {
        styleOpenSeq += 1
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
        styleOpenSeq += 1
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

    /** Rebuild the open slot from the live group when that group arrives. */
    private fun refreshOpenSlot() {
        val kind = openKind() ?: return
        val row = _state.value.row
        _state.value = _state.value.copy(
            openEquipped = equippedName(kind, row),
            rows = lockerRowLabels(kind, group)
        )
    }

    /** Read the owned items and the profile, then show this slot's list. */
    private fun ensureSlotItems(
        kind: LockerSlotKind?,
        force: Boolean = false,
        opening: String? = null
    ): Boolean {
        if (kind == null) return false
        if (!force && cosmetics != null) {
            rebuildItems()
            return false
        }
        // One item read at a time, so a double tap cannot start two reads.
        // A write is not overlapped: an old item read could replace its profile
        // and cache when it finishes.
        if (_state.value.itemsBusy || _state.value.writeBusy) return false
        val writeAtStart = writeEpoch
        _state.value = _state.value.copy(itemsBusy = true, itemsFailed = false)
        speak(
            listOfNotNull(opening?.takeIf { it.isNotBlank() }, LockerWords.ITEMS_STARTED)
                .joinToString(" ")
        )
        launchTracked { gen ->
            fun stale(): Boolean = gen != generation || writeAtStart != writeEpoch
            fun dropStale() {
                if (gen == generation) _state.value = _state.value.copy(itemsBusy = false)
            }
            val account = withContext(Dispatchers.IO) { access.accountId() }
            if (stale()) {
                dropStale()
                return@launchTracked
            }
            if (account == null) {
                // A press that ends with no word is a dead end. Say why it stopped.
                _state.value = _state.value.copy(itemsBusy = false)
                speak(LockerWords.NOT_SIGNED_IN)
                return@launchTracked
            }
            val token = withContext(Dispatchers.IO) { access.token { !stale() } }
            if (stale()) {
                dropStale()
                return@launchTracked
            }
            val bearer = token.bearer
            if (bearer == null) {
                // The read started with a spoken line, so it must not stop in
                // silence. The busy flag is cleared and the reason is said. When
                // the token path already spoke the real failure, do not replace
                // it with a false "sign-in not ready" line.
                _state.value = _state.value.copy(itemsBusy = false, itemsFailed = true)
                if (!token.spoke) speak(LockerWords.NO_TOKEN)
                return@launchTracked
            }
            // Both reads keep every page they get. A page that fails stops that
            // read and says the list may be short; it never throws the list away.
            val catalogRead = withContext(Dispatchers.IO) {
                runCatching { LockerCatalog(access.api(account, bearer) { !stale() }).readKeepingPages() }
            }
            if (stale()) {
                dropStale()
                return@launchTracked
            }
            val freshProfile = withContext(Dispatchers.IO) {
                runCatching {
                    try {
                        AthenaProfile(access.bigConnection, { bearer }, account).items()
                    } catch (e: LockerException) {
                        if (e.status != 401) throw e
                        val renewed = access.renew(Session.freshEpicToken(), account) { !stale() } ?: throw e
                        AthenaProfile(access.bigConnection, { renewed }, account).items()
                    }
                }
            }
            if (stale()) {
                dropStale()
                return@launchTracked
            }
            val catalog = catalogRead.getOrNull()
            val items = catalog?.items.orEmpty()
            val freshProfileMap = freshProfile.getOrNull()
            val cleanCatalog = catalog != null && !catalog.failed && !catalog.stoppedEarly
            if (cleanCatalog) {
                cosmetics = items
            } else if (items.isNotEmpty()) {
                cosmetics = items
            }
            freshProfileMap?.let { profile = it.toMutableMap() }
            val cleanFull = cleanCatalog && freshProfileMap != null
            if (cleanFull) {
                cachedItemIds = lockerOwnedIds(cosmetics, profile, emptyList())
            } else {
                cachedItemIds = lockerOwnedIds(cosmetics, profile, cachedItemIds)
            }

            val count = lockerOwnedIds(cosmetics, profile, cachedItemIds).size
            val before = _state.value.itemsCount
            val profileFailure = freshProfile.exceptionOrNull()
            val catalogResult = catalogRead.getOrNull()
            val catalogUnreadable = catalogResult?.pageUnreadable == true
            val failedStatus = catalogResult?.failedStatus
                ?: statusOf(profileFailure)
                ?: if (freshProfile.isFailure && catalogRead.isSuccess) 0 else null
            _state.value = _state.value.copy(
                itemsCount = if (cleanFull) count else count.coerceAtLeast(before),
                itemsBusy = false,
                itemsFailed = failedStatus != null || catalogUnreadable
            )
            rebuildItems()
            writeCache(account)
            when {
                // A 200 page that could not be read is not a lost link.
                catalogUnreadable -> speak(catalogResult?.notice ?: LockerCatalog.PAGE_UNREADABLE)
                // Nothing arrived at all: say Epic's status, not that it worked.
                failedStatus != null && count == 0 ->
                    speak(LockerWords.readFailed(failedStatus, "your items"))
                failedStatus != null -> {
                    val catalogFailure = catalogResult
                        ?.takeIf { it.failed }
                        ?.notice
                        ?.takeIf { it.isNotBlank() }
                    val profileFailureSentence = (profileFailure as? LockerException)
                        ?.speakable
                        ?.takeIf { it.isNotBlank() }
                    speak(
                        catalogFailure
                            ?: profileFailureSentence
                            ?: LockerWords.readFailed(failedStatus, "your items")
                    )
                }
                !catalogRead.isSuccess ->
                    speak(LockerWords.readFailed(statusOf(catalogRead.exceptionOrNull()), "your items"))
                catalogResult?.notice?.isNotBlank() == true -> speak(catalogResult.notice)
                // A new count is said once. An unchanged one says nothing.
                count != before -> speak(LockerWords.itemsLoaded(count))
            }
        }
        return true
    }

    /** He pressed Try again after a page did not arrive. */
    fun tryAgain() {
        val kind = openKind()
        if (kind == null) {
            refresh()
            return
        }
        ensureSlotItems(kind, force = true)
    }

    private fun rebuildItems() {
        val kind = openKind() ?: return
        val owned = lockerOwnedIds(cosmetics, profile, cachedItemIds)
        if (owned.isEmpty()) return
        val profileNow = profile
        val query = _state.value.query
        rebuildSeq += 1
        val seq = rebuildSeq
        launchTracked { gen ->
            val built = withContext(Dispatchers.IO) {
                lockerItemLinesFromIds(kind, owned, profileNow, query) to
                    lockerArchivedCount(profileNow)
            }
            if (gen != generation || seq != rebuildSeq) return@launchTracked
            _state.value = _state.value.copy(
                items = built.first,
                archivedCount = built.second
            )
        }
    }

    private fun writeCache(account: String) {
        val gen = generation
        val epoch = writeEpoch
        val ids = lockerOwnedIds(cosmetics, profile, cachedItemIds)
        if (ids.isEmpty()) return
        val value = CachedLocker(
            slots = _state.value.slots,
            presets = _state.value.presets,
            itemIds = ids,
            group = group.takeIf { !it.isEmpty }
        )
        val job = viewModelScope.launch(Dispatchers.IO) {
            if (gen != generation || epoch != writeEpoch) return@launch
            cache.write(account, value)
        }
        track(job)
    }

    // Writing -----------------------------------------------------------------

    /** One tap equips the item. A cosmetic is not destructive, so it asks nothing. */
    fun equip(templateId: String) {
        val kind = openKind() ?: return
        if (_state.value.writeBusy) return
        val row = _state.value.row
        // What was open when Equip was tapped. The user may leave this slot or
        // rows while the write runs, so the result only updates the same screen.
        val slotKey = _state.value.openKey
        val stylesFor = _state.value.stylesFor
        writeEpoch += 1
        _state.value = _state.value.copy(writeBusy = true)
        launchTracked { gen ->
            try {
            val account = withContext(Dispatchers.IO) { access.accountId() }
            if (gen != generation) return@launchTracked
            if (account == null) return@launchTracked
            val name = withContext(Dispatchers.IO) { lockerItemName(templateId) }
            if (gen != generation) return@launchTracked
            speak("Equipping $name now.")
            val token = withContext(Dispatchers.IO) { access.token { gen == generation } }
            if (gen != generation) return@launchTracked
            val bearer = token.bearer ?: return@launchTracked
            try {
                val updated = withContext(Dispatchers.IO) {
                    LockerService(access.api(account, bearer) { gen == generation })
                        .equip(kind, row, templateId, accountHasItems())
                }
                if (gen != generation) return@launchTracked
                group = updated
                val slots = withContext(Dispatchers.IO) { slotLines() }
                if (gen != generation) return@launchTracked
                val current = _state.value
                if (current.openKey == slotKey && current.row == row &&
                    current.stylesFor == stylesFor
                ) {
                    _state.value = current.copy(
                        slots = slots,
                        openEquipped = equippedName(kind, row),
                        rows = lockerRowLabels(kind, group)
                    )
                } else {
                    // The screen moved on. Update the slot list and rebuild only
                    // the screen that is open now, never the old row's labels.
                    _state.value = current.copy(slots = slots)
                    refreshOpenSlot()
                }
                writeCache(account)
                speak("Equipped $name. It is on your character now.")
            } catch (e: LockerException) {
                if (gen != generation) return@launchTracked
                speak(e.speakable)
            } catch (e: Exception) {
                if (gen != generation) return@launchTracked
                SessionLog.add(
                    "Equipping a locker item failed.",
                    e.message ?: e::class.java.simpleName
                )
                speak("Could not equip $name. Check your connection, then try again.")
            }
            } finally {
                if (gen == generation) _state.value = _state.value.copy(writeBusy = false)
            }
        }
    }

    /** One tap on a cosmetic row: say which item it is, then open its styles. */
    fun openItem(templateId: String) {
        openKind() ?: return
        val record = profile?.itemFor(templateId)
        val slotKey = _state.value.openKey
        val row = _state.value.row
        val openToken = ++styleOpenSeq
        launchTracked { gen ->
            val tap = withContext(Dispatchers.IO) { itemTap(templateId, record) }
            if (gen != generation) return@launchTracked
            val current = _state.value
            if (current.openKey != slotKey || current.row != row || openToken != styleOpenSeq) {
                return@launchTracked
            }
            speak(tap.sentence)
            if (tap.openStyles) openStyles(templateId)
        }
    }

    fun openStyles(templateId: String) {
        val kind = openKind() ?: return
        val record = profile?.itemFor(templateId)
        val row = _state.value.row
        val slotKey = _state.value.openKey
        val openToken = ++styleOpenSeq
        val groupNow = group
        launchTracked { gen ->
            val computed = withContext(Dispatchers.IO) {
                val name = lockerItemName(templateId)
                val choices = lockerStyleChoices(record) { channel ->
                    lockerCurrentStyle(groupNow, kind, templateId, row, channel)
                }
                name to choices
            }
            if (gen != generation) return@launchTracked
            val current = _state.value
            if (openToken != styleOpenSeq || current.openKey != slotKey || current.row != row) {
                return@launchTracked
            }
            val name = computed.first
            val choices = computed.second
            if (choices.isEmpty()) {
                speak("Could not open the styles of $name. This item has none.")
                return@launchTracked
            }
            _state.value = _state.value.copy(
                stylesFor = templateId,
                stylesForName = name,
                styles = choices
            )
            // One state change carries both sentences, so TalkBack never loses the
            // "Opening the styles" line before the ready line replaces it.
            speak("Opening the styles of $name. " + stylesReadySentence(name, choices.size))
        }
    }

    fun closeStyles() {
        styleOpenSeq += 1
        _state.value = _state.value.copy(stylesFor = null, stylesForName = "", styles = emptyList())
    }

    /** Pick one style tag. The other channels on the item are kept. */
    fun chooseStyle(channel: String, tag: String) {
        val kind = openKind() ?: return
        val templateId = _state.value.stylesFor ?: return
        if (_state.value.writeBusy) return
        val row = _state.value.row
        val slotKey = _state.value.openKey
        val stylesFor = _state.value.stylesFor
        val kept = lockerKeptVariants(group, kind, templateId, row, channel)
        val variants = kept + LockerVariant(channel, tag)
        writeEpoch += 1
        _state.value = _state.value.copy(writeBusy = true)
        launchTracked { gen ->
            try {
            val account = withContext(Dispatchers.IO) { access.accountId() }
            if (gen != generation) return@launchTracked
            if (account == null) return@launchTracked
            val name = withContext(Dispatchers.IO) { lockerItemName(templateId) }
            if (gen != generation) return@launchTracked
            speak("Changing the style of $name now.")
            val token = withContext(Dispatchers.IO) { access.token { gen == generation } }
            if (gen != generation) return@launchTracked
            val bearer = token.bearer ?: return@launchTracked
            try {
                val updated = withContext(Dispatchers.IO) {
                    LockerService(access.api(account, bearer) { gen == generation })
                        .equipWithStyles(kind, row, templateId, variants, accountHasItems())
                }
                if (gen != generation) return@launchTracked
                group = updated
                val slots = withContext(Dispatchers.IO) { slotLines() }
                if (gen != generation) return@launchTracked
                val record = profile?.itemFor(templateId)
                val rebuiltStyles = withContext(Dispatchers.IO) {
                    val updatedGroup = group
                    lockerStyleChoices(record) { ch ->
                        lockerCurrentStyle(updatedGroup, kind, templateId, row, ch)
                    }
                }
                if (gen != generation) return@launchTracked
                val current = _state.value
                if (current.openKey == slotKey && current.row == row &&
                    current.stylesFor == stylesFor
                ) {
                    _state.value = current.copy(
                        slots = slots,
                        openEquipped = equippedName(kind, row),
                        rows = lockerRowLabels(kind, group),
                        styles = if (rebuiltStyles.isNotEmpty()) rebuiltStyles else {
                            current.styles.map { choice ->
                                choice.copy(
                                    selected = choice.channel == channel && choice.tag == tag
                                )
                            }
                        }
                    )
                } else {
                    // The user left this slot, row or style screen. Keep the
                    // current screen's styles and rebuild its labels only.
                    _state.value = current.copy(slots = slots)
                    refreshOpenSlot()
                }
                writeCache(account)
                speak("Equipped $name with the ${styleWord(tag)} style. It is on your character now.")
            } catch (e: LockerException) {
                if (gen != generation) return@launchTracked
                speak(e.speakable)
            } catch (e: Exception) {
                if (gen != generation) return@launchTracked
                SessionLog.add(
                    "Changing a locker style failed.",
                    e.message ?: e::class.java.simpleName
                )
                speak("Could not change the style of $name. Check your connection, then try again.")
            }
            } finally {
                if (gen == generation) _state.value = _state.value.copy(writeBusy = false)
            }
        }
    }

    private fun currentStyle(kind: LockerSlotKind, templateId: String, channel: String): String? =
        lockerCurrentStyle(group, kind, templateId, _state.value.row, channel)

    /** Put one saved preset's whole slot list back. */
    fun usePreset(index: Int) {
        val preset = presets.getOrNull(index)
        if (preset == null) {
            // A cached preset row has no slot data yet, so say why it did nothing.
            if (_state.value.presets.any { it.index == index }) speak(LockerWords.PRESET_FROM_CACHE)
            return
        }
        if (_state.value.writeBusy) return
        val name = preset.shownNameAt(index)
        writeEpoch += 1
        _state.value = _state.value.copy(writeBusy = true)
        launchTracked { gen ->
            try {
            val account = withContext(Dispatchers.IO) { access.accountId() }
            if (gen != generation) return@launchTracked
            if (account == null) return@launchTracked
            speak("Equipping the preset $name now.")
            val token = withContext(Dispatchers.IO) { access.token { gen == generation } }
            if (gen != generation) return@launchTracked
            val bearer = token.bearer ?: return@launchTracked
            try {
                val updated = withContext(Dispatchers.IO) {
                    LockerService(access.api(account, bearer) { gen == generation })
                        .applyPreset(preset, accountHasItems())
                }
                if (gen != generation) return@launchTracked
                group = updated
                val slots = withContext(Dispatchers.IO) { slotLines() }
                if (gen != generation) return@launchTracked
                _state.value = _state.value.copy(slots = slots)
                val kind = openKind()
                if (kind != null) _state.value = _state.value.copy(
                    openEquipped = equippedName(kind, _state.value.row),
                    rows = lockerRowLabels(kind, group)
                )
                writeCache(account)
                speak("Equipped the preset $name. Every item in it is on your character now.")
            } catch (e: LockerException) {
                if (gen != generation) return@launchTracked
                // Drop a preset only when it is unusable or Epic says it is gone.
                // A network failure or a save that was not kept is temporary, so
                // the preset stays on the list.
                if (presetGone(e)) dropPreset(preset)
                speak(e.speakable)
            } catch (e: Exception) {
                if (gen != generation) return@launchTracked
                SessionLog.add(
                    "Equipping a locker preset failed.",
                    e.message ?: e::class.java.simpleName
                )
                speak("Could not equip the preset $name. Check your connection, then try again.")
            }
            } finally {
                if (gen == generation) _state.value = _state.value.copy(writeBusy = false)
            }
        }
    }

    /** The preset list as it was last read, group by group. */
    fun lastPresetSpeech(): String = presetSpeech(presetGroups)

    /** True when the preset itself is unusable or Epic confirmed it is gone. */
    private fun presetGone(e: LockerException): Boolean =
        e.status == 404 ||
            e.speakable == LockerService.PRESET_EMPTY ||
            e.speakable == LockerService.PRESET_UNKNOWN_TYPE

    /**
     * Take one preset off the list after the service or the code refused it.
     * The spoken groups are rebuilt with the rows, so a refused preset is not said
     * again when the list is asked for.
     */
    private fun dropPreset(preset: LockerPreset) {
        // Find the preset itself, not its old list place: a refresh can reorder rows.
        val index = presets.indexOfFirst { it === preset }
            .let { at -> if (at >= 0) at else presets.indexOfFirst { it == preset } }
        if (index < 0) return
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
        scope = viewModelScope,
        generation = { generation },
        busy = { _state.value.writeBusy },
        setBusy = { busy ->
            if (busy) writeEpoch += 1
            _state.value = _state.value.copy(writeBusy = busy)
        }
    )

    /** Unarchive one item. */
    fun unarchive(templateId: String) = archived.unarchive(templateId)

    /** Unarchive every archived item in one batch call. */
    fun unarchiveAll() = archived.unarchiveAll()

    private companion object {
        /** The name map, copied from the locker module so Android can read it. */
        const val NAME_ASSET = "locker/cosmetic-names.txt"
    }
}
