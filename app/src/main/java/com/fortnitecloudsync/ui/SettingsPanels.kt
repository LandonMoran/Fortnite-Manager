package com.fortnitecloudsync.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.AppSettings
import com.fortnitecloudsync.data.CountdownSetting
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.Wording
import kotlinx.coroutines.launch

/**
 * The Settings tab: the countdown switch, the game's own settings, the app's
 * settings, the usual mode and the account.
 *
 * Mode and account keep their own screens, so nothing was lost when the tab bar
 * changed. They open here, with a Back button, and they never cover another tab.
 *
 * Every line is written to be heard: the thing first, then its state.
 */
@Composable
internal fun SettingsRoot(state: AppState, actions: ShellActions) {
    if (state.settingsLoaded || state.settingsPickerOpen) {
        SettingsScreen(
            state = state,
            onBack = actions.backFromSettings,
            onApply = actions.applySetting,
            onDiscard = actions.discardSettings,
            onSave = actions.saveSettings,
            onPickFile = actions.pickSettingsFile,
            onRetryFiles = actions.retrySettingsFiles,
            onSayBackup = actions.saySettingsBackup
        )
        return
    }
    var extra by remember { mutableStateOf("") }
    val subScreenOpen = state.settingsPane != SettingsPane.CHOICE || extra == ACCOUNT_SCREEN
    BackHandler(enabled = subScreenOpen) {
        if (extra == ACCOUNT_SCREEN) {
            extra = ""
        } else {
            actions.openSettings(SettingsPane.CHOICE)
        }
    }
    when (state.settingsPane) {
        SettingsPane.MODE ->
            SettingsSubScreen("Your mode", onBack = { actions.openSettings(SettingsPane.CHOICE) }) {
                ModeTab(state, actions)
            }
        SettingsPane.APP -> AppSettingsTab(state, actions)
        SettingsPane.LOG -> LogScreen(onBack = { actions.openSettings(SettingsPane.CHOICE) })
        SettingsPane.FORTNITE -> FortniteSettingsTab(state, actions)
        SettingsPane.CHOICE -> if (extra == ACCOUNT_SCREEN) {
            SettingsSubScreen("Account", onBack = { extra = "" }) { AccountTab(state, actions) }
        } else {
            SettingsChoiceTab(
                actions = actions,
                signInLine = state.signInLine,
                onMode = { actions.openMode() },
                onAccount = { extra = ACCOUNT_SCREEN }
            )
        }
    }
}

private const val ACCOUNT_SCREEN = "account"

@Composable
private fun SettingsSubScreen(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val top = rememberTabTop()
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onBack,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Back to settings" }
            ) { Text("Back to settings") }
            Spacer(Modifier.padding(horizontal = 4.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .tabTop(top)
                    .semantics { heading() }
            )
        }
        content()
    }
}

