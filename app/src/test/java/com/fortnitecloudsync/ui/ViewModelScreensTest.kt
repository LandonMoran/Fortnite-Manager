package com.fortnitecloudsync.ui

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.service.PartyLinkSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * One test per screen: the ViewModel starts its state, makes one action, and the
 * test asserts what the screen says or draws.
 *
 * No network call is made: with no saved sign-in every read returns before it
 * sends anything.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ViewModelScreensTest {

    private fun viewModel() =
        MainViewModel(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun home_opens_with_the_status_line_it_draws() {
        val vm = viewModel()
        vm.selectTab(ShellTab.HOME)
        assertEquals(ShellTab.HOME, vm.state.value.shell.tab)
        assertEquals("Mode, not in a party.", vm.state.value.statusLine)
    }

    @Test
    fun quests_opens_on_its_own_tab() {
        val vm = viewModel()
        vm.selectTab(ShellTab.QUESTS)
        assertEquals(ShellTab.QUESTS, vm.state.value.shell.tab)
    }

    @Test
    fun battle_pass_opens_on_its_own_tab() {
        val vm = viewModel()
        vm.selectTab(ShellTab.BATTLE_PASS)
        assertEquals(ShellTab.BATTLE_PASS, vm.state.value.shell.tab)
    }

    @Test
    fun locker_opens_on_its_own_tab() {
        val vm = viewModel()
        vm.selectTab(ShellTab.LOCKER)
        assertEquals(ShellTab.LOCKER, vm.state.value.shell.tab)
    }

    @Test
    fun party_opens_and_invents_no_party() {
        val vm = viewModel()
        vm.selectTab(ShellTab.PARTY)
        assertEquals(ShellTab.PARTY, vm.state.value.shell.tab)
        assertFalse("a party was drawn before a read", vm.state.value.partyLoaded)
        assertNull(vm.state.value.partyFailure)
    }

    @Test
    fun settings_opens_the_app_settings_pane() {
        val vm = viewModel()
        vm.selectTab(ShellTab.SETTINGS)
        vm.openSettingsPane(SettingsPane.APP)
        assertEquals(ShellTab.SETTINGS, vm.state.value.shell.tab)
        assertEquals(SettingsPane.APP, vm.state.value.settingsPane)
    }

    @Test
    fun sprites_opens_on_its_own_tab() {
        val vm = viewModel()
        vm.selectTab(ShellTab.SPRITES)
        assertEquals(ShellTab.SPRITES, vm.state.value.shell.tab)
    }

    @Test
    fun the_shop_opens_from_its_own_row() {
        val vm = viewModel()
        vm.selectTab(ShellTab.SHOP)
        assertEquals(ShellTab.SHOP, vm.state.value.shell.tab)
    }

    @Test
    fun the_party_link_switch_saves_off_and_says_so() {
        val vm = viewModel()
        vm.setPartyLink(false)
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline && vm.state.value.notice != PartyLinkSwitch.OFF) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(vm.state.value.appSettings.partyLinkOn)
        assertEquals(PartyLinkSwitch.OFF, vm.state.value.notice)
        assertTrue(vm.state.value.statusMessages.any { it.endsWith(PartyLinkSwitch.OFF) })
    }
}
