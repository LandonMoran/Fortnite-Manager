package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.AthenaProfile
import com.fortnitecloudsync.locker.LockerException
import com.fortnitecloudsync.locker.LockerName
import com.fortnitecloudsync.locker.ProfileItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.fortnitecloudsync.data.SessionLog

/** What one unarchive press does: the ids to send, or the sentence to say instead. */
internal sealed class UnarchivePlan {
    data class Send(val ids: List<String>) : UnarchivePlan()
    data class Refuse(val sentence: String) : UnarchivePlan()
}

/**
 * The plan for one unarchive press.
 *
 * An item the game sent no id for is refused with a true sentence. The old path
 * sent an empty id and then said the item was unarchived.
 */
internal fun unarchivePlan(itemId: String, name: String): UnarchivePlan =
    if (itemId.isBlank()) {
        UnarchivePlan.Refuse("Could not unarchive $name. The game sent no item id for it.")
    } else {
        UnarchivePlan.Send(listOf(itemId))
    }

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
    private val scope: CoroutineScope
) {

    /**
     * Unarchive one item with the batch call, for one id.
     *
     * The profile map is keyed by the item's guid, so the record is found by the
     * template id the screen holds. The old lookup read the map with that template
     * id, which never matched, so the button did nothing and said nothing.
     */
    fun unarchive(templateId: String) {
        val name = LockerName.tidy(templateId)
        val items = profile()
        if (items == null) {
            say("Your items are not read yet, so $name was not unarchived. Open the archived list again.")
            return
        }
        val record = lockerProfileItem(items, templateId)
        if (record == null) {
            say("$name is not in the items I read, so nothing was unarchived. Refresh the locker.")
            return
        }
        // An item with no id cannot be sent: the batch call would take an empty
        // id and report a success that never happened.
        val plan = unarchivePlan(record.itemId, name)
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
        val ids = profile()?.values.orEmpty()
            .filter { it.archived }
            .map { it.itemId }
            .filter { it.isNotBlank() }
        if (ids.isEmpty()) {
            say("No item is archived.")
            return
        }
        val count = ids.size
        say("Unarchiving $count archived items now.")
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
        val chosen = usable.toSet()
        scope.launch {
            val account = withContext(Dispatchers.IO) { access.accountId() }
            if (account == null) {
                say("You are not signed in to Epic, so nothing was unarchived.")
                return@launch
            }
            // access.token() already said the real token failure, so do not add a
            // false "not signed in" line on top of it.
            val bearer = withContext(Dispatchers.IO) { access.token() }
            if (bearer == null) return@launch
            try {
                withContext(Dispatchers.IO) {
                    AthenaProfile(access.connection, { bearer }, account).unarchive(usable)
                }
                setProfile(
                    profile()?.mapValues { (_, item) ->
                        if (item.itemId in chosen) item.copy(archived = false) else item
                    }?.toMutableMap()
                )
                refreshItems()
                done()
            } catch (e: LockerException) {
                say(e.speakable)
            } catch (e: Exception) {
                SessionLog.add(
                    "The unarchive request failed.",
                    e.message ?: e::class.java.simpleName
                )
                say("Could not unarchive. Check your connection, then try again.")
            }
        }
    }
}