@Composable
private fun SettingsChoiceTab(
    actions: ShellActions,
    /** `Signed in.`, `Not signed in.` or `Sign-in expired.` Said first, before any tool. */
    signInLine: String,
    onMode: () -> Unit,
    onAccount: () -> Unit
) {
    val top = rememberTabTop()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Settings. Choose where to change things.",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .tabTop(top)
                .semantics { heading() }
        )

        // The honest state of the sign-in, in plain words. It is the one line that
        // tells him which half is broken when a tab says it has no token.
        Text(
            "Sign-in: $signInLine",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Sign-in. $signInLine"
            }
        )

        CountdownSwitch()

        Text(
            "Fortnite settings opens the game's own settings editor. App settings changes " +
                "how this app speaks and behaves. Your mode switches the mode you play. " +
                "Account holds your sign-in name, the app version and Sign out.",
            style = MaterialTheme.typography.bodyMedium
        )

        Button(
            onClick = { actions.openSettings(SettingsPane.FORTNITE) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .semantics {
                    contentDescription = "Open Fortnite settings. Edit the game's own settings."
                }
        ) { Text("Open Fortnite settings") }
        Button(
            onClick = { actions.openSettings(SettingsPane.APP) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .semantics {
                    contentDescription = "Open app settings. Choose how the app speaks and behaves."
                }
        ) { Text("Open app settings") }
        Button(
            onClick = onMode,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .semantics { contentDescription = "Open your mode. Choose the mode you play." }
        ) { Text("Open your mode") }
        Button(
            onClick = onAccount,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .semantics {
                    contentDescription = "Open account. Sign-in name, app version and Sign out."
                }
        ) { Text("Open account") }
        Button(
            onClick = { actions.openSettings(SettingsPane.LOG) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .semantics {
                    contentDescription =
                        "Open the log. Every line from this session, and a button to copy it."
                }
        ) { Text("Open the log") }
    }
}

/**
 * The one countdown switch, on by default. The switch says its state in words, so
 * TalkBack reads "on" or "off" with the name.
 */
@Composable
private fun CountdownSwitch() {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(CountdownSetting.isOn(context)) }
    var stored by remember { mutableStateOf(CountdownSetting.isStored(context)) }
    var saving by remember { mutableStateOf(false) }
    // A switch he never saved is the app's default, and it says so.
    val stateWord = AppSettings.switchWord(on, stored).replaceFirstChar { it.uppercase() } + "."
    val stateSpoken = AppSettings.switchWord(on, stored)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // The switch below owns the words, so these labels are not read twice.
            Text(
                "Countdown speech",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clearAndSetSemantics {}
            )
            Text(
                "Say how many players are left in your match at fixed counts.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {}
            )
            Text(
                stateWord,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
        // The name once, then the state once: "Countdown speech, on, switch".
        Switch(
            checked = on,
            enabled = !saving,
            onCheckedChange = { checked ->
                if (!saving) {
                    saving = true
                    scope.launch {
                        val saved = CountdownSetting.setOn(context, checked)
                        if (saved) {
                            on = checked
                            stored = true
                        } else {
                            on = CountdownSetting.enabled
                            stored = CountdownSetting.isStored(context)
                            view.announceForAccessibility(CountdownSetting.SAVE_FAILED)
                        }
                        saving = false
                    }
                }
            },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics {
                    // What the switch changes, then its state. A name alone left
                    // him guessing what "on" would do.
                    contentDescription =
                        "Countdown speech. Say how many players are left in your match " +
                            "at fixed counts."
                    stateDescription = stateSpoken
                }
        )
    }
}

