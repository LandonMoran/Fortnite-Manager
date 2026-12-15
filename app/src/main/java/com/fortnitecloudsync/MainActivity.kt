package com.fortnitecloudsync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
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
import com.fortnitecloudsync.data.OwnedSpritesActions
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.ProgressActions
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.ShellTabs
import com.fortnitecloudsync.data.ShopActions
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.StartFailure
import com.fortnitecloudsync.data.token.SignInProof
import com.fortnitecloudsync.ui.LockerViewModel
import com.fortnitecloudsync.ui.LoginScreen
import com.fortnitecloudsync.ui.MainViewModel
import com.fortnitecloudsync.ui.PassesViewModel
import com.fortnitecloudsync.ui.ProgressViewModel
import com.fortnitecloudsync.ui.SessionCheckScreen
import com.fortnitecloudsync.ui.ShellScreen
import com.fortnitecloudsync.ui.ShopViewModel
import com.fortnitecloudsync.ui.SpritesViewModel
import com.fortnitecloudsync.ui.StartGuard
import com.fortnitecloudsync.ui.WebLoginScreen
import com.fortnitecloudsync.ui.rememberSessionCheck
import com.fortnitecloudsync.service.BackupCleanupWorker
import com.fortnitecloudsync.service.LinkService
import com.fortnitecloudsync.ui.shellActions
import com.fortnitecloudsync.ui.theme.FortniteCloudTheme

