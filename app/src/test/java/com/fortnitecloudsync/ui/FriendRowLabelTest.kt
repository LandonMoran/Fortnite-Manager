package com.fortnitecloudsync.ui

import com.fortnitecloudsync.eosparties.Friend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * The label on one friend row of the Party tab, and the line its tap speaks.
 *
 * He is blind, so the label is the whole row: the name, the status in plain
 * words, then what a tap does. No label is blank, no label carries an id or a
 * hash, and a tap always answers with one line.
 */
class FriendRowLabelTest {

    private val sam = Friend("a1b2c3d4e5f6", "Sam", "online")
    private val kit = Friend("9f8e7d6c5b4a", "Kit", "offline")
    private val away = Friend("001122334455", "Ada", "away")
    private val noStatus = Friend("aabbccddeeff", "Jo")
    private val noName = Friend("deadbeefcafe", "")

    private fun words(text: String): List<String> =
        text.lowercase(Locale.US).split(Regex("[^a-z ]+")).filter { it.isNotBlank() }

    @Test
    fun every_friend_row_label_names_the_friend() {
        listOf(sam, kit, away, noStatus).forEach { friend ->
            val label = friendRowLabel(friend)
            assertTrue("the label must not be blank: $friend", label.isNotBlank())
            assertTrue("the label must name the friend: $label", label.startsWith(friend.displayName))
        }
    }

    @Test
    fun a_row_with_no_display_name_says_friend_with_no_name_not_a_number() {
        val label = friendRowLabel(noName)
        assertTrue(label.startsWith(FRIEND_WITHOUT_NAME))
        assertEquals("Friend with no name", friendName(noName))
        assertFalse("no account id in the label", label.contains(noName.accountId))
        assertFalse("no digits in the label", label.any { it.isDigit() })
        assertEquals(FRIEND_WITHOUT_NAME, friendLine(noName))
    }

    @Test
    fun the_status_is_said_in_plain_words() {
        assertTrue(friendRowLabel(sam).contains("Online."))
        assertTrue(friendRowLabel(kit).contains("Offline."))
        assertTrue(friendRowLabel(away).contains("Away."))
        assertTrue(friendRowLabel(noStatus).contains("The status is not known."))
    }

    @Test
    fun the_label_says_what_a_tap_does() {
        val label = friendRowLabel(sam)
        assertTrue("the tap must be said: $label", label.contains("Choose this to hear Sam again"))
        assertTrue(label.contains("Invite"))
        assertTrue(label.contains("Message"))
    }

    @Test
    fun the_label_holds_no_role_word() {
        val words = words(friendRowLabel(sam))
        listOf("button", "tile", "friendrow").forEach { banned ->
            assertFalse("the label must not say $banned", words.contains(banned))
        }
    }

    @Test
    fun a_tap_on_a_friend_row_speaks_a_result_naming_the_friend() {
        val spoken = friendTapLine(sam)
        assertTrue("the tap must answer", spoken.isNotBlank())
        assertTrue(spoken.startsWith("Sam."))
        assertTrue(spoken.contains("Online."))
        assertTrue(spoken.contains("Invite asks Sam to your party."))
        assertTrue(spoken.contains("Message opens a direct message with Sam."))
        assertTrue("one line, no line break", !spoken.contains("\n"))
        assertFalse("no account id on the tap", spoken.contains(sam.accountId))
    }

    @Test
    fun the_row_still_says_the_name_then_the_presence() {
        assertEquals("Sam, online", friendLine(sam))
        assertEquals("Kit, offline", friendLine(kit))
        assertEquals("Jo", friendLine(noStatus))
    }
}
