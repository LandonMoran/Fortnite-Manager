"""1.0.39 edits, part B: the friends screens and the quest text."""
from pathlib import Path

APP = "app/src/main/java/com/fortnitecloudsync/"
PROGRESS = "kotlin-core/progress/src/main/kotlin/com/fortnitecloudsync/progress/"


def edit(path, pairs):
    file = Path(path)
    text = file.read_text()
    for old, new in pairs:
        count = text.count(old)
        assert count == 1, f"{path}: {count} matches for {old[:60]!r}"
        text = text.replace(old, new)
    file.write_text(text)


def slice_out(path, start_marker, end_marker, new):
    file = Path(path)
    text = file.read_text()
    start = text.index(start_marker)
    end = text.index(end_marker)
    file.write_text(text[:start] + new + "\n\n" + text[end:])


edit(APP + "ui/MainViewModelState.kt", [
    (
        "    val friendsBusy: Boolean = false,",
        '''    val friendsBusy: Boolean = false,
    /** The friends the query keeps, from the list already read. Never a new call. */
    val friendResults: List<Friend> = emptyList(),
    /** True once a friends read has finished, so an empty list is a real answer. */
    val friendsLoaded: Boolean = false,''',
    ),
])

edit(APP + "ui/MainViewModelPartyActions.kt", [
    (
        '''    /** Find a friend by name, so one tap can invite them. */
    fun searchFriends(query: String) {
        _state.value = _state.value.copy(friendQuery = query)
        if (query.isBlank()) {
            _state.value = _state.value.copy(friends = emptyList(), friendsBusy = false)
            return
        }
        val account = Session.accountId() ?: return
        _state.value = _state.value.copy(friendsBusy = true)
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    Friends(UrlConnectionTransport(), { Session.epicToken() }, account).search(query)
                }.getOrNull()
            }
            if (_state.value.friendQuery != query) return@launch
            if (found == null) {
                _state.value = _state.value.copy(friendsBusy = false, friends = emptyList())
                speak("Your friends list could not be read. Check your connection, then search again.")
            } else {
                _state.value = _state.value.copy(friendsBusy = false, friends = found)
            }
        }
    }''',
        '''    /**
     * Filter the friends already read. No keystroke sends a request, and the
     * list is never drawn empty while it is still loading.
     */
    fun searchFriends(query: String) {
        _state.value = _state.value.copy(
            friendQuery = query,
            friendResults = filterFriends(_state.value.friends, query)
        )
    }''',
    ),
])

edit(APP + "ui/MainViewModelParty.kt", [
    (
        "    /** The party read's token, with no sentence when it is missing. */",
        '''    /**
     * Read the whole friends list once, on the Epic `eg1` token.
     *
     * The list is read from `/friends/api/v1/{me}/friends`, the route the game
     * reads, and the summary is the fallback. A failed read gets one more try
     * with a freshly minted `eg1` token; only then does the screen say it failed.
     */
    fun loadFriends() {
        if (_state.value.friendsBusy) return
        val account = Session.accountId() ?: return
        _state.value = _state.value.copy(friendsBusy = true)
        viewModelScope.launch {
            var list = withContext(Dispatchers.IO) {
                readFriends(account) { Session.epicToken() }
            }
            if (list == null) {
                list = withContext(Dispatchers.IO) {
                    readFriends(account) { Session.freshEpicToken() }
                }
            }
            if (list == null) {
                _state.value = _state.value.copy(friendsBusy = false, friendsLoaded = true)
                speak(Friends.READ_FAILED)
                return@launch
            }
            _state.value = _state.value.copy(
                friendsBusy = false,
                friendsLoaded = true,
                friends = list,
                friendResults = filterFriends(list, _state.value.friendQuery)
            )
        }
    }

    private fun readFriends(account: String, token: () -> String?): List<Friend>? {
        val reader = Friends(
            transport = UrlConnectionTransport(),
            accessToken = token,
            accountId = account,
            log = StatusLog::add
        )
        return runCatching { reader.all().takeIf { !reader.lastReadFailed } }.getOrNull()
    }

    /** Filter the list already read: name order, and every friend when blank. */
    internal fun filterFriends(all: List<Friend>, query: String): List<Friend> {
        val wanted = query.trim()
        val kept = if (wanted.isEmpty()) {
            all
        } else {
            all.filter { it.displayName.contains(wanted, ignoreCase = true) }
        }
        return kept.sortedBy { it.displayName.lowercase(Locale.US) }
    }

    /** The party read's token, with no sentence when it is missing. */''',
    ),
])

