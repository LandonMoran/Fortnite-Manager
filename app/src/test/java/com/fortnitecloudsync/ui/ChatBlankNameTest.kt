package com.fortnitecloudsync.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.partysocial.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val ME = "0123456789abcdef0123456789abcdef"

/**
 * A friend with no name is never blank in what TalkBack says, in invite speech,
 * the chat title, or an incoming chat line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChatBlankNameTest {

    private val noName = Friend("friend-no-name", "", "online")
    private val blankPartyMember = PartyMemberLine("party-no-name", "   ", "member", "")

    @Test
    fun an_invite_to_a_friend_with_no_name_says_friend_with_no_name() {
        val invited = inviteResultLine(noName, 200)
        val already = inviteResultLine(noName, 409)

        assertEquals("You invited $FRIEND_WITHOUT_NAME.", invited)
        assertEquals("An invite to $FRIEND_WITHOUT_NAME was already waiting.", already)
        assertFalse("a blank name was said", invited.contains("  ") || already.contains("  "))
        assertFalse("no account id in the sentence", invited.contains(noName.accountId))
    }

    @Test
    fun the_chat_title_of_a_friend_with_no_name_is_friend_with_no_name() {
        val target = whisperTarget(noName)

        assertEquals(FRIEND_WITHOUT_NAME, target.title)
        assertEquals(noName.accountId, target.friendId)
        assertEquals(null, target.conversationId)
    }

    @Test
    fun an_incoming_message_from_a_blank_name_says_a_player() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext<Application>())
        vm._state.value = AppState(
            friends = listOf(Friend("f1", "", "online"), Friend("f2", "   ", "online")),
            partyMembers = listOf(blankPartyMember)
        )

        val lines = vm.chatLines(
            listOf(
                ChatMessage("m1", "conv", "f1", "hello", conversationType = "dm"),
                ChatMessage("m2", "conv", "f2", "hi", conversationType = "dm"),
                ChatMessage("m3", "conv", blankPartyMember.accountId, "hey", conversationType = "party")
            ),
            ME
        )

        assertTrue(lines.isNotEmpty())
        lines.forEach { line ->
            assertEquals("A player", line.sender)
            assertTrue("a blank sender was stored", line.sender.isNotBlank())
        }
    }
}
