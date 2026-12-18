package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.AthenaProfile
import com.fortnitecloudsync.locker.LockerException
import com.fortnitecloudsync.locker.LockerName
import com.fortnitecloudsync.locker.ProfileItem
import com.fortnitecloudsync.locker.itemsFor
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What one unarchive press does: the ids to send, or the sentence to say instead. */
internal sealed class UnarchivePlan {
    data class Send(val ids: List<String>) : UnarchivePlan()
    data class Refuse(val sentence: String) : UnarchivePlan()
}

/** The line said when a batch unarchive starts, singular for one item. */
internal fun lockerUnarchivingSentence(count: Int): String {
    val items = if (count == 1) "1 archived item" else "$count archived items"
    return "Unarchiving $items now."
}

/**
 * The plan for one unarchive press.
 *
 * An item the game sent no id for is refused with a true sentence. The old path
 * sent an empty id and then said the item was unarchived.
 */
internal fun unarchivePlan(itemId: String, name: String): UnarchivePlan =
    unarchivePlan(listOf(itemId), name)

/** The plan for one press that may carry every archived guid of a template id. */
internal fun unarchivePlan(itemIds: List<String>, name: String): UnarchivePlan {
    val usable = itemIds.filter { it.isNotBlank() }
    return if (usable.isEmpty()) {
        UnarchivePlan.Refuse("Could not unarchive $name. The game sent no item id for it.")
    } else {
        UnarchivePlan.Send(usable)
    }
}

/** Every archived profile guid for one template id, so one press clears each copy. */
internal fun archivedIdsFor(profile: Map<String, ProfileItem>?, templateId: String): List<String> =
    profile?.itemsFor(templateId).orEmpty()
        .filter { it.archived }
        .map { it.itemId }
        .filter { it.isNotBlank() }
        .distinct()

/**
 * The archived part of the Locker tab: unarchive one item, or every archived
 * item, with the profile's own batch call.
 *
 * It keeps no state of its own. The ViewModel hands in the profile, the item
 * list refresh and the sentence it wants said, so the calls and the words are
 * the ones the tab had before.
 */
internal class LockerArchived(
    private val access: LockerAccess,
    private val profile: () -> MutableMap<String, ProfileItem>?,
    private val setProfile: (MutableMap<String, ProfileItem>?) -> Unit,
    private val refreshItems: () -> Unit,
    private val say: (String) -> Unit,
    private val scope: CoroutineScope,
    private val generation: () -> Long = { 0L },
    /** Shared with the other locker writes, so two writes never run at once. */
    private val busy: () -> Boolean = { false },
    private val setBusy: (Boolean) -> Unit = {}
) {

    private val jobs = mutableListOf<Job>()

    private fun launchTracked(block: suspend () -> Unit) {
        val job = scope.launch { block() }
        synchronized(jobs) { jobs += job }
        job.invokeOnCompletion { synchronized(jobs) { jobs.remove(job) } }
    }

    /** Sign-out or account change: cancel every unarchive that is in flight. */
    fun reset() {
        synchronized(jobs) {
            jobs.forEach { it.cancel() }
            jobs.clear()
        }
    }

    /**
     * Unarchive one item with the batch call, for one id.
     *
     * The profile map is keyed by the item's guid, so the record is found by the
     * template id the screen holds. The old lookup read the map with that template
     * id, which never matched, so the button did nothing and said nothing.
     */
    fun unarchive(templateId: String) {
        if (busy()) return
        val name = LockerName.tidy(templateId)
        val items = profile()
        if (items == null) {
            say("Your items are not read yet, so $name was not unarchived. Open the archived list again.")
            return
        }
        if (items.itemsFor(templateId).isEmpty()) {
            say("$name is not in the items I read, so nothing was unarchived. Refresh the locker.")
            return
        }
        // Send every archived guid for this template id: one row can stand for
        // several profile records, and all of them must be unarchived together.
        val ids = archivedIdsFor(items, templateId)
        if (ids.isEmpty()) {
            say("$name is not archived, so nothing was unarchived.")
            return
        }
        // An item with no id cannot be sent: the batch call would take an empty
        // id and report a success that never happened.
        val plan = unarchivePlan(ids, name)
        if (plan is UnarchivePlan.Refuse) {
            say(plan.sentence)
            return
        }
        // One line when it starts, one when it ends.
        say("Unarchiving $name now.")
        unarchiveIds((plan as UnarchivePlan.Send).ids, null) {
            say("$name is unarchived. It can be equipped again.")
        }
    }

    /** Unarchive every archived item in one batch call. */
    fun unarchiveAll() {
        if (busy()) return
        val ids = profile()?.values.orEmpty()
            .filter { it.archived }
            .map { it.itemId }
            .filter { it.isNotBlank() }
        if (ids.isEmpty()) {
            say("No item is archived.")
            return
        }
        val count = ids.size
        say(lockerUnarchivingSentence(count))
        unarchiveIds(ids, null) {
            say(lockerUnarchivedSentence(count))
        }
    }

    private fun unarchiveIds(ids: List<String>, refusal: String?, done: () -> Unit) {
        // A blank id is never sent, whatever route it came by.
        val usable = ids.filter { it.isNotBlank() }
        if (usable.isEmpty()) {
            refusal?.let { say(it) }
            return
        }
        if (busy()) return
        setBusy(true)
        val chosen = usable.toSet()
        val gen = generation()
        launchTracked {
            try {
                val account = withContext(Dispatchers.IO) { access.accountId() }
                if (gen != generation()) return@launchTracked
                if (account == null) {
                    say("You are not signed in to Epic, so nothing was unarchived.")
                    return@launchTracked
                }
                // access.token() already said the real token failure, so do not add a
                // false "not signed in" line on top of it.
                val token = withContext(Dispatchers.IO) { access.token { gen == generation() } }
                if (gen != generation()) return@launchTracked
                val bearer = token.bearer ?: return@launchTracked
                try {
                    withContext(Dispatchers.IO) {
                        try {
                            AthenaProfile(access.connection, { bearer }, account).unarchive(usable)
                        } catch (e: LockerException) {
                            if (e.status != 401) throw e
                            val renewed = access.renew(Session.freshEpicToken(), account) {
                                gen == generation()
                            } ?: throw e
                            AthenaProfile(access.connection, { renewed }, account).unarchive(usable)
                        }
                    }
                    if (gen != generation()) return@launchTracked
                    setProfile(
                        profile()?.mapValues { (_, item) ->
                            if (item.itemId in chosen) item.copy(archived = false) else item
                        }?.toMutableMap()
                    )
                    refreshItems()
                    done()
                } catch (e: LockerException) {
                    if (gen != generation()) return@launchTracked
                    say(e.speakable)
                } catch (e: Exception) {
                    if (gen != generation()) return@launchTracked
                    SessionLog.add(
                        "The unarchive request failed.",
                        e.message ?: e::class.java.simpleName
                    )
                    say("Could not unarchive. Check your connection, then try again.")
                }
            } finally {
                if (gen == generation()) setBusy(false)
            }
        }
    }
}
