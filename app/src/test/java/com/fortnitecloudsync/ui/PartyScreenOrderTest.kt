package com.fortnitecloudsync.ui

import com.fortnitecloudsync.eosparties.Friends
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Party screen's order, and what it no longer holds.
 *
 * He is blind and reads one thing at a time, so the order of the sections is the
 * order he hears: the friends and the invitations first, the search box under the
 * friends, and the people, the requests and the chat after them. The old island
 * privacy section and the old two-button fill pair are gone: fill is the one
 * switch on Home now.
 *
 * The test reads the real screen files, so it checks what ships.
 */
class PartyScreenOrderTest {

    private val tab: String get() = repoFile("app/src/main/java/com/fortnitecloudsync/ui/PartyTabScreen.kt").readText()
    private val chat: String get() = repoFile("app/src/main/java/com/fortnitecloudsync/ui/PartyChatSections.kt").readText()

    private fun indexOf(text: String, needle: String): Int {
        val at = text.indexOf(needle)
        assertTrue("not found in the screen: $needle", at >= 0)
        return at
    }

    @Test
    fun friends_and_invitations_come_before_the_people_and_the_chat() {
        val friends = indexOf(tab, "partyFriendSection(state, actions)")
        val invites = indexOf(tab, "partyInvitesSection(state, actions)")
        val members = indexOf(tab, "partyMembersSection(state, actions")
        val requests = indexOf(tab, "partyJoinRequestsSection(state, actions)")
        val chat = indexOf(tab, "partyChatSection(state, actions)")

        assertTrue("the friends must be first", friends < invites)
        assertTrue("the invitations must come before the players", invites < members)
        assertTrue("the invitations must come before the join requests", invites < requests)
        assertTrue("the friends must come before the chat", friends < chat)
        assertTrue("the chat is last", chat > requests)
    }

    @Test
    fun the_search_box_sits_under_the_friend_rows() {
        val rows = indexOf(chat, "items(state.friendResults")
        val box = indexOf(chat, "Search your friends")
        assertTrue("the search box must be under the list: $rows < $box", rows < box)
    }

    @Test
    fun the_old_island_privacy_section_is_gone() {
        assertFalse(tab.contains("\"Creative island privacy\""))
        assertFalse(tab.contains("\"Island private\""))
        assertFalse(tab.contains("\"Island public\""))
        assertFalse(tab.contains("actions.islandPrivate("))
    }

    @Test
    fun the_old_fill_pair_is_gone_and_fill_has_one_switch_on_home() {
        assertFalse(tab.contains("\"Fill your squad\""))
        assertFalse(tab.contains("\"Fill on\""))
        assertFalse(tab.contains("\"No fill\""))
        assertFalse(tab.contains("actions.fill("))
    }

    @Test
    fun a_list_that_was_not_read_never_says_none() {
        assertEquals("Friends, none", friendsHeading(0, busy = false, loaded = true))
        assertEquals("Friends. Not read yet.", friendsHeading(0, busy = false, loaded = false))
        assertEquals("Friends. Reading your friends.", friendsHeading(0, busy = true, loaded = false))
        // A failed read leaves the list unloaded, so the count is never invented.
        assertFalse(friendsHeading(0, busy = false, loaded = false).contains("none"))
    }

    @Test
    fun a_failed_friends_read_says_it_failed_and_tries_again() {
        assertEquals("The friends list did not load. It will try again.", Friends.READ_FAILED)
        assertTrue(
            "the failure must be one full sentence",
            Friends.READ_FAILED.endsWith(".") && !Friends.READ_FAILED.contains("HTTP")
        )
    }

    private fun repoFile(path: String): File {
        var folder: File? = File(System.getProperty("user.dir"))
        var steps = 0
        while (folder != null && steps < 5) {
            val direct = File(folder, path)
            if (direct.isFile) return direct
            folder = folder.parentFile
            steps += 1
        }
        return File(path)
    }
}
