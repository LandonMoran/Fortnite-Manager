package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Friend
import java.util.Locale

/**
 * The friends list, filtered by the words he types.
 *
 * The list is read once, on the Epic `eg1` token. The field only shortens what
 * is already held, so no keystroke sends a request, and an empty answer while
 * the list is still loading is never drawn as "no friend".
 */
object FriendFilter {

    /** The friends whose name holds [query], in name order. A blank query keeps all. */
    fun of(all: List<Friend>, query: String): List<Friend> {
        val wanted = query.trim()
        val kept = if (wanted.isEmpty()) {
            all
        } else {
            all.filter { it.displayName.contains(wanted, ignoreCase = true) }
        }
        return kept.sortedBy { it.displayName.lowercase(Locale.US) }
    }
}