edit(APP + "ui/MainViewModelShell.kt", [
    (
        '''            Session.retryParty()
            refreshParty()''',
        '''            Session.retryParty()
            loadFriends()
            refreshParty()''',
    ),
])

edit(APP + "ui/ShellScreen.kt", [
    (
        "    val friendQuery: (String) -> Unit = {},",
        '''    val friendQuery: (String) -> Unit = {},
    /** Read the whole friends list again. The search field never sends. */
    val loadFriends: () -> Unit = {},''',
    ),
])

edit(APP + "ui/ShellActionWiring.kt", [
    (
        "    friendQuery = { query -> viewModel.searchFriends(query) },",
        '''    friendQuery = { query -> viewModel.searchFriends(query) },
    loadFriends = { viewModel.loadFriends() },''',
    ),
])

slice_out(
    APP + "ui/PartyChatSections.kt",
    "internal fun LazyListScope.partyFriendSection",
    "internal fun LazyListScope.partyChatSection",
    '''internal fun LazyListScope.partyFriendSection(state: AppState, actions: ShellActions) {
    item {
        Divider(modifier = Modifier.padding(vertical = 4.dp))
        val line = friendsHeading(state.friends.size, state.friendsBusy, state.friendsLoaded)
        Text(
            line,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics {
                heading()
                contentDescription = line
            }
        )
    }
    item {
        OutlinedTextField(
            value = state.friendQuery,
            onValueChange = actions.friendQuery,
            label = { Text("Search your friends") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = "Search the friends list. It filters as you type."
                }
        )
    }
    if (state.friendsBusy) {
        item {
            Text(
                "Reading your friends.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    } else if (!state.friendsLoaded) {
        item {
            Text(
                "The friends list is not read yet. Choose Refresh the friends list.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else if (state.friends.isEmpty()) {
        item {
            Text(
                "Your friends list is empty. Epic sent no friends.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else if (state.friendResults.isEmpty()) {
        item {
            Text(
                "No friend is named \\"${state.friendQuery}\\".",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    items(state.friendResults, key = { "friend-" + it.accountId }) { friend ->
        val spoken = friendLine(friend)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                spoken,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = spoken }
            )
            OutlinedButton(
                onClick = { actions.inviteFriend(friend) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "Invite ${friend.displayName} to your party"
                    }
            ) { Text("Invite") }
            Spacer(Modifier.size(8.dp))
            OutlinedButton(
                onClick = { actions.openWhisper(friend) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "Open a direct message to ${friend.displayName}"
                    }
            ) { Text("Message") }
        }
    }
    item {
        OutlinedButton(
            onClick = actions.loadFriends,
            enabled = !state.friendsBusy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "Refresh the friends list" }
        ) { Text("Refresh the friends list") }
    }
}

/** `Friends, 12`, said before the filter. */
internal fun friendsHeading(count: Int, busy: Boolean, loaded: Boolean): String = when {
    busy && !loaded -> "Friends. Reading your friends."
    !loaded -> "Friends. Not read yet."
    count == 0 -> "Friends, none"
    count == 1 -> "Friends, 1 friend"
    else -> "Friends, $count friends"
}

/** The name, then presence when the friends list said one. */
internal fun friendLine(friend: Friend): String =
    if (friend.presence.isBlank()) friend.displayName
    else "${friend.displayName}, ${friend.presence}"''',
)

