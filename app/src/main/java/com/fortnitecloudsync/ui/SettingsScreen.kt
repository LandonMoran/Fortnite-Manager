package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.SettingsEditorWords
import com.fortnitecloudsync.data.model.FortniteSetting


/**
 * Fortnite's own settings menu, read from the account's ClientSettings.Sav.
 *
 * Settings are grouped in the game's tabs and sections. Choosing a row opens its
 * choices; every change stays in a draft until the save button uploads it to
 * Epic's cloud storage, so nothing changes for the player before they confirm.
 *
 * Every line is written to be heard, with no screen to look at.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: AppState,
    onBack: () -> Unit,
    onApply: (String, String) -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onPickFile: (String) -> Unit,
    onRetryFiles: () -> Unit,
    onSayBackup: () -> Unit
) {
    // Nothing is opened until he picks a file: the list comes first.
    if (!state.settingsLoaded) {
        SettingsFilePicker(state, onBack, onPickFile, onRetryFiles)
        return
    }
    var search by remember { mutableStateOf("") }
    var chosenTab by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<FortniteSetting?>(null) }
    var showSaveDialog by remember { mutableStateOf(false) }

    val tabs = state.settingsTabs
    val activeTab = tabs.firstOrNull { it.name == chosenTab } ?: tabs.firstOrNull()
    val query = search.trim()
    val results = remember(query, tabs) {
        if (query.isBlank()) {
            emptyList()
        } else {
            tabs.flatMap { tab ->
                tab.groups.flatMap { group -> group.settings.map { setting -> tab.name to setting } }
            }.filter { (tabName, setting) ->
                setting.label.contains(query, ignoreCase = true) ||
                    setting.description.contains(query, ignoreCase = true) ||
                    tabName.contains(query, ignoreCase = true)
            }
        }
    }

    editing?.let { setting ->
        when (setting.kind) {
            "choice" -> ChoiceSettingDialog(
                setting = setting,
                onApply = onApply,
                onDismiss = { editing = null }
            )

            "number" -> NumberSettingDialog(
                setting = setting,
                onApply = onApply,
                onDismiss = { editing = null }
            )

            "text" -> if (isNumericTextSetting(setting)) {
                NumberSettingDialog(
                    setting = setting,
                    onApply = onApply,
                    onDismiss = { editing = null }
                )
            } else {
                TextSettingDialog(setting = setting, onDismiss = { editing = null })
            }

            else -> TextSettingDialog(setting = setting, onDismiss = { editing = null })
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save these settings to your Epic account?") },
            text = {
                Text(
                    "Save these changes to your Epic account. Close Fortnite first. While " +
                        "Fortnite runs, it uploads its own settings over yours. Fortnite uses " +
                        "these settings the next time it starts."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSaveDialog = false
                        onSave()
                    },
                    enabled = !state.settingsBusy,
                    modifier = Modifier.semantics {
                        contentDescription =
                            "Save these settings to Epic. The file is uploaded to your Epic account."
                    }
                ) { Text("Save these settings to Epic") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSaveDialog = false },
                    modifier = Modifier.semantics {
                        contentDescription = "Keep editing. Nothing is saved yet."
                    }
                ) { Text("Keep editing") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Fortnite settings. Your game's own settings.",
                        modifier = Modifier.semantics { heading() }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !state.settingsBusy) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                actions = {
                    if (state.settingsBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(24.dp)
                                .padding(end = 16.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = state.settingsStatus.ifBlank { "No unsaved changes." },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    // Where his backup is, on its own line, so the three buttons never
                    // squeeze each other on a phone.
                    TextButton(
                        onClick = onSayBackup,
                        enabled = !state.settingsBusy,
                        modifier = Modifier.semantics {
                            contentDescription = "Say where your newest settings backup is. " +
                                "The last 10 are kept."
                        }
                    ) { Text("Where is my backup?") }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = onDiscard,
                            enabled = state.settingsChanges.isNotEmpty() && !state.settingsBusy,
                            modifier = Modifier.semantics {
                                contentDescription = settingsDiscardName(
                                    changes = state.settingsChanges.isNotEmpty(),
                                    loading = state.settingsBusy
                                )
                            }
                        ) { Text("Discard all changes") }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = { showSaveDialog = true },
                            enabled = state.settingsChanges.isNotEmpty() && !state.settingsBusy,
                            modifier = Modifier.semantics {
                                contentDescription = settingsSaveName(
                                    changes = state.settingsChanges.isNotEmpty(),
                                    loading = state.settingsBusy
                                )
                            }
                        ) { Text("Save these settings to Epic") }
                    }
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Spacer(Modifier.height(4.dp))

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Search settings") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Search settings" }
            )

            if (query.isBlank()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(tabs, key = { index, tab -> "tab-$index-" + tab.name }) { _, tab ->
                        FilterChip(
                            selected = tab.name == activeTab?.name,
                            onClick = { chosenTab = tab.name },
                            label = { Text(tab.name) },
                            modifier = Modifier.semantics {
                                contentDescription = settingsTabName(tab.name)
                            }
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (query.isBlank()) {
                    val tab = activeTab
                    if (tab == null) {
                        item {
                            Text(
                                "No settings loaded. Go back and open the editor again.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp)
                            )
                        }
                    } else {
                        tab.groups.forEachIndexed { groupIndex, group ->
                            item(key = "heading-$groupIndex-${group.heading}") {
                                SectionHeading(group.heading)
                            }
                            itemsIndexed(group.settings, key = { index, setting ->
                                "setting-$groupIndex-$index-${group.heading}/${setting.id}"
                            }) { _, setting ->
                                SettingRow(
                                    setting = setting,
                                    enabled = !state.settingsBusy
                                ) { editing = setting }
                            }
                        }
                    }
                } else if (results.isEmpty()) {
                    item {
                        Text(
                            "No setting matches $query. Clear the search box to list " +
                                "all settings.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                } else {
                    // The key carries the tab and the row's place as well as the
                    // setting id: the search merges every tab's settings, and two
                    // tabs can hold one id. Two equal keys close the app.
                    itemsIndexed(
                        results,
                        key = { index, result ->
                            "search-$index-" + result.first + "/" + result.second.id
                        }
                    ) { _, result ->
                        SettingRow(
                            setting = result.second,
                            enabled = !state.settingsBusy
                        ) { editing = result.second }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

/**
 * The settings file picker: one row for each settings file in his Epic cloud storage.
 *
 * Nothing is opened until he picks a row. Each row says the file's name, its size and
 * when the game last wrote it, in words, and the file he used last is first. A list that
 * could not be read says so and offers to try again; it never guesses a file.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsFilePicker(
    state: AppState,
    onBack: () -> Unit,
    onPickFile: (String) -> Unit,
    onRetryFiles: () -> Unit
) {
    val rows = remember(state.settingsFileChoices, state.appSettings.settingsLastFile) {
        settingsFileRows(
            state.settingsFileChoices,
            state.appSettings.settingsLastFile,
            SETTINGS_FILE_NAME_VALUE
        )
    }
    val top = rememberTabTop()
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Choose a settings file",
                        modifier = Modifier.semantics { heading() }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !state.settingsBusy) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = SettingsEditorWords.PICKER_HINT,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .tabTop(top)
                    .semantics {
                        contentDescription = SettingsEditorWords.PICKER_HINT
                    }
            )
            // A note with no rows is the failure message; a note with rows is the
            // cached-list warning, which must not hide the list or the Try again action.
            if (rows.isEmpty() || state.settingsPickerNote.isNotBlank()) {
                Text(
                    text = if (rows.isEmpty()) {
                        state.settingsPickerNote.ifBlank { SettingsEditorWords.NOT_FOUND_ANY }
                    } else {
                        state.settingsPickerNote
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onRetryFiles,
                    enabled = !state.settingsBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            contentDescription = "Try again. Read the settings file list again."
                        }
                ) { Text("Try again") }
            }
            if (rows.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(rows, key = { index, row -> "file-$index-" + row.name }) { _, row ->
                        Surface(
                            onClick = { onPickFile(row.name) },
                            enabled = !state.settingsBusy,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .semantics { contentDescription = row.spoken }
                        ) {
                            Text(
                                text = row.spoken,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .clearAndSetSemantics { }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The name of the Save button, with the reason it cannot be pressed when it
 * cannot. A disabled control that says nothing is a control he cannot explain.
 */
internal fun settingsSaveName(changes: Boolean, loading: Boolean): String = when {
    loading -> "Save these settings to Epic. Wait for the settings file to finish loading."
    !changes -> "Save these settings to Epic. There is nothing to save yet; change a setting first."
    else -> "Save these settings to Epic. Close Fortnite first."
}

/** The name of the Discard button, with the same reason when it is refused. */
internal fun settingsDiscardName(changes: Boolean, loading: Boolean): String = when {
    loading -> "Discard all changes. Wait for the settings file to finish loading."
    !changes -> "Discard all changes. There is nothing to discard yet."
    else -> "Discard all changes. The file returns to how it was downloaded."
}
