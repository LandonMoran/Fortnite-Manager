package com.fortnitecloudsync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fortnitecloud.discovery.CreativeIsland
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloudsync.data.BattleRoyaleMode
import com.fortnitecloudsync.data.ChangeStep
import com.fortnitecloudsync.data.CountdownSetting
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.IslandLaunchPrivacy
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.LockerActions
import com.fortnitecloudsync.data.LockerUiState
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.PlayMode
import com.fortnitecloudsync.data.PresenceController
import com.fortnitecloudsync.data.ProgressActions
import com.fortnitecloudsync.data.ProgressUiState
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.ShellTabs
import com.fortnitecloudsync.data.ShopActions
import com.fortnitecloudsync.data.ShopUiState
import com.fortnitecloudsync.data.OwnedSpritesActions
import com.fortnitecloudsync.data.OwnedSpritesUiState
import com.fortnitecloudsync.data.TabSpeech
import com.fortnitecloudsync.data.Wording
import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.eosparties.PartyInvite
import com.fortnitecloudsync.eosparties.PartyJoinRequest

/** Every action the shell can take. The screen only draws and calls these. */
data class ShellActions(
    val selectTab: (ShellTab) -> Unit = {},
    /** The app is in front again, so a watch may run. */
    val resumed: () -> Unit = {},
    /** The app went behind another app, so no watch runs. */
    val paused: () -> Unit = {},
    val refreshParty: () -> Unit = {},
    val cancelModeChoice: () -> Unit = {},
    val chooseTeam: (String) -> Unit = {},
    /** Fill answered, then privacy answered: the change is sent after the last one. */
    val chooseFill: (Fill) -> Unit = {},
    /** Keep the current fill and continue to privacy. */
    val keepFill: () -> Unit = {},
    val choosePrivacy: (Boolean) -> Unit = {},
    val keepPrivacy: () -> Unit = {},
    val cancelChange: () -> Unit = {},
    /** The Party tab's own fill buttons. */
    val fill: (Fill) -> Unit = {},
    val confirmSwitch: () -> Unit = {},
    val cancelSwitch: () -> Unit = {},
    val search: (String) -> Unit = {},
    val searchLive: () -> Unit = {},
    val switchResult: (ModeResult) -> Unit = {},
    val loadModes: () -> Unit = {},
    val refreshModes: () -> Unit = {},
    /** One tap on a Battle Royale team size: start that pair's own code. */
    val startPair: (com.fortnitecloudsync.data.BattleRoyalePair) -> Unit = {},
    /** Flip the one Ranked switch of a game and play type: the next tap sends the other code. */
    val toggleRanked: (String, BattleRoyaleMode) -> Unit = { _, _ -> },
    /** Creative islands: search fortnite.gg, look up a code or choose one. */
    val creativeQuery: (String) -> Unit = {},
    val creativeCode: (String) -> Unit = {},
    val searchCreative: () -> Unit = {},
    val lookupCreativeCode: () -> Unit = {},
    val chooseCreativeIsland: (CreativeIsland) -> Unit = {},
    val chooseCreativePrivacy: (IslandLaunchPrivacy) -> Unit = {},
    val startCreativeIsland: () -> Unit = {},
    /** Leave the Creative screen and cancel its pending reads. */
    val closeCreative: () -> Unit = {},
    /** Open the live mode list under Settings from Home. */
    val openMode: () -> Unit = {},
    val acceptInvite: (PartyInvite) -> Unit = {},
    val declineInvite: (PartyInvite) -> Unit = {},
    val acceptRequest: (PartyJoinRequest) -> Unit = {},
    val declineRequest: (PartyJoinRequest) -> Unit = {},
    /** Who can join the party: open, invite only or closed. */
    val joinability: (Joinability) -> Unit = {},
    /** Who can invite people to the party. */
    val invitePermission: (InvitePermission) -> Unit = {},
    val leaveParty: () -> Unit = {},
    val promoteMember: (String, String) -> Unit = { _, _ -> },
    val kickMember: (String, String) -> Unit = { _, _ -> },
    val friendQuery: (String) -> Unit = {},
    /** Read the whole friends list again. The search field never sends. */
    val loadFriends: () -> Unit = {},
    val inviteFriend: (Friend) -> Unit = {},
    val openPartyChat: () -> Unit = {},
    val openWhisper: (Friend) -> Unit = {},
    val closeChat: () -> Unit = {},
    val chatDraft: (String) -> Unit = {},
    val sendChat: () -> Unit = {},
    val openSettings: (SettingsPane) -> Unit = {},
    val editSettings: () -> Unit = {},
    val backFromSettings: () -> Unit = {},
    val applySetting: (String, String) -> Unit = { _, _ -> },
    val discardSettings: () -> Unit = {},
    val saveSettings: () -> Unit = {},
    /** Say where the newest settings backup is, when he asks. */
    val saySettingsBackup: () -> Unit = {},
    /** Pick one settings file from the list, then open it. */
    val pickSettingsFile: (String) -> Unit = {},
    /** Read the settings file list again after it could not be read. */
    val retrySettingsFiles: () -> Unit = {},
    val announceOnOpen: (Boolean) -> Unit = {},
    val resultDetail: (ResultDetail) -> Unit = {},
    val resultsPerPage: (Int) -> Unit = {},
    val askBeforeSwitch: (Boolean) -> Unit = {},
    val announceJoinLeave: (Boolean) -> Unit = {},
    val vibrateOnSwitch: (Boolean) -> Unit = {},
    val wording: (Wording) -> Unit = {},
    /** The party link switch. Off stops the foreground service. */
    val partyLink: (Boolean) -> Unit = {},
    val signOut: () -> Unit = {},
    /** Forget this phone's key and the sign-in that depends on it. */
    val forgetDevice: () -> Unit = {},
    val addShortcut: () -> Unit = {}
)