edit(APP + "ui/PartyChatSections.kt", [
    (
        "import androidx.compose.ui.unit.dp",
        "import androidx.compose.ui.unit.dp\nimport com.fortnitecloudsync.eosparties.Friend",
    ),
])

edit(APP + "ui/PartyExtras.kt", [
    (
        "    val found: List<Friend> = emptyList(),",
        '''    val all: List<Friend> = emptyList(),
    val found: List<Friend> = emptyList(),''',
    ),
    (
        "            onClick = { asking = true },",
        '''            onClick = {
                asking = true
                viewModel.openList()
            },''',
    ),
    (
        '''        AskToJoinDialog(
            state = state,
            onQuery = viewModel::query,
            onSearch = viewModel::search,
            onAsk = viewModel::ask,
            onClose = { asking = false }
        )''',
        '''        AskToJoinDialog(
            state = state,
            onQuery = viewModel::query,
            onSearch = viewModel::search,
            onRefresh = viewModel::openList,
            onAsk = viewModel::ask,
            onClose = { asking = false }
        )''',
    ),
    (
        "    private fun sentence(error: Throwable, what: String): String {",
        '''    /** Read the whole list once, when the window opens. */
    fun openList() {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, notice = "")
        viewModelScope.launch {
            var list = withContext(Dispatchers.IO) { readList { Session.epicToken() } }
            if (list == null) {
                list = withContext(Dispatchers.IO) { readList { Session.freshEpicToken() } }
            }
            if (list == null) {
                _state.value = _state.value.copy(
                    busy = false, searched = true, all = emptyList(), found = emptyList()
                )
                speak(Friends.READ_FAILED)
                return@launch
            }
            _state.value = _state.value.copy(
                busy = false,
                searched = true,
                all = list,
                found = filtered(list, _state.value.query)
            )
        }
    }

    private fun readList(token: () -> String?): List<Friend>? {
        val reader = Friends(transport, token, accountId(), log = StatusLog::add)
        return runCatching { reader.all().takeIf { !reader.lastReadFailed } }.getOrNull()
    }

    private fun filtered(all: List<Friend>, query: String): List<Friend> {
        val wanted = query.trim()
        val kept = if (wanted.isEmpty()) {
            all
        } else {
            all.filter { it.displayName.contains(wanted, ignoreCase = true) }
        }
        return kept.sortedBy { it.displayName.lowercase() }
    }

    private fun sentence(error: Throwable, what: String): String {''',
    ),
])

slice_out(
    APP + "ui/PartyExtras.kt",
    "    fun query(text: String) {",
    "    /** Ask to join one friend's party. */",
    '''    fun query(text: String) {
        _state.value = _state.value.copy(
            query = text,
            found = filtered(_state.value.all, text)
        )
    }

    /** Filter the list already read. No keystroke sends a request. */
    fun search() {
        _state.value = _state.value.copy(
            searched = true,
            found = filtered(_state.value.all, _state.value.query)
        )
    }''',
)

slice_out(
    APP + "ui/PartyExtras.kt",
    "                OutlinedTextField(\n                    value = state.query,",
    "                if (state.notice.isNotBlank()) {",
    '''                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQuery,
                    label = { Text("Search your friends") },
                    singleLine = true,
                    modifier = Modifier.semantics {
                        contentDescription = "Search the friends list. It filters as you type."
                    }
                )
                if (state.busy) {
                    Text(
                        "Reading your friends.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else if (state.all.isEmpty()) {
                    Text(
                        "Your friends list is empty. Epic sent no friends.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else if (state.found.isEmpty()) {
                    Text(
                        "No friend is named \\"${state.query}\\".",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                state.found.forEach { friend ->
                    val line = friendLine(friend)
                    Button(
                        onClick = { onAsk(friend) },
                        enabled = !state.busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .semantics {
                                contentDescription =
                                    "Ask to join ${friend.displayName}'s party. $line"
                            }
                    ) { Text("Ask to join ${friend.displayName}'s party") }
                }
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !state.busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Refresh the friends list" }
                ) { Text("Refresh the friends list") }
''',
)

