package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.AthenaProfile
import com.fortnitecloudsync.locker.LockerException
import com.fortnitecloudsync.locker.LockerName
import com.fortnitecloudsync.locker.ProfileItem
import com.fortnitecloudsync.locker.itemFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        val record = items.itemFor(templateId)
        if (record == null) {
            say("$name is not in the items I read, so nothing was unarchived. Refresh the locker.")
            return
        }
        unarchiveIds(
            listOf(record.itemId),
            if (record.itemId.isBlank()) "Could not unarchive $name. The game sent no item id." else null
        ) {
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
        unarchiveIds(ids, null) {
            say(lockerUnarchivedSentence(count))
        }
    }

    private fun unarchiveIds(ids: List<String>, refusal: String?, done: () -> Unit) {
        val account = access.accountId()
        if (account == null) {
            say("You are not signed in to Epic, so nothing was unarchived.")
            return
        }
        if (ids.isEmpty()) {
            refusal?.let { say(it) }
            return
        }
        val chosen = ids.toSet()
        scope.launch {
            val bearer = withContext(Dispatchers.IO) { access.token() }
            if (bearer == null) {
                say("You are not signed in to Epic, so nothing was unarchived.")
                return@launch
            }
            try {
                withContext(Dispatchers.IO) {
                    AthenaProfile(access.connection, { bearer }, account).unarchive(ids)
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
                say("Could not unarchive. Check your connection, then try again.")
            }
        }
    }
}
