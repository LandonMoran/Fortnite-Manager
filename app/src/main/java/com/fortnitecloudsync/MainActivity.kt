package com.fortnitecloudsync

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fortnitecloudsync.data.AppBackend
import com.fortnitecloudsync.data.LockerActions
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.ProgressActions
import com.fortnitecloudsync.data.ShopActions
import com.fortnitecloudsync.data.OwnedSpritesActions
import com.fortnitecloudsync.data.token.SignInProof
import com.fortnitecloudsync.ui.LockerViewModel
import com.fortnitecloudsync.ui.LoginScreen
import com.fortnitecloudsync.ui.MainViewModel
import com.fortnitecloudsync.ui.PassesViewModel
import com.fortnitecloudsync.ui.ProgressViewModel
import com.fortnitecloudsync.ui.SessionCheckScreen
import com.fortnitecloudsync.ui.ShellScreen
import com.fortnitecloudsync.ui.shellActions
import com.fortnitecloudsync.ui.ShopViewModel
import com.fortnitecloudsync.ui.SpritesViewModel
import com.fortnitecloudsync.ui.WebLoginScreen
import com.fortnitecloudsync.ui.rememberSessionCheck
import com.fortnitecloudsync.ui.theme.FortniteCloudTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // The settings catalogue reads two JSON files from a folder, so copy them out of the APK's
        // assets once and point the catalogue at the copy. This also sets up the saved session.
        AppBackend.prepare(this)

        val quickSwitch = intent?.action == ACTION_QUICK_SWITCH

        setContent {
            FortniteCloudTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val viewModel: MainViewModel = viewModel()
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    val lockerViewModel: LockerViewModel = viewModel()
                    val lockerState by lockerViewModel.state.collectAsStateWithLifecycle()
                    val shopViewModel: ShopViewModel = viewModel()
                    val shopState by shopViewModel.state.collectAsStateWithLifecycle()
                    val progressViewModel: ProgressViewModel = viewModel()
                    val progressState by progressViewModel.state.collectAsStateWithLifecycle()
                    val passesViewModel: PassesViewModel = viewModel()
                    val passesState by passesViewModel.state.collectAsStateWithLifecycle()
                    val spritesViewModel: SpritesViewModel = viewModel()
                    val spritesState by spritesViewModel.state.collectAsStateWithLifecycle()
                    var showWebLogin by remember { mutableStateOf(false) }
                    var quickSwitchDone by remember { mutableStateOf(false) }

                    // The saved sign-in is proved before any signed-in screen opens.
                    // A saved token that Epic rejects is cleared, and the one
                    // sentence that says what to do is kept for the sign-in screen.
                    val check = rememberSessionCheck(state.isAuthenticated)
                    var sessionSentence by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(check.proof) {
                        val proof = check.proof
                        if (proof == SignInProof.REJECTED || proof == SignInProof.UNREACHABLE) {
                            sessionSentence = check.sentence
                            viewModel.logout()
                        }
                        if (proof == SignInProof.WORKING) {
                            sessionSentence = null
                            // Said once, and only when the saved key minted the session.
                            viewModel.announceSavedKey()
                        }
                    }

                    if (showWebLogin && !state.isAuthenticated) {
                        // The sign-in page stays on screen while the code is exchanged, so
                        // the progress and any failure are visible. It goes away by itself
                        // once the state says the account is signed in.
                        WebLoginScreen(
                            onCodeCaptured = { captured -> viewModel.authenticate(captured) },
                            onCancel = { showWebLogin = false },
                            onLog = { msg -> viewModel.appendLog(msg) },
                            signInError = state.signInError,
                            onRetry = { viewModel.clearSignInError() }
                        )
                    } else if (!state.isAuthenticated) {
                        LoginScreen(
                            onSignIn = {
                                viewModel.appendLog("Opening Epic's sign-in page inside the app.")
                                showWebLogin = true
                            },
                            isLoading = state.isLoading,
                            statusMessages = state.statusMessages,
                            signInError = state.signInError ?: sessionSentence
                        )
                    } else if (!check.working) {
                        // Nothing about the account or the party is shown behind a
                        // token that Epic has not accepted.
                        SessionCheckScreen(sentence = check.sentence)
                    } else {
                        // The home screen shortcut landed here.
                        LaunchedEffect(quickSwitch, state.isAuthenticated) {
                            if (quickSwitch && !quickSwitchDone) {
                                quickSwitchDone = true
                                viewModel.switchUsualMode()
                            }
                        }
                        BackHandler(enabled = state.settingsLoaded) {
                            viewModel.closeSettingsEditor()
                        }
                        ShellScreen(
                            state = state,
                            actions = shellActions(viewModel, this@MainActivity) {
                                addHomeScreenShortcut()
                            },
                            locker = lockerState,
                            lockerActions = LockerActions(
                                load = { lockerViewModel.load() },
                                refresh = { lockerViewModel.refresh() },
                                openSlot = { key -> lockerViewModel.openSlot(key) },
                                closeSlot = { lockerViewModel.closeSlot() },
                                pickRow = { row -> lockerViewModel.pickRow(row) },
                                query = { text -> lockerViewModel.query(text) },
                                equip = { id -> lockerViewModel.equip(id) },
                                openStyles = { id -> lockerViewModel.openStyles(id) },
                                chooseStyle = { channel, tag -> lockerViewModel.chooseStyle(channel, tag) },
                                closeStyles = { lockerViewModel.closeStyles() },
                                usePreset = { index -> lockerViewModel.usePreset(index) },
                                unarchive = { id -> lockerViewModel.unarchive(id) },
                                unarchiveAll = { lockerViewModel.unarchiveAll() }
                            ),
                            shop = shopState,
                            shopActions = ShopActions(
                                load = { shopViewModel.load() },
                                refresh = { shopViewModel.refresh() },
                                part = { part -> shopViewModel.part(part) },
                                query = { text -> shopViewModel.query(text) },
                                open = { id -> shopViewModel.open(id) },
                                close = { shopViewModel.close() },
                                buy = { shopViewModel.buy() },
                                confirmBuy = { shopViewModel.confirmBuy() },
                                cancelBuy = { shopViewModel.cancelBuy() },
                                askRefund = { id -> shopViewModel.askRefund(id) },
                                confirmRefund = { shopViewModel.confirmRefund() },
                                cancelRefund = { shopViewModel.cancelRefund() }
                            ),
                            progress = progressState,
                            progressActions = ProgressActions(
                                load = { progressViewModel.load() },
                                refresh = { progressViewModel.refresh() },
                                questText = { id -> progressViewModel.questText(id) },
                                openQuest = { id -> progressViewModel.openQuest(id) }
                            ),
                            passes = passesState,
                            passesActions = PassesActions(
                                load = { passesViewModel.load() },
                                refresh = { passesViewModel.refresh() },
                                choose = { modeId -> passesViewModel.choose(modeId) },
                                openReward = { id -> passesViewModel.openReward(id) },
                                askClaim = { id -> passesViewModel.askClaim(id) },
                                confirmClaim = { passesViewModel.confirmClaim() },
                                cancelClaim = { passesViewModel.cancelClaim() }
                            ),
                            sprites = spritesState,
                            spritesActions = OwnedSpritesActions(
                                load = { spritesViewModel.load() },
                                refresh = { spritesViewModel.refresh() }
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * A pinned shortcut on the home screen. One tap switches his usual mode, and
     * its name is spoken with the status line the app last stored.
     */
    private fun addHomeScreenShortcut() {
        val shortcut = ShortcutInfoCompat.Builder(this, "usual-mode")
            .setShortLabel(getString(R.string.shortcut_usual_mode_short))
            .setLongLabel(getString(R.string.shortcut_usual_mode_long))
            .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(
                Intent(this, MainActivity::class.java).setAction(ACTION_QUICK_SWITCH)
            )
            .build()
        runCatching { ShortcutManagerCompat.requestPinShortcut(this, shortcut, null) }
    }

    companion object {
        /** The shortcut uses this action. */
        const val ACTION_QUICK_SWITCH = "com.fortnitecloudsync.action.SWITCH_USUAL_MODE"
    }
}
