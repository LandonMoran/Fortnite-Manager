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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fortnitecloudsync.data.AppBackend
import com.fortnitecloudsync.data.CrashTrace
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
import com.fortnitecloudsync.data.LockerActions
import com.fortnitecloudsync.data.ModeNameCache
import com.fortnitecloudsync.data.ModeNames
import com.fortnitecloudsync.data.OwnedSpritesActions
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PlayMode
import com.fortnitecloudsync.data.PresenceController
import com.fortnitecloudsync.data.ProgressActions
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.data.SettingsDataStore
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.ShellTabs
import com.fortnitecloudsync.data.ShopActions
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.StartFailure
import com.fortnitecloudsync.data.token.SignInProof
import com.fortnitecloudsync.ui.CountdownAnnouncer
import com.fortnitecloudsync.ui.LockerViewModel
import com.fortnitecloudsync.ui.LoginScreen
import com.fortnitecloudsync.ui.MainViewModel
import com.fortnitecloudsync.ui.PartyExtrasViewModel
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/** True only for the app's shortcut action with the matching per-install token. */
internal fun quickSwitchTokenMatches(action: String?, supplied: String?, expected: String?): Boolean {
    if (action != MainActivity.ACTION_QUICK_SWITCH) return false
    if (supplied == null || expected.isNullOrBlank()) return false
    return MessageDigest.isEqual(
        expected.toByteArray(Charsets.UTF_8),
        supplied.toByteArray(Charsets.UTF_8)
    )
}

