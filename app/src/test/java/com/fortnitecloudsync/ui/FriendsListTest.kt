package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.eosparties.Friends
import com.fortnitecloudsync.ui.friendLine
import com.fortnitecloudsync.ui.friendsHeading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The friends list on the phone: the filter, the heading and the row. */
class FriendsListTest {

    private val sam = Friend("a", "Sam", "online")
    private val kit = Friend("c", "Kit")

    @Test
    fun the_failure_line_is_plain_and_says_it_will_try_again() {
        assertEquals(
            "The friends list did not load. It will try again.",
            Friends.READ_FAILED
        )
    }

    @Test
    fun a_blank_query_keeps_every_friend_in_name_order() {
        val all = listOf(sam, kit)
        assertEquals("Kit comes first by name", listOf(kit, sam), FriendFilter.of(all, ""))
    }

    @Test
    fun the_query_shortens_the_list_already_read() {
        val all = listOf(kit, sam)
        assertEquals(listOf(sam), FriendFilter.of(all, "sa"))
        assertTrue(FriendFilter.of(all, "zz").isEmpty())
    }

    @Test
    fun the_row_says_the_name_then_presence_when_it_is_known() {
        assertEquals("Sam, online", friendLine(sam))
        assertEquals("Kit", friendLine(kit))
    }

    @Test
    fun the_heading_counts_the_real_list() {
        assertEquals("Friends, 2 friends", friendsHeading(2, false, true))
        assertEquals("Friends, 1 friend", friendsHeading(1, false, true))
        assertEquals("Friends, none", friendsHeading(0, false, true))
        assertEquals("Friends. Reading your friends.", friendsHeading(0, true, false))
        assertEquals("Friends. Not read yet.", friendsHeading(0, false, false))
    }
}
