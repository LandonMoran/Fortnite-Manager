package com.fortnitecloudsync.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.data.LockerUiState
import com.fortnitecloudsync.data.OwnedSpriteGroupLine
import com.fortnitecloudsync.data.OwnedSpriteLine
import com.fortnitecloudsync.data.OwnedSpritesUiState
import com.fortnitecloudsync.data.PassChoiceLine
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.ProgressUiState
import com.fortnitecloudsync.data.QuestLine
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.data.ShopLine
import com.fortnitecloudsync.data.ShopUiState
import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyInvite
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyState
import com.fortnitecloudsync.eosparties.PartyTransport
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.partysocial.ChatApi
import com.fortnitecloudsync.partysocial.ChatKey
import com.fortnitecloudsync.partysocial.EpicChat
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * A sign-out and a different account must leave no old rows behind: logout
 * clears the party, invite and chat caches, and every tab view model clears
 * its loaded state.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AccountResetTest {

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    private fun emptyTransport() = object : PartyTransport {
        override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> setState(viewModel: T, fieldName: String, state: Any) {
        val field = viewModel.javaClass.getDeclaredField(fieldName)
        field.isAccessible = true
        (field.get(viewModel) as MutableStateFlow<Any>).value = state
    }

    @Test
    fun logout_clears_party_invite_and_chat_cache_fields() {
        val viewModel = MainViewModel(app)
        viewModel.partyState = PartyState(
            party = PartyInfo(
                id = "party-1",
                leaderId = "me",
                memberIds = listOf("me"),
                chatConversationId = "chat-1",
                members = emptyList()
            ),
            invites = listOf(PartyInvite("party-1", "friend", "Friend")),
            joinRequests = emptyList()
        )
        viewModel.invitePermission = InvitePermission.LEADER
        viewModel.lastMembers = mapOf("me" to "Player")
        viewModel.partyReadOnce = true
        val api = ChatApi(
            transport = UrlConnectionTransport(),
            accessToken = { null }
        )
        val keys = ChatKey(
            transport = UrlConnectionTransport(),
            epicAccessToken = { null },
            accountId = "me",
            store = viewModel.chatStore
        )
        viewModel.chatApi = api
        viewModel.chatKeys = keys
        viewModel.chat = EpicChat(api, keys, "me")

        viewModel.logout()

        assertEquals(PartyState.NONE, viewModel.partyState)
        assertNull("the old invite permission stayed", viewModel.invitePermission)
        assertNull("the old chat api stayed", viewModel.chatApi)
        assertNull("the old chat key stayed", viewModel.chatKeys)
        assertNull("the old chat stayed", viewModel.chat)
        assertTrue("the old member names stayed", viewModel.lastMembers.isEmpty())
        assertFalse("the party read flag stayed", viewModel.partyReadOnce)
        assertFalse("logout must land on the sign-in screen", viewModel.state.value.isAuthenticated)
        assertEquals("", viewModel.state.value.accountId)
        assertTrue("the old party members stayed on screen", viewModel.state.value.partyMembers.isEmpty())
        assertTrue("the old chat messages stayed on screen", viewModel.state.value.chatMessages.isEmpty())
    }

    @Test
    fun logout_clears_the_old_session_log_and_keeps_only_the_sign_out_lines() {
        val viewModel = MainViewModel(app)
        SessionLog.add("Old account secret detail.")

        viewModel.logout()

        val lines = SessionLog.all()
        assertTrue("the old account log survived sign-out", lines.none { it.contains("Old account secret detail.") })
        assertTrue("the sign-out line is missing", lines.any { it.contains("Signed out.") })
    }

    @Test
    fun party_extras_reset_clears_the_old_friend_list_and_failed_read_flags() {
        val extras = PartyExtrasViewModel(app)
        setState(
            extras,
            "_state",
            PartyExtrasState(
                query = "old friend",
                loaded = true,
                failed = false,
                searched = true,
                notice = "An old sentence."
            )
        )

        extras.reset()

        assertEquals("", extras.state.value.query)
        assertFalse("the old loaded flag stayed", extras.state.value.loaded)
        assertFalse("the old searched flag stayed", extras.state.value.searched)
        assertEquals("", extras.state.value.notice)
    }

    @Test
    fun every_tab_view_model_reset_clears_its_loaded_rows() {
        val locker = LockerViewModel(app)
        setState(
            locker,
            "_state",
            LockerUiState(
                loaded = true,
                slots = listOf(LockerSlotLine("skin", "Skin", "Peely")),
                itemsCount = 3
            )
        )
        locker.reset()
        assertFalse("the locker kept loaded state", locker.state.value.loaded)
        assertTrue("the locker kept old slots", locker.state.value.slots.isEmpty())
        assertEquals(0, locker.state.value.itemsCount)

        val progress = ProgressViewModel(app)
        setState(
            progress,
            "_state",
            ProgressUiState(
                loaded = true,
                levelText = "Level 12",
                quests = listOf(QuestLine("q", "Quest", "1/2", false, "", ""))
            )
        )
        progress.reset()
        assertFalse("progress kept loaded state", progress.state.value.loaded)
        assertTrue("progress kept old quests", progress.state.value.quests.isEmpty())
        assertEquals("", progress.state.value.levelText)

        val passes = PassesViewModel(app, emptyTransport())
        setState(
            passes,
            "_state",
            PassesUiState(
                loaded = true,
                passName = "Battle Pass",
                passChoices = listOf(PassChoiceLine("br", "Battle Pass", true))
            )
        )
        passes.reset()
        assertFalse("passes kept loaded state", passes.state.value.loaded)
        assertTrue("passes kept old choices", passes.state.value.passChoices.isEmpty())
        assertEquals("", passes.state.value.passName)

        val shop = ShopViewModel(app)
        setState(
            shop,
            "_state",
            ShopUiState(
                loaded = true,
                daily = listOf(ShopLine("offer-1", "Peely", "1,200 V-Bucks", 1200, false))
            )
        )
        shop.reset()
        assertFalse("shop kept loaded state", shop.state.value.loaded)
        assertTrue("shop kept old daily rows", shop.state.value.daily.isEmpty())
        assertTrue("shop kept old visible rows", shop.state.value.lines.isEmpty())

        val sprites = SpritesViewModel(app)
        setState(
            sprites,
            "_state",
            OwnedSpritesUiState(
                loaded = true,
                groups = listOf(
                    OwnedSpriteGroupLine("Chapter 1", listOf(OwnedSpriteLine("fire", "Fire Sprite.")))
                ),
                totalCount = 1
            )
        )
        sprites.reset()
        assertFalse("sprites kept loaded state", sprites.state.value.loaded)
        assertTrue("sprites kept old groups", sprites.state.value.groups.isEmpty())
        assertEquals(0, sprites.state.value.totalCount)
    }

    @Test
    fun main_activity_resets_the_tab_view_models_on_auth_or_account_change() {
        val activity = source("MainActivity.kt")
        assertTrue(
            "the reset must follow both authentication and the account id",
            activity.contains("LaunchedEffect(state.isAuthenticated, state.accountId)")
        )
        for (name in listOf(
            "lockerViewModel",
            "shopViewModel",
            "progressViewModel",
            "passesViewModel",
            "spritesViewModel",
            "partyExtrasViewModel"
        )) {
            assertTrue("$name is not reset on an account change", activity.contains("$name.reset()"))
        }
    }
}