edit(APP + "ui/PartyExtras.kt", [
    (
        '''    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onAsk: (Friend) -> Unit,''',
        '''    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    onAsk: (Friend) -> Unit,''',
    ),
])

edit(PROGRESS + "QuestText.kt", [
    (
        "class QuestTextApi(\n    private val transport: PartyTransport,\n    private val baseUrl: String = DEFAULT_BASE_URL,\n    private val userAgent: String = EpicUserAgent.VALUE\n) {",
        "class QuestTextApi(\n    private val transport: PartyTransport,\n    private val baseUrl: String = DEFAULT_BASE_URL,\n    private val userAgent: String = EpicUserAgent.VALUE,\n    /** One line per failed read, with the status and Epic's own code. */\n    private val log: (String) -> Unit = {}\n) {",
    ),
    (
        '''        } catch (e: Exception) {
            listFailed = true
            return false
        }
        if (!response.isSuccess) {
            listFailed = true
            return false
        }
        val parsed = parseAll(response.body) ?: run {
            listFailed = true
            return false
        }''',
        '''        } catch (e: Exception) {
            log("Quest text: the list did not answer.")
            listFailed = true
            return false
        }
        if (!response.isSuccess) {
            val code = PartyException.epicErrorCode(response.body)
            val codePart = if (code.isNullOrBlank()) "" else " [$code]"
            log("Quest text: the list failed (HTTP ${response.status})$codePart.")
            listFailed = true
            return false
        }
        val parsed = parseAll(response.body) ?: run {
            log("Quest text: the list answer carried no quests.")
            listFailed = true
            return false
        }''',
    ),
    (
        "import com.fortnitecloudsync.eosparties.PartyRequest",
        "import com.fortnitecloudsync.eosparties.PartyException\nimport com.fortnitecloudsync.eosparties.PartyRequest",
    ),
])

edit(PROGRESS + "QuestList.kt", [
    (
        '''    val description: String?
        get() {
            val words = text ?: return null
            val objective = words.objectives.values
                .firstOrNull { it.description.isNotBlank() }
                ?.description
            if (!objective.isNullOrBlank()) return objective
            if (words.description.isNotBlank()) return words.description
            return QuestSentence.words(words.name)
        }''',
        '''    val description: String?
        get() = text?.rowText()''',
    ),
    (
        '''    fun entries(
        progress: AthenaProgress?,
        texts: (String) -> QuestText?,
        xp: Map<String, Int>?
    ): List<QuestEntry> {
        val source = progress ?: return emptyList()
        return source.quests.map { quest ->
            val text = texts(quest.templateId)
            val bundle = quest.bundleTemplate(source.bundles)
            QuestEntry(''',
        '''    fun entries(
        progress: AthenaProgress?,
        texts: (String) -> QuestText?,
        xp: Map<String, Int>?,
        log: (String) -> Unit = {},
        dropWithoutText: Boolean = true
    ): List<QuestEntry> {
        val source = progress ?: return emptyList()
        return source.quests.mapNotNull { quest ->
            val text = texts(quest.templateId)
            if (dropWithoutText && text?.rowText().isNullOrBlank()) {
                // No objective, no description and no name: the row would say
                // nothing, so it is left out and its template id goes to the log.
                log("Quest text: no words for ${quest.templateId}, so the quest is left out.")
                return@mapNotNull null
            }
            val bundle = quest.bundleTemplate(source.bundles)
            QuestEntry(''',
    ),
    (
        "object QuestSentence {",
        '''/** Objective text first, then the quest description, then a word-like name. */
fun QuestText.rowText(): String? {
    val objective = objectives.values
        .firstOrNull { it.description.isNotBlank() }
        ?.description
    if (!objective.isNullOrBlank()) return objective
    if (description.isNotBlank()) return description
    return QuestSentence.words(name)
}

/** True when a row can say words after all three places were tried. */
fun QuestText.hasRowText(): Boolean = !rowText().isNullOrBlank()

object QuestSentence {''',
    ),
])

print("apply139b: ok")