class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            LinkService.onNotificationAnswer(granted)
        }

    /** Each home-screen shortcut tap asks for one switch. It survives recreation. */
    private var quickSwitchRequest by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Install the guard first, so a failure anywhere in the start window is
        // recorded and can open the safe launch.
        installStartCrashGuard()
        // Android 15 draws edge-to-edge for targetSdk 35. Turn it on for every
        // version, then keep the content inside the system bars below.
        enableEdgeToEdge()

        // A shortcut tap on a new Activity counts once. A recreated Activity
        // restores the count it saved, so rotation never switches twice.
        quickSwitchRequest = savedInstanceState?.getInt(KEY_QUICK_SWITCH_REQUEST, 0) ?: 0
        if (savedInstanceState == null && isQuickSwitch(intent)) {
            quickSwitchRequest += 1
        }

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
                        var ready by remember { mutableStateOf(false) }
                        var safeMode by remember { mutableStateOf(false) }

                        // All start-up disk, asset, DataStore and WorkManager work
                        // runs off the main thread. The cache is loaded before the
                        // first screen is built, so every screen sees the saved values
                        // without waiting on the UI thread.
                        LaunchedEffect(Unit) {
                            val prepared = withContext(Dispatchers.IO) {
                                prepareStartup(applicationContext)
                            }
                            // Rotation recreates the Activity after the one-shot marker was
                            // consumed. Keep the safe launch for this whole process.
                            val safe = safeModeLaunch || prepared
                            safeModeLaunch = safe
                            safeMode = safe
                            ready = true
                        }
                        LaunchedEffect(ready) {
                            if (ready) {
                                withFrameNanos { }
                                StartFailure.startFinished()
                            }
                        }

                        if (!ready) return@Box

                        // The first screen is built here. A crash in it is caught by the
                        // process handler, and the next launch draws the tab list with one
                        // spoken line.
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
                        val partyExtrasViewModel: PartyExtrasViewModel = viewModel()
                        // The tab view models are activity-scoped. A sign-out or a
                        // different account clears every one of them, so no tab can
                        // show the last account's rows. The last account key is saved
                        // across rotation, so a rotation never clears loaded tabs or
                        // forgets the countdown that was just said.
                        val accountKey = if (state.isAuthenticated) {
                            "account:" + state.accountId.orEmpty()
                        } else {
                            "none"
                        }
                        var lastAccountKey by rememberSaveable { mutableStateOf(accountKey) }
                        LaunchedEffect(state.isAuthenticated, state.accountId) {
                            if (lastAccountKey != accountKey) {
                                lastAccountKey = accountKey
                                CountdownAnnouncer.reset()
                                if (accountKey == "none") {
                                    PresenceController.reset()
                                } else {
                                    PresenceController.signedIn()
                                }
                                lockerViewModel.reset()
                                shopViewModel.reset()
                                progressViewModel.reset()
                                passesViewModel.reset()
                                spritesViewModel.reset()
                                partyExtrasViewModel.reset()
                            }
                        }
                        var showWebLogin by rememberSaveable { mutableStateOf(false) }
                        var quickSwitchHandled by rememberSaveable { mutableStateOf(0) }
                        // A successful sign-in leaves the browser screen behind, so a
                        // later sign-out lands on the login screen and shows its message.
                        LaunchedEffect(state.isAuthenticated) {
                            if (state.isAuthenticated) showWebLogin = false
                        }

                        // The saved sign-in is proved before any signed-in screen opens.
                        // A saved token that Epic rejects is cleared, and the one
                        // sentence that says what to do is kept for the sign-in screen.
                        val check = rememberSessionCheck(state.isAuthenticated, state.sessionProof)
                        var sessionSentence by rememberSaveable { mutableStateOf<String?>(null) }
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
                                SignInProof.NO_SIGN_IN -> {
                                    // The store never opened: keep its real sentence for
                                    // the login screen instead of hiding it behind "not signed in".
                                    // A rejected saved sign-in sets its sentence first; a null
                                    // check sentence must not wipe it.
                                    sessionSentence = check.sentence ?: sessionSentence
                                }
                                null -> Unit
                            }
                        }

                        // The link lives in a foreground service, so the party,
                        // presence and chat link stays up when he moves away from the
                        // app. It starts with a working sign-in and stops on sign-out.
                        val settledSignedOut = !state.isAuthenticated && !state.signingOut &&
                            check.proof == SignInProof.NO_SIGN_IN
                        LaunchedEffect(
                            state.isAuthenticated,
                            state.appSettings.partyLinkOn,
                            settledSignedOut
                        ) {
                            when {
                                state.isAuthenticated && state.appSettings.partyLinkOn -> {
                                    LinkService.requestNotifications(this@MainActivity) { permission ->
                                        notificationPermission.launch(permission)
                                    }
                                    // The sign-in check reads encrypted storage: off the UI thread.
                                    LinkService.startOffMain(this@MainActivity)
                                    LinkService.askBatteryOptimisationOnce(this@MainActivity)
                                }
                                state.isAuthenticated && !state.appSettings.partyLinkOn ->
                                    LinkService.stop(this@MainActivity)
                                settledSignedOut -> LinkService.stop(this@MainActivity)
                                // The proof is still running or was unreachable: leave a
                                // running service alone until the session is settled.
                                else -> Unit
                            }
                        }

                        BackHandler(enabled = state.signingOut) {
                            // Back must not finish the Activity while the saved tokens
                            // are being cleared on disk.
                        }
                        if (state.signingOut) {
                            // Do not show the login screen until the saved tokens and
                            // backups are cleared on disk, so a quick relaunch cannot
                            // restore the old account. When no marker could be written,
                            // the failure sentence brings a retry instead of a dead end.
                            SessionCheckScreen(
                                sentence = state.signInError ?: "Signing out.",
                                onRetry = if (state.signInError != null) {
                                    { viewModel.retrySignOut() }
                                } else null,
                                retryLabel = "Try signing out again",
                                retryDescription = "Try signing out again"
                            )
                        } else if (showWebLogin && !state.isAuthenticated) {
                            // The sign-in page stays on screen while the code is exchanged, so
                            // the progress and any failure are visible. It goes away by itself
                            // once the state says the account is signed in.
                            WebLoginScreen(
                                onCodeCaptured = { captured -> viewModel.authenticate(captured) },
                                // Leaving is always allowed, and it starts the next try clean.
                                onCancel = {
                                    viewModel.cancelSignIn()
                                    viewModel.clearSignInError()
                                    val reset = runCatching { AppBackend.resetSignIn() }
                                    reset.onFailure { error ->
                                        SessionLog.add(
                                            "The sign-in page did not reset cleanly.",
                                            error.message ?: error::class.java.simpleName
                                        )
                                    }
                                    showWebLogin = false
                                    viewModel.appendLog("Left Epic's sign-in page.")
                                },
                                onLog = { msg -> viewModel.appendLog(msg) },
                                signInError = state.signInError,
                                onRetry = { viewModel.cancelSignIn() }
                            )
                        } else if (!state.isAuthenticated) {
                            LoginScreen(
                                onSignIn = {
                                    viewModel.appendLog("Opening Epic's sign-in page inside the app.")
                                    showWebLogin = true
                                },
                                isLoading = state.isLoading,
                                signInError = state.signInError ?: sessionSentence ?:
                                    state.signInLine.takeIf { it == SignInWords.NOT_READY },
                                savedSignInChecking = state.savedSignInChecking,
                                onRetrySavedSignIn = if (state.savedSignInRetry && !state.isLoading ||
                                    state.savedSignInChecking && !state.isLoading
                                ) {
                                    {
                                        sessionSentence = null
                                        viewModel.retrySavedSignIn()
                                    }
                                } else null
                            )
                        } else if (!check.working) {
                            // Nothing about the account or the party is shown behind a
                            // token that Epic has not accepted.
                            SessionCheckScreen(
                                sentence = sessionSentence ?: check.sentence,
                                onRetry = check.retry
                            )
                        } else {
                            // The home screen shortcut landed here. A second tap on
                            // the same Activity arrives through onNewIntent.
                            LaunchedEffect(quickSwitchRequest, state.isAuthenticated) {
                                if (quickSwitchRequest > quickSwitchHandled && state.isAuthenticated) {
                                    quickSwitchHandled = quickSwitchRequest
                                    viewModel.switchUsualMode()
                                }
                            }
                            // Back must not close the editor while a save or file load is running.
                            // It stays consumed while the editor or picker is open, and only on
                            // the Settings tab, so Back on another tab never discards a draft.
                            val settingsSaving = state.settingsBusy &&
                                (state.settingsLoaded || state.settingsPickerOpen)
                            BackHandler(
                                enabled = state.shell.tab == ShellTab.SETTINGS &&
                                    (state.settingsLoaded || state.settingsPickerOpen)
                            ) {
                                if (!settingsSaving) viewModel.closeSettingsEditor()
                            }
                            // The Sprites tab exists only where Sprites exist. A failed
                            // party read is not proof that the mode has no Sprites, so
                            // keep the last known mode until a read names another one.
                            val liveMode = ShellTabs.modeOf(state.partyPlaylist, state.statusLine)
                            var lastKnownMode by rememberSaveable { mutableStateOf(liveMode) }
                            LaunchedEffect(liveMode, state.partyLoaded, state.partyFailure) {
                                if (liveMode != PlayMode.OTHER || state.partyLoaded) {
                                    lastKnownMode = liveMode
                                }
                            }
                            val playMode = if (!state.partyLoaded && state.partyFailure != null) {
                                lastKnownMode
                            } else {
                                liveMode
                            }
                            // If the mode no longer has Sprites while Sprites is open,
                            // move to Home so the tab bar always has a selected tab.
                            LaunchedEffect(playMode, state.shell.tab) {
                                if (state.shell.tab == ShellTab.SPRITES && !playMode.hasSprites) {
                                    viewModel.selectTab(ShellTab.HOME)
                                }
                            }
                            ShellScreen(
                                state = state,
                                playMode = playMode,
                                actions = shellActions(viewModel, this@MainActivity) {
                                    if (!addHomeScreenShortcut()) {
                                        viewModel.speak(
                                            "The home screen shortcut was not added. " +
                                                "This phone may not support shortcuts."
                                        )
                                    }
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

    /** A shortcut tapped while this Activity is alive lands here, not in onCreate. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isQuickSwitch(intent)) {
            quickSwitchRequest += 1
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_QUICK_SWITCH_REQUEST, quickSwitchRequest)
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
        // Resume only when the party link is on. Read the saved switch off the main
        // thread, so a launch with the switch off asks no permission and starts nothing.
        val appContext = applicationContext
        Thread({
            val on = runCatching {
                kotlinx.coroutines.runBlocking { SettingsDataStore.preload(appContext) }
                DataStoreAppSettingsStore(appContext).read().partyLinkOn
            }.getOrDefault(false)
            if (on) LinkService.resumeOffMain(appContext)
        }, "party-link-resume-check").apply { isDaemon = true }.start()
    }

    /** All the blocking start-up work, run on an IO coroutine. */
    private suspend fun prepareStartup(app: Context): Boolean {
        // Show the saved crash trace once per process. Rotation creates a new
        // Activity, and the old trace must not be added to the log again.
        if (!crashTraceShown) {
            crashTraceShown = true
            try {
                CrashTrace.showOnNextLaunch(app)
            } catch (e: Exception) {
                SessionLog.add(
                    "The saved crash trace could not be shown.",
                    e.message ?: e::class.java.simpleName
                )
            }
        }
        try {
            SettingsDataStore.preload(app)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SessionLog.add(
                "Saved settings could not be loaded.",
                e.message ?: e::class.java.simpleName
            )
        }
        try {
            ModeNameCache.attach(File(app.filesDir, "mode-names.txt"))
            ModeNames.restoreSaved()
        } catch (e: Exception) {
            SessionLog.add(
                "Saved mode names could not be restored.",
                e.message ?: e::class.java.simpleName
            )
        }
        try {
            Session.configure(app)
        } catch (e: Exception) {
            SessionLog.add(
                "The saved sign-in could not be set up.",
                e.message ?: e::class.java.simpleName
            )
        }
        try {
            AppBackend.prepare(app)
        } catch (e: Exception) {
            SessionLog.add(
                "The settings data could not be prepared.",
                e.message ?: e::class.java.simpleName
            )
        }
        try {
            BackupCleanupWorker.schedule(app)
        } catch (e: Exception) {
            SessionLog.add(
                "The settings cleanup job could not be scheduled.",
                e.message ?: e::class.java.simpleName
            )
        }
        return try {
            StartFailure.consumeSafeMode(app)
        } catch (e: Exception) {
            SessionLog.add(
                "The start crash flag could not be checked.",
                e.message ?: e::class.java.simpleName
            )
            false
        }
    }

    /**
     * The start-up crash guard.
     *
     * If the app throws while it builds or draws its first screen, the handler
     * records the crash trace, records that fact, schedules one relaunch a moment
     * later, and then lets the process close as it must. The relaunch reads the
     * flag, clears it and draws the tab list with one spoken line. A crash in the
     * safe launch itself is never relaunched again, so a broken start cannot loop.
     * A crash after the start window is left alone: it is a real fault, not a start
     * failure, and the default handler still reports it to the system.
     *
     * Nothing is sent anywhere. The crash trace stays in this app's own storage.
     */
    private fun installStartCrashGuard() {
        if (guardInstalled) return
        guardInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            CrashTrace.record(this, error)
            if (StartFailure.withinStartWindow() && StartFailure.firstAnswer()) {
                val alreadySafe = safeModeLaunch || StartFailure.hasCrashMarker(this)
                if (!alreadySafe) {
                    try {
                        StartFailure.markStartCrashed(this)
                        scheduleSafeModeRelaunch()
                    } catch (e: Throwable) {
                        SessionLog.add(
                            "The safe restart could not be scheduled.",
                            e.message ?: e::class.java.simpleName
                        )
                    }
                }
            }
            previous?.uncaughtException(thread, error)
        }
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
    private fun addHomeScreenShortcut(): Boolean {
        val shortcut = ShortcutInfoCompat.Builder(this, "usual-mode")
            .setShortLabel(getString(R.string.shortcut_usual_mode_short))
            .setLongLabel(getString(R.string.shortcut_usual_mode_long))
            .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(
                Intent(this, MainActivity::class.java)
                    .setAction(ACTION_QUICK_SWITCH)
                    .putExtra(EXTRA_QUICK_SWITCH_TOKEN, quickSwitchToken())
            )
            .build()
        val pinned = runCatching { ShortcutManagerCompat.requestPinShortcut(this, shortcut, null) }
        pinned.onFailure { error ->
            SessionLog.add(
                "The home screen shortcut could not be requested.",
                error.message ?: error::class.java.simpleName
            )
        }
        return pinned.getOrDefault(false)
    }

    /**
     * Only the app's own shortcut may ask for a mode switch. The token is made
     * once per install and kept in private preferences, so another installed app
     * cannot start this exported Activity with the action alone.
     */
    private fun isQuickSwitch(intent: Intent?): Boolean {
        if (intent?.action != ACTION_QUICK_SWITCH) return false
        val supplied = intent.getStringExtra(EXTRA_QUICK_SWITCH_TOKEN) ?: return false
        return quickSwitchTokenMatches(intent.action, supplied, quickSwitchToken())
    }

    /** The unguessable per-install token put in the pinned shortcut intent. */
    private fun quickSwitchToken(): String {
        val prefs = getSharedPreferences(QUICK_SWITCH_PREFS, MODE_PRIVATE)
        prefs.getString(KEY_QUICK_SWITCH_TOKEN, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_QUICK_SWITCH_TOKEN, token).commit()
        return token
    }

    companion object {
        /** The shortcut uses this action. */
        const val ACTION_QUICK_SWITCH = "com.fortnitecloudsync.action.SWITCH_USUAL_MODE"

        /** The per-install secret extra that proves the shortcut came from the app. */
        private const val EXTRA_QUICK_SWITCH_TOKEN = "com.fortnitecloudsync.extra.QUICK_SWITCH_TOKEN"
        private const val QUICK_SWITCH_PREFS = "quick-switch-token"
        private const val KEY_QUICK_SWITCH_TOKEN = "token"

        /** Saved request count, so a recreated Activity never switches twice. */
        private const val KEY_QUICK_SWITCH_REQUEST = "quick-switch-request"

        /** How long the guard waits before it opens the safe launch. */
        private const val SAFE_MODE_DELAY_MS = 1_500L

        /** One request code, so the relaunch never stacks. */
        private const val SAFE_MODE_REQUEST = 4201

        /** The process sets one handler, however often the activity is made. */
        private var guardInstalled = false

        /** True when this process already started in safe mode. */
        @Volatile
        private var safeModeLaunch = false

        /** True once this process has added the saved crash trace to the log. */
        @Volatile
        private var crashTraceShown = false
    }
}