@Composable
private fun FortniteSettingsTab(state: AppState, actions: ShellActions) {
    val top = rememberTabTop()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(
            onClick = { actions.openSettings(SettingsPane.CHOICE) },
            modifier = Modifier.semantics { contentDescription = "Back to settings" }
        ) { Text("Back to settings") }
        Text(
            "Fortnite settings. These are your game's own settings.",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .tabTop(top)
                .semantics { heading() }
        )
        Text(
            "This lists the settings files in your Epic cloud storage. You choose the one " +
                "to edit, and nothing changes in Fortnite until you save.",
            style = MaterialTheme.typography.bodyMedium
        )
        Button(
            onClick = actions.editSettings,
            enabled = !state.settingsBusy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics {
                    contentDescription = "Open the settings editor. It lists the settings files " +
                        "in your Epic cloud storage, and you choose the one to edit. Changes stay " +
                        "a draft until you save, and nothing opens until you choose a file."
                }
        ) { Text("Open the settings editor") }
        Notice(state.notice)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppSettingsTab(state: AppState, actions: ShellActions) {
    val settings = state.appSettings
    val top = rememberTabTop()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TextButton(
                onClick = { actions.openSettings(SettingsPane.CHOICE) },
                modifier = Modifier.semantics { contentDescription = "Back to settings" }
            ) { Text("Back to settings") }
        }
        item {
            Text(
                "App settings. These are this app's own settings.",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .tabTop(top)
                    .semantics { heading() }
            )
        }
        item {
            SettingLabel(
                "Say the status line when the app opens",
                onOff(settings.announceStatusOnOpen)
            )
        }
        item {
            OnOffRow(
                name = "Say the status line when the app opens",
                on = settings.announceStatusOnOpen,
                stored = settings.isStored(AppSettings.ANNOUNCE_ON_OPEN),
                onClick = { actions.announceOnOpen(!settings.announceStatusOnOpen) }
            )
        }

        item { SettingLabel("Search result detail", settings.resultDetail.spoken) }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ResultDetail.entries.forEach { detail ->
                    ChoiceButton(
                        text = detail.spoken,
                        selected = settings.resultDetail == detail,
                        spoken = SettingsVoice.sentence(
                            name = "Search result detail",
                            value = AppSettings.choiceWord(
                                detail.spoken,
                                current = settings.resultDetail == detail,
                                stored = settings.isStored(AppSettings.RESULT_DETAIL)
                            ),
                            change = "Double tap to change it to this"
                        ) + if (settings.resultDetail == detail) " Selected." else "",
                        onClick = { actions.resultDetail(detail) }
                    )
                }
            }
        }

        item { SettingLabel("Results per page", settings.pageSize.toString()) }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppSettings.PAGE_CHOICES.forEach { size ->
                    ChoiceButton(
                        text = "$size per page",
                        selected = settings.pageSize == size,
                        spoken = SettingsVoice.sentence(
                            name = "Results per page",
                            value = AppSettings.choiceWord(
                                "$size",
                                current = settings.pageSize == size,
                                stored = settings.isStored(AppSettings.RESULTS_PER_PAGE)
                            ),
                            change = "Double tap to change it to this"
                        ) + if (settings.pageSize == size) " Selected." else "",
                        onClick = { actions.resultsPerPage(size) }
                    )
                }
            }
        }

        item { SettingLabel("Ask before switching mode", onOff(settings.askBeforeSwitch)) }
        item {
            OnOffRow(
                name = "Ask before switching mode",
                on = settings.askBeforeSwitch,
                stored = settings.isStored(AppSettings.ASK_BEFORE_SWITCH),
                onClick = { actions.askBeforeSwitch(!settings.askBeforeSwitch) }
            )
        }

        item {
            SettingLabel(
                "Tell me when someone joins, leaves or gets ready in my party",
                onOff(settings.announceJoinLeave)
            )
        }
        item {
            OnOffRow(
                name = "Tell me when someone joins, leaves or gets ready in my party",
                on = settings.announceJoinLeave,
                stored = settings.isStored(AppSettings.ANNOUNCE_JOIN_LEAVE),
                onClick = { actions.announceJoinLeave(!settings.announceJoinLeave) }
            )
        }

        item {
            SettingLabel(
                "Confirm a switch with a short vibration",
                onOff(settings.vibrateOnSwitch)
            )
        }
        item {
            OnOffRow(
                name = "Confirm a switch with a short vibration",
                on = settings.vibrateOnSwitch,
                stored = settings.isStored(AppSettings.VIBRATE_ON_SWITCH),
                onClick = { actions.vibrateOnSwitch(!settings.vibrateOnSwitch) }
            )
        }

        item { SettingLabel("Keep the party link on when the app is away", onOff(settings.partyLinkOn)) }
        item {
            OnOffRow(
                name = "Keep the party link on when the app is away",
                on = settings.partyLinkOn,
                stored = settings.isStored(AppSettings.PARTY_LINK),
                onClick = { actions.partyLink(!settings.partyLinkOn) }
            )
        }

        item { SettingLabel("Wording", settings.wording.label) }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Wording.entries.forEach { wording ->
                    ChoiceButton(
                        text = wording.label,
                        selected = settings.wording == wording,
                        spoken = SettingsVoice.sentence(
                            name = "Wording",
                            value = AppSettings.choiceWord(
                                wording.label,
                                current = settings.wording == wording,
                                stored = settings.isStored(AppSettings.WORDING)
                            ),
                            change = "Double tap to change it to this"
                        ) + if (settings.wording == wording) " Selected." else "",
                        onClick = { actions.wording(wording) }
                    )
                }
            }
        }

        item {
            val note = "TalkBack speaks with its own voice and speed. Change them in " +
                "Android's TalkBack settings."
            Text(
                note,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // It looks like a row and cannot be changed, so it says so.
                modifier = Modifier.semantics {
                    contentDescription = SettingsVoice.readOnly(note)
                }
            )
        }
    }
}

private fun onOff(value: Boolean): String = if (value) "On." else "Off."

/**
 * The drawn name and value of a setting. The control under it owns the words, so
 * this is not its own focus stop: a row TalkBack lands on that does nothing is
 * the fault this avoids.
 */
@Composable
private fun SettingLabel(title: String, value: String) {
    Column(modifier = Modifier.clearAndSetSemantics {}) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clearAndSetSemantics {}
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics {}
        )
    }
}

@Composable
private fun OnOffRow(name: String, on: Boolean, stored: Boolean, onClick: () -> Unit) {
    val action = if (on) "Turn it off" else "Turn it on"
    // The name, the state, then what this row does: never a row that looks
    // editable and does nothing. A value that was never saved is said as the
    // app's default, not as a state he chose.
    val spoken = SettingsVoice.sentence(
        name = name.replaceFirstChar { it.uppercase() },
        value = AppSettings.switchWord(on, stored),
        change = if (on) "Double tap to turn it off" else "Double tap to turn it on"
    )
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics { contentDescription = spoken }
    ) { Text(action) }
}