/**
 * The whole app after sign-in: the seven tabs, in the order Home, Quests, Battle
 * Pass, Locker, Party, Settings, Sprites. Sprites is in the bar only in Battle
 * Royale and Reload, because no other mode has one. Presence is not a tab: what
 * it read is on Home. The Shop keeps its own screen and is reached from one row
 * at the end of Home.
 *
 * The tabs are a scrollable row, so all seven fit on a phone and each one is a
 * named tab for TalkBack. Opening a tab says its own name and the state it holds.
 * The status line stays at the top as a heading.
 *
 * The presence poll runs while this screen is resumed and the phone screen is on,
 * and it stops on pause. Its countdown sentence is spoken here, so a countdown is
 * heard on any tab. The party watch follows the same rule: it stops on pause.
 *
 * This file builds no words of its own. The tab sentence comes from
 * `data/TabSpeech.kt`, the status line from `data/StatusLine.kt`, and the
 * countdown sentence from `data/CountdownAnnouncer.kt`.
 */
@Composable
fun ShellScreen(
    state: AppState,
    actions: ShellActions,
    locker: LockerUiState = LockerUiState(),
    lockerActions: LockerActions = LockerActions(),
    shop: ShopUiState = ShopUiState(),
    shopActions: ShopActions = ShopActions(),
    progress: ProgressUiState = ProgressUiState(),
    progressActions: ProgressActions = ProgressActions(),
    passes: PassesUiState = PassesUiState(),
    passesActions: PassesActions = PassesActions(),
    sprites: OwnedSpritesUiState = OwnedSpritesUiState(),
    spritesActions: OwnedSpritesActions = OwnedSpritesActions(),
    /** The mode the live party names. Sprites is in the bar only where it exists. */
    playMode: PlayMode = PlayMode.OTHER
) {
    val tabs = remember(playMode) { ShellTabs.bar(playMode) }
    val selectedTab = ShellTabs.barSelection(state.shell.tab)
    val view = LocalView.current
    val context = LocalContext.current
    // The always-mounted shell must not keep collecting while the app is behind
    // another app or the tab is gone: the lifecycle does the stopping.
    val presence by PresenceController.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    // The read runs only while the app is in front and the screen is on.
    DisposableEffect(lifecycleOwner) {
        CountdownSetting.attach(context)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    PresenceController.setScreenOn(true)
                    PresenceController.startPolling()
                    actions.resumed()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    PresenceController.setScreenOn(false)
                    PresenceController.stopPolling()
                    actions.paused()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            PresenceController.setScreenOn(false)
            PresenceController.stopPolling()
            actions.paused()
        }
    }

    // A tab that opens says one line: its state, then the status line if he asked
    // for it. It does not say the tab's name a second time: the tab control he
    // just picked already said the plain name, the role and the selected state.
    LaunchedEffect(state.shell.tab) {
        // A tab he cannot use says why, in one full sentence, and says nothing else.
        val why = TabSpeech.unusable(state.shell.tab, playMode)
        if (why != null) {
            view.announceForAccessibility(why)
        } else {
            val line = TabSpeech.announcement(
                tab = state.shell.tab,
                presence = presence,
                locker = locker,
                shop = shop,
                partyPlayers = if (state.partyLoaded) state.partyPlayerCount else null,
                partyHasId = if (state.partyLoaded) state.partyId.isNotBlank() else null,
                // A leader the record did not name is said as not known, never as
                // "you are not the leader".
                isLeader = if (state.partyLoaded && state.leaderKnown) state.isLeader else null,
                sprites = sprites,
                statusLine = state.statusLine.takeIf {
                    state.appSettings.announceStatusOnOpen && it.isNotBlank()
                },
                mode = playMode
            )
            if (line.isNotBlank()) view.announceForAccessibility(line)
        }
    }
    // A live mode change can make Sprites unusable while it is open. Announce
    // only that change; never repeat the current tab and status line.
    var lastMode by remember { mutableStateOf(playMode) }
    LaunchedEffect(playMode) {
        if (playMode != lastMode) {
            lastMode = playMode
            if (state.shell.tab == ShellTab.SPRITES) {
                TabSpeech.unusable(state.shell.tab, playMode)?.let { why ->
                    view.announceForAccessibility(why)
                }
            }
        }
    }
    // And every result, refusal or failure is said once.
    LaunchedEffect(state.noticeId) {
        if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
    }
    // A failed level or XP read is said once, on any tab.
    var lastProgressNoticeId by remember { mutableStateOf(progress.noticeId) }
    LaunchedEffect(progress.noticeId) {
        if (progress.noticeId > lastProgressNoticeId) {
            lastProgressNoticeId = progress.noticeId
            if (progress.notice.isNotBlank()) view.announceForAccessibility(progress.notice)
        }
    }
    // One announcer for the shared Passes/Quests notice, so a tab that opens
    // later never says an old sentence again.
    var lastPassesNoticeId by remember { mutableStateOf(passes.noticeId) }
    LaunchedEffect(passes.noticeId) {
        if (passes.noticeId > lastPassesNoticeId) {
            lastPassesNoticeId = passes.noticeId
            if (passes.notice.isNotBlank()) view.announceForAccessibility(passes.notice)
        }
    }
    // The countdown, said once per countdown id, on any tab.
    LaunchedEffect(presence.countdownId) {
        val line = presence.countdown
        if (presence.countdownId > 0L && !line.isNullOrBlank() && CountdownSetting.enabled) {
            CountdownAnnouncer.announce(context, line, presence.countdownId)
        }
    }

    state.shell.choosingTarget?.let { target ->
        TeamSizeDialog(
            name = target.name,
            teams = target.teams,
            onPick = actions.chooseTeam,
            onDismiss = actions.cancelModeChoice
        )
    }

    // The change's own questions, one tap each. A solo target has no fill step, so
    // it goes straight to privacy.
    state.shell.pendingChange?.let { pending ->
        when {
            pending.step == ChangeStep.FILL -> FillDialog(
                mode = pending.spoken,
                // Start from the live Fill, then the value he chose to save.
                // Both null means unknown, and the dialog offers both answers.
                current = FillForChange.of(null, state.partyFill, state.usualMode.fill),
                onPick = actions.chooseFill,
                onKeep = actions.keepFill,
                onDismiss = actions.cancelChange
            )
            else -> PrivacyDialog(
                mode = pending.spoken,
                onPick = actions.choosePrivacy,
                onKeep = actions.keepPrivacy,
                onDismiss = actions.cancelChange
            )
        }
    }

    state.pendingSwitch?.let { pending ->
        val question = "Switch to ${pending.spoken}?"
        ConfirmDialog(
            question = question,
            body = "This changes the lobby now.",
            confirm = "Switch to ${pending.spoken}",
            dismiss = "Keep the current mode",
            onConfirm = actions.confirmSwitch,
            onDismiss = actions.cancelSwitch,
            // The notice already said this question. The dialog must not say
            // it a second time as a new live region.
            titleLiveRegion = state.notice != question
        )
    }

    // Back on the Shop list returns Home instead of closing the app. An open
    // offer keeps its own Back handler, which closes the offer first.
    BackHandler(
        enabled = state.shell.tab == ShellTab.SHOP && shop.openOfferId == null
    ) {
        actions.selectTab(ShellTab.HOME)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StatusLine(state.statusLine)

        ScrollableTabRow(
            selectedTabIndex = tabs.indexOf(selectedTab).coerceAtLeast(0),
            edgePadding = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            tabs.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { actions.selectTab(tab) },
                    text = {
                        // The tab's own name node is cleared, so the tab is one
                        // node: the name, the role and the selected state, said once.
                        Text(tab.label, modifier = Modifier.clearAndSetSemantics {})
                    },
                    // The label is described on the control itself, so the role,
                    // the selected state and the click action all stay.
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = tab.spoken }
                )
            }
        }

        // The two party calls that have their own small screen: ask to join, and
        // the friend requests. Both open a dialog and never cover the tab.
        if (state.shell.tab == ShellTab.PARTY) PartyExtrasBar()

        // Each tab is its own composition, so opening another tab draws the new
        // screen from its top. The screen's first heading asks for focus, which
        // puts the cursor at the top of what he now hears.
        Box(modifier = Modifier.weight(1f)) {
            when (state.shell.tab) {
                ShellTab.HOME -> HomeTab(state, actions, progress, progressActions)

                ShellTab.QUESTS -> QuestsTab(passes, passesActions)

                ShellTab.SETTINGS -> SettingsRoot(state, actions)

                ShellTab.LOCKER -> LockerTab(locker, lockerActions)

                ShellTab.SHOP -> ShopTab(shop, shopActions)

                ShellTab.BATTLE_PASS -> PassesTab(passes, passesActions)

                ShellTab.PARTY -> PartyTab(state, actions)

                // Not in the bar outside Battle Royale and Reload, so this branch
                // is only reached when a mode that has Sprites is live.
                ShellTab.SPRITES -> if (playMode.hasSprites) {
                    SpritesTab(sprites, spritesActions)
                } else {
                    Text(
                        TabSpeech.unusable(ShellTab.SPRITES, playMode).orEmpty(),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * The one spoken line. It is the first thing on every tab.
 *
 * It is a heading, not a live region: the party read refreshes it, and a live
 * region here changed under him while a list was drawing.
 */
@Composable
private fun StatusLine(text: String) {
    if (text.isBlank()) return
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics {
                heading()
                contentDescription = text
            }
    )
}

/**
 * A requester for the first node of a tab screen. The tab asks for focus once, so
 * opening a tab starts at the top of the new screen. Asking is best effort: a node
 * that is not drawn yet must not crash the screen.
 */
@Composable
internal fun rememberTabTop(): FocusRequester {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
    return requester
}

/** Makes one node the place a tab starts. It keeps its own words and its heading. */
internal fun Modifier.tabTop(requester: FocusRequester): Modifier =
    this.focusRequester(requester).focusable()

@Composable
internal fun Notice(text: String) {
    if (text.isBlank()) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .semantics { contentDescription = text }
    )
}

/**
 * One question, one plain sentence that says what the answer changes, and two
 * buttons that name their act. The question is said once.
 */
@Composable
internal fun ConfirmDialog(
    question: String,
    body: String = question,
    confirm: String,
    dismiss: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    /** False when the same question was just spoken as the shell's notice. */
    titleLiveRegion: Boolean = true
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                question,
                modifier = Modifier.semantics {
                    contentDescription = question
                    if (titleLiveRegion) liveRegion = LiveRegionMode.Assertive
                }
            )
        },
        // Only say the body when it adds words to the question.
        text = if (body != question) {
            { Text(body, style = MaterialTheme.typography.bodyLarge) }
        } else {
            null
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = confirm }
            ) { Text(confirm) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.semantics { contentDescription = dismiss }
            ) { Text(dismiss) }
        }
    )
}