class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            LinkService.onNotificationAnswer(granted)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 15 draws edge-to-edge for targetSdk 35. Turn it on for every
        // version, then keep the content inside the system bars below.
        enableEdgeToEdge()

        // The sign-in store is built here, on its own, before anything else can fail.
        // A failed settings copy must never leave it unbuilt: the token screens would
        // then say "Not signed in" while the sign-in itself looked finished.
        runCatching { Session.configure(this) }

        // The settings catalogue reads two JSON files from a folder, so copy them out of the APK's
        // assets once and point the catalogue at the copy. This also sets up the saved session.
        // A failed copy must not close the app: the screens that read the catalogue already say
        // when their data is not there, and the start-up guard can still draw the tab list.
        runCatching { AppBackend.prepare(this) }

        // One daily background job on WorkManager: prune old settings backups.
        // The party link itself stays a foreground service for its 15-second heartbeat.
        runCatching { BackupCleanupWorker.schedule(this) }

        // A crash while the first screen is built comes back once in safe mode,
        // so the app opens and says one line instead of closing without words.
        installStartCrashGuard()
        val safeMode = StartFailure.consumeSafeMode(this)

        val quickSwitch = intent?.action == ACTION_QUICK_SWITCH

        setContent {
            FortniteCloudTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                    ) {
                    // The first screen is built here. A crash in it is caught by the process
                    // handler, and the next launch draws the tab list with one spoken line.
                    StartGuard(safeMode) {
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
                            when (check.proof) {
                                SignInProof.REJECTED -> {
                                    // Epic answered that this sign-in is dead. It is cleared,
                                    // and the sign-in screen says so once.
                                    sessionSentence = check.sentence
                                    viewModel.logout()
                                }
                                SignInProof.UNREACHABLE -> {
                                    // Epic could not be asked. The sign-in is kept, so a
                                    // dropped connection never signs him out. The screen
                                    // says so, and the same check can be asked again.
                                    sessionSentence = check.sentence ?: SignInWords.NOT_CHECKED
                                }
                                SignInProof.WORKING -> {
                                    sessionSentence = null
                                    // Said once, and only when the saved key minted the session.
                                    viewModel.announceSavedKey()
                                }
                                SignInProof.NO_SIGN_IN, null -> Unit
                            }
                        }

                        // The link lives in a foreground service, so the party,
                        // presence and chat link stays up when he moves away from the
                        // app. It starts with a working sign-in and stops on sign-out.
                        LaunchedEffect(state.isAuthenticated) {
                            if (state.isAuthenticated) {
                                LinkService.requestNotifications(this@MainActivity) { permission ->
                                    notificationPermission.launch(permission)
                                }
                                // The sign-in check reads encrypted storage: off the UI thread.
                                LinkService.startOffMain(this@MainActivity)
                                LinkService.askBatteryOptimisation(this@MainActivity)
                            } else {
                                LinkService.stop(this@MainActivity)
                            }
                        }

                        if (showWebLogin && !state.isAuthenticated) {
                            // The sign-in page stays on screen while the code is exchanged, so
                            // the progress and any failure are visible. It goes away by itself
                            // once the state says the account is signed in.
                            WebLoginScreen(
                                onCodeCaptured = { captured -> viewModel.authenticate(captured) },
                                // Leaving is always allowed, and it starts the next try clean.
                                onCancel = {
                                    viewModel.clearSignInError()
                                    runCatching { AppBackend.resetSignIn() }
                                    showWebLogin = false
                                    viewModel.appendLog("Left Epic's sign-in page.")
                                },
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
                                signInError = state.signInError ?: sessionSentence
                            )
                        } else if (!check.working) {
                            // Nothing about the account or the party is shown behind a
                            // token that Epic has not accepted.
                            SessionCheckScreen(
                                sentence = sessionSentence ?: check.sentence,
                                onRetry = check.retry
                            )
                        } else {
                            // The home screen shortcut landed here.
                            LaunchedEffect(quickSwitch, state.isAuthenticated) {
                                if (quickSwitch && !quickSwitchDone) {
                                    quickSwitchDone = true
                                    viewModel.switchUsualMode()
                                }
                            }
                            BackHandler(enabled = state.settingsLoaded || state.settingsPickerOpen) {
                                viewModel.closeSettingsEditor()
                            }
                            ShellScreen(
                                state = state,
                                // The Sprites tab exists only where Sprites exist: the
                                // mode comes from the live party, never from a saved one.
                                playMode = ShellTabs.modeOf(state.partyPlaylist, state.statusLine),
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
                                    openItem = { id -> lockerViewModel.openItem(id) },
                                    tryAgain = { lockerViewModel.tryAgain() },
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
                                    refreshAge = { progressViewModel.refreshAge() },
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
                                    cancelClaim = { passesViewModel.cancelClaim() },
                                    setQuestFilter = { name -> passesViewModel.setQuestFilter(name) },
                                    questSectionOpened = { passesViewModel.questSectionOpened() },
                                    questSectionClosed = { passesViewModel.questSectionClosed() },
                                    questForeground = { passesViewModel.questForeground() },
                                    questBackground = { passesViewModel.questBackground() }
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
        }
    }

    /**
     * The app came back to the front.
     *
     * A link that died while he was in another app is rebuilt here: the party
     * failure is forgotten and the service reads at once, so no stale party is
     * shown as the current one.
     */
    override fun onResume() {
        super.onResume()
        Session.retryParty()
        LinkService.resumeOffMain(this)
    }

    /**
     * The start-up crash guard.
     *
     * If the app throws while it builds or draws its first screen, the handler
     * records that fact, schedules one relaunch a moment later, and then lets the
     * process close as it must. The relaunch reads the flag, clears it and draws
     * the tab list with one spoken line. A crash after the start window is left
     * alone: it is a real fault, not a start failure, and the default handler
     * still reports it to the system.
     *
     * Nothing is sent anywhere. The flag is one boolean in this app's own
     * preferences.
     */
    private fun installStartCrashGuard() {
        if (guardInstalled) return
        guardInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (StartFailure.withinStartWindow() && StartFailure.firstAnswer()) {
                runCatching {
                    StartFailure.markStartCrashed(this)
                    scheduleSafeModeRelaunch()
                }
            }
            previous?.uncaughtException(thread, error)
        }
        // The first screen has had its chance once the first frame is drawn.
        window.decorView.post { StartFailure.startFinished() }
    }

    /** One relaunch through the system alarm, which survives this process. */
    private fun scheduleSafeModeRelaunch() {
        val relaunch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        val pending = PendingIntent.getActivity(
            this,
            SAFE_MODE_REQUEST,
            relaunch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val alarm = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.set(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + SAFE_MODE_DELAY_MS,
            pending
        )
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

        /** How long the guard waits before it opens the safe launch. */
        private const val SAFE_MODE_DELAY_MS = 1_500L

        /** One request code, so the relaunch never stacks. */
        private const val SAFE_MODE_REQUEST = 4201

        /** The process sets one handler, however often the activity is made. */
        private var guardInstalled = false
    }
}
