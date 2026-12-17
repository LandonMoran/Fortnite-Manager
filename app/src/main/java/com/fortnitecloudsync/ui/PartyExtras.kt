package com.fortnitecloudsync.ui

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fortnitecloudsync.data.FriendFilter
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.eosparties.EosPartyApi
import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.eosparties.FriendRequest
import com.fortnitecloudsync.eosparties.Friends
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.RequestToJoinParty
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the two extra Party buttons know right now. */
data class PartyExtrasState(
    val busy: Boolean = false,
    val query: String = "",
    val all: List<Friend> = emptyList(),
    val found: List<Friend> = emptyList(),
    val searched: Boolean = false,
    /** True once a read has worked, so an empty list is a real answer. */
    val loaded: Boolean = false,
    /** True when the last read failed. It is never drawn as an empty list. */
    val failed: Boolean = false,
    val requests: List<FriendRequest> = emptyList(),
    val requestsRead: Boolean = false,
    val notice: String = "",
    val noticeId: Long = 0L
)

/**
 * The two party calls that had no screen: ask to join a friend's party, and read
 * the friend requests the friends service lists for you.
 *
 * The friends summary holds the friend list. The requests come from their own
 * route, `GET /friends/api/v1/{me}/incoming`. Requesting to join goes to the
 * player, not to a party id, exactly as `RequestToJoinParty.send` sends it.
 * A friend request is answered with the friends service's own POST or DELETE,
 * the two calls `Friends.accept` and `Friends.decline` send. The button says the
 * player's name, and the result is one short sentence.
 */
class PartyExtrasViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(PartyExtrasState())
    val state: StateFlow<PartyExtrasState> = _state.asStateFlow()

    private val transport = UrlConnectionTransport()
    private var generation = 0L
    private var noticeSeq = 0L
    private enum class BusyOperation { ASK, REQUESTS, RESPOND, LIST }
    private var busyOperation: BusyOperation? = null
    private var requestsLoadPending = false
    private var listLoadPending = false

    /** True only while the app is in front. A late result behind another app is dropped. */
    @Volatile private var inFront = false

    /** Bumped on every pause, so an operation that overlapped a pause drops its result. */
    @Volatile private var pauseEpoch = 0L

    fun onForeground() {
        inFront = true
        // A requests or list load dropped by pause runs again now that the app is in front.
        if (!_state.value.busy) {
            if (requestsLoadPending) {
                requestsLoadPending = false
                startRequestsLoad()
            }
            if (!_state.value.busy) drainPendingRequestsLoad()
        }
    }

    fun onBackground() {
        inFront = false
        pauseEpoch += 1
    }

    private fun live(gen: Long, pauseAtStart: Long): Boolean =
        gen == generation && inFront && pauseEpoch == pauseAtStart

    /** Sign-out or account change: forget the last account's friends and requests. */
    fun reset() {
        generation += 1
        busyOperation = null
        requestsLoadPending = false
        listLoadPending = false
        _state.value = PartyExtrasState()
    }

    private fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
    }

    private fun clearNotice() {
        if (_state.value.notice.isBlank()) return
        noticeSeq += 1
        _state.value = _state.value.copy(notice = "", noticeId = noticeSeq)
    }

    fun query(text: String) {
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
    }

    /** Ask to join one friend's party. */
    fun ask(friend: Friend) {
        if (_state.value.busy || !inFront) return
        val gen = generation
        val pauseAtStart = pauseEpoch
        busyOperation = BusyOperation.ASK
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val account = accountId()
                    val token = Session.partyToken()
                        ?: throw PartyException.fromMessage(
                            "the request to join",
                            null,
                            Session.partyFailureSentence()
                                ?: Session.lastFailureSentence()
                                ?: "Not signed in to Epic. Sign in to Epic first."
                        )
                    RequestToJoinParty(
                        EosPartyApi(
                            transport = transport,
                            accessToken = { token },
                            selfAccountId = account,
                            renewToken = { Session.renewPartyToken() },
                            log = { line -> if (gen == generation) StatusLog.add(line) }
                        )
                    ).send(friend.accountId)
                }
            }
            if (gen != generation) return@launch
            if (!live(gen, pauseAtStart)) {
                clearBusyAfterPause(BusyOperation.ASK)
                return@launch
            }
            busyOperation = null
            _state.value = _state.value.copy(busy = false)
            result.onSuccess { response ->
                val name = friendName(friend)
                speak(
                    if (response.status == 409) {
                        "You already asked to join $name."
                    } else {
                        "You asked to join $name's party."
                    }
                )
            }
            result.onFailure { error ->
                speak(joinSentence(error, friendName(friend)))
            }
            if (gen == generation) drainPendingRequestsLoad()
        }
    }

    /**
     * Read the friend requests from the route that lists them. If another
     * request is still running, clear the stale notice and wait for it to end.
     */
    fun loadRequests() {
        if (!inFront) return
        clearNotice()
        if (_state.value.busy) {
            // A requests load that is already running speaks the fresh count once.
            // Only another operation needs a requests load queued after it.
            if (busyOperation != BusyOperation.REQUESTS) requestsLoadPending = true
            return
        }
        requestsLoadPending = false
        startRequestsLoad()
    }

    private fun startRequestsLoad() {
        val gen = generation
        val pauseAtStart = pauseEpoch
        busyOperation = BusyOperation.REQUESTS
        // A new read has not answered yet, even if an older read once did.
        _state.value = _state.value.copy(busy = true, requestsRead = false)
        viewModelScope.launch {
            var result = withContext(Dispatchers.IO) {
                runCatching {
                    Friends(transport, { Session.epicToken() }, accountId()).requests()
                }
            }
            if (gen != generation) return@launch
            if (!live(gen, pauseAtStart)) {
                clearBusyAfterPause(BusyOperation.REQUESTS)
                return@launch
            }
            if (result.isFailure && (result.exceptionOrNull() as? PartyException)?.status == 401) {
                result = withContext(Dispatchers.IO) {
                    runCatching {
                        Friends(transport, { Session.freshEpicToken() }, accountId()).requests()
                    }
                }
            }
            if (gen != generation) return@launch
            if (!live(gen, pauseAtStart)) {
                clearBusyAfterPause(BusyOperation.REQUESTS)
                return@launch
            }
            busyOperation = null
            _state.value = _state.value.copy(busy = false)
            result.onSuccess { requests ->
                _state.value = _state.value.copy(requests = requests, requestsRead = true)
                speak(
                    when (requests.size) {
                        0 -> "Friend requests. None."
                        1 -> "Friend requests. One."
                        else -> "Friend requests. ${requests.size}."
                    }
                )
            }
            result.onFailure { error ->
                _state.value = _state.value.copy(requests = emptyList())
                speak(sentence(error, "friend requests"))
            }
            if (gen == generation) drainPendingRequestsLoad()
        }
    }

    private fun drainPendingRequestsLoad() {
        if (_state.value.busy) return
        if (requestsLoadPending) {
            requestsLoadPending = false
            // The stale notice was cleared when the window opened. Keep any new
            // result from the action that just ended, then load the requests.
            startRequestsLoad()
            return
        }
        if (listLoadPending) {
            listLoadPending = false
            startListLoad()
        }
    }

    /** Accept one request. Nothing is said to have worked until the reply says so. */
    fun accept(request: FriendRequest) = respond(request, accept = true)

    /** Decline one request. A 404 also leaves no request, so it counts as declined. */
    fun decline(request: FriendRequest) = respond(request, accept = false)

    private fun respond(request: FriendRequest, accept: Boolean) {
        if (_state.value.busy || !inFront) return
        val gen = generation
        val pauseAtStart = pauseEpoch
        busyOperation = BusyOperation.RESPOND
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch {
            var result = withContext(Dispatchers.IO) {
                runCatching {
                    val operation =
                        if (accept) "accepting the friend request" else "declining the friend request"
                    val token = Session.epicToken()
                        ?: throw PartyException.fromMessage(
                            operation,
                            null,
                            Session.lastFailureSentence()
                                ?: "Not signed in to Epic. Sign in to Epic first."
                        )
                    val friends = Friends(transport, { token }, accountId())
                    if (accept) friends.accept(request) else friends.decline(request)
                }
            }
            if (gen != generation) return@launch
            if (!live(gen, pauseAtStart)) {
                clearBusyAfterPause(BusyOperation.RESPOND)
                return@launch
            }
            if (result.isFailure && (result.exceptionOrNull() as? PartyException)?.status == 401) {
                result = withContext(Dispatchers.IO) {
                    runCatching {
                        val operation =
                            if (accept) "accepting the friend request" else "declining the friend request"
                        val fresh = Session.freshEpicToken()
                            ?: throw PartyException.fromMessage(
                                operation,
                                null,
                                Session.lastFailureSentence()
                                    ?: "Not signed in to Epic. Sign in to Epic first."
                            )
                        val friends = Friends(transport, { fresh }, accountId())
                        if (accept) friends.accept(request) else friends.decline(request)
                    }
                }
            }
            if (gen != generation) return@launch
            if (!live(gen, pauseAtStart)) {
                clearBusyAfterPause(BusyOperation.RESPOND)
                return@launch
            }
            result.onSuccess {
                _state.value = _state.value.copy(
                    requests = _state.value.requests.filterNot {
                        it.accountId == request.accountId
                    }
                )
                speak(if (accept) "Friend request accepted." else "Friend request declined.")
            }
            result.onFailure { error ->
                speak(friendSentence(error, accept))
            }
            // Stay busy until the follow-up list read finishes, so no other
            // load can start and be overwritten by this older reply.
            if (result.isSuccess && accept) {
                var read = withContext(Dispatchers.IO) {
                    runCatching { readList { Session.epicToken() } }.getOrNull()
                }
                if (gen != generation) return@launch
                if (!live(gen, pauseAtStart)) {
                    clearBusyAfterPause(BusyOperation.RESPOND)
                    return@launch
                }
                if (read?.first == null && read?.second == 401) {
                    read = withContext(Dispatchers.IO) {
                        runCatching { readList { Session.freshEpicToken() } }.getOrNull()
                    }
                }
                if (gen != generation) return@launch
                if (!live(gen, pauseAtStart)) {
                    clearBusyAfterPause(BusyOperation.RESPOND)
                    return@launch
                }
                val list = read?.first
                if (list != null) {
                    _state.value = _state.value.copy(
                        failed = false,
                        loaded = true,
                        all = list,
                        found = filtered(list, _state.value.query)
                    )
                }
            }
            if (gen != generation) return@launch
            busyOperation = null
            _state.value = _state.value.copy(busy = false)
            if (gen == generation) drainPendingRequestsLoad()
        }
    }

    private fun friendSentence(error: Throwable, accept: Boolean): String {
        val party = error as? PartyException
        return party?.speakable ?: if (accept) {
            "Epic did not accept the friend request. Check your connection, then try again."
        } else {
            "Epic did not decline the friend request. Check your connection, then try again."
        }
    }

    /** A paused operation clears its busy mark, but never writes a stale result or notice. */
    private fun clearBusyAfterPause(operation: BusyOperation) {
        if (busyOperation == operation) busyOperation = null
        if (busyOperation == null && _state.value.busy) {
            _state.value = _state.value.copy(busy = false)
        }
        // A load dropped by pause was never read: run it again on resume.
        if (operation == BusyOperation.REQUESTS) requestsLoadPending = true
        if (operation == BusyOperation.LIST) listLoadPending = true
        // A pause and resume can both happen while the old load was in flight.
        // In that case the app is already in front, so run the queued read now.
        if (inFront && !_state.value.busy) drainPendingRequestsLoad()
    }

    private fun accountId(): String =
        Session.accountId() ?: throw PartyException.fromMessage(
            "reading your friends",
            null,
            "Not signed in to Epic. Sign in to Epic first."
        )

    private fun joinSentence(error: Throwable, name: String): String {
        val party = error as? PartyException
        return when {
            party?.status == 404 -> "$name is not in a party that you can join."
            party?.status == 409 -> "You already asked to join $name."
            party != null -> party.speakable
            else -> "The request to join $name's party was not sent. " +
                "Check your connection, then try again."
        }
    }

    /** Read the whole list once, when the window opens. */
    fun openList() {
        if (!inFront) return
        clearNotice()
        if (_state.value.busy) {
            // Ask-to-join opened during another action: run the list read as soon
            // as that action ends, instead of leaving the window unread.
            if (busyOperation != BusyOperation.LIST) listLoadPending = true
            return
        }
        listLoadPending = false
        startListLoad()
    }

    private fun startListLoad() {
        val gen = generation
        val pauseAtStart = pauseEpoch
        busyOperation = BusyOperation.LIST
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch {
            var read = withContext(Dispatchers.IO) {
                runCatching { readList { Session.epicToken() } }.getOrNull()
            }
            if (gen != generation) return@launch
            if (!live(gen, pauseAtStart)) {
                clearBusyAfterPause(BusyOperation.LIST)
                return@launch
            }
            // Only a refused token (401) gets one more try, never a 403 or a
            // connection failure.
            if (read?.first == null && read?.second == 401) {
                read = withContext(Dispatchers.IO) {
                    runCatching { readList { Session.freshEpicToken() } }.getOrNull()
                }
            }
            if (gen != generation) return@launch
            if (!live(gen, pauseAtStart)) {
                clearBusyAfterPause(BusyOperation.LIST)
                return@launch
            }
            val list = read?.first
            if (list == null) {
                // A failed read is never an empty list or the last account's list:
                // nothing can be tapped, and the window says the read failed.
                busyOperation = null
                _state.value = _state.value.copy(
                    busy = false,
                    searched = true,
                    failed = true,
                    loaded = false,
                    all = emptyList(),
                    found = emptyList()
                )
                speak(Friends.READ_FAILED)
                if (gen == generation) drainPendingRequestsLoad()
                return@launch
            }
            clearNotice()
            busyOperation = null
            _state.value = _state.value.copy(
                busy = false,
                searched = true,
                failed = false,
                loaded = true,
                all = list,
                found = filtered(list, _state.value.query)
            )
            if (gen == generation) drainPendingRequestsLoad()
        }
    }

    private fun readList(token: () -> String?): Pair<List<Friend>?, Int?> {
        val gen = generation
        var status: Int? = null
        val list = runCatching {
            val reader = Friends(transport, token, accountId(), log = { line -> if (gen == generation) StatusLog.add(line) })
            val friends = reader.all()
            status = reader.lastReadStatus
            friends.takeIf { !reader.lastReadFailed }
        }.getOrNull()
        return list to status
    }

    private fun filtered(all: List<Friend>, query: String): List<Friend> =
        FriendFilter.of(all, query)

    private fun sentence(error: Throwable, what: String): String {
        val party = error as? PartyException
        return party?.speakable
            ?: "Your $what could not be read. Check your connection, then try again."
    }
}

/**
 * Two plain buttons on the Party tab. One asks to join a friend; the other reads
 * the friend requests. Each opens its own dialog, so the tab stays short.
 */
@Composable
internal fun PartyExtrasBar() {
    val viewModel: PartyExtrasViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    var requests by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onForeground()
                Lifecycle.Event.ON_PAUSE -> viewModel.onBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onBackground()
        }
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        OutlinedButton(
            onClick = {
                asking = true
                viewModel.openList()
            },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "Ask to join a friend's party" }
        ) { Text("Ask to join a friend's party") }
        OutlinedButton(
            onClick = {
                requests = true
                viewModel.loadRequests()
            },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = "Read the friend requests you received"
                }
        ) { Text("Read the friend requests you received") }
    }

    if (asking) {
        AskToJoinDialog(
            state = state,
            onQuery = viewModel::query,
            onSearch = viewModel::search,
            onRefresh = viewModel::openList,
            onAsk = viewModel::ask,
            onClose = { asking = false }
        )
    }
    if (requests) {
        FriendRequestsDialog(
            state = state,
            onAccept = viewModel::accept,
            onDecline = viewModel::decline,
            onClose = { requests = false }
        )
    }
}

@Composable
private fun AskToJoinDialog(
    state: PartyExtrasState,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    onAsk: (Friend) -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Ask to join a friend's party") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .heightIn(max = 400.dp)
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQuery,
                    label = { Text("Search your friends") },
                    singleLine = true,
                    modifier = Modifier.semantics {
                        contentDescription = "Search the friends list. It filters as you type."
                    }
                )
                // One line, from one place. A failed read says it failed and
                // never that his friends list is empty.
                val friendsLine = askToJoinLine(
                    busy = state.busy,
                    failed = state.failed,
                    loaded = state.loaded,
                    count = state.all.size,
                    found = state.found.size,
                    query = state.query
                )
                if (friendsLine != null) {
                    Text(
                        friendsLine,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { contentDescription = friendsLine }
                    )
                }
                state.found.forEach { friend ->
                    // One label: the name, the status, then the one call it sends.
                    val name = friendName(friend)
                    val line = "Ask to join $name's party. " +
                        friendStatus(friend) + " This sends one request to $name."
                    Button(
                        onClick = { onAsk(friend) },
                        enabled = !state.busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = line }
                    ) {
                        Text(
                            "Ask to join $name's party",
                            modifier = Modifier.clearAndSetSemantics {}
                        )
                    }
                }
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !state.busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Refresh the friends list" }
                ) { Text("Refresh the friends list") }


                if (state.notice.isNotBlank()) {
                    // The result of the request is a live region, as it is in the
                    // friend requests window. Without it the answer was drawn and
                    // never spoken, so the press ended in silence. The key makes a
                    // repeated identical sentence a new node, so TalkBack says it again.
                    key(state.noticeId) {
                        Text(
                            state.notice,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics {
                                contentDescription = state.notice
                                liveRegion = LiveRegionMode.Assertive
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onClose,
                modifier = Modifier.semantics {
                    contentDescription = "Close the ask-to-join window"
                }
            ) { Text("Close the ask-to-join window") }
        }
    )
}

@Composable
private fun FriendRequestsDialog(
    state: PartyExtrasState,
    onAccept: (FriendRequest) -> Unit,
    onDecline: (FriendRequest) -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Friend requests you received") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .heightIn(max = 400.dp)
            ) {
                if (state.busy) {
                    Text(
                        "Talking to Epic now.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else if (state.requests.isEmpty()) {
                    // An empty answer is said once, by the notice below. Only a
                    // finished read can say there are none; a window whose load did
                    // not finish says it is not read yet.
                    if (state.notice.isBlank()) {
                        Text(
                            friendRequestsNoneLine(state.requestsRead),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    state.requests.forEach { request ->
                        val name = request.displayName.ifBlank { "a player" }
                        val line = "$name asks to be your friend."
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                line,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.semantics { contentDescription = line }
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onAccept(request) },
                                    enabled = !state.busy,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .semantics {
                                            contentDescription =
                                                "Accept friend request from $name"
                                        }
                                ) { Text("Accept") }
                                OutlinedButton(
                                    onClick = { onDecline(request) },
                                    enabled = !state.busy,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .semantics {
                                            contentDescription =
                                                "Decline friend request from $name"
                                        }
                                ) { Text("Decline") }
                            }
                        }
                    }
                }
                if (state.notice.isNotBlank()) {
                    key(state.noticeId) {
                        Text(
                            state.notice,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics {
                                contentDescription = state.notice
                                liveRegion = LiveRegionMode.Assertive
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onClose,
                modifier = Modifier.semantics {
                    contentDescription = "Close the friend requests window"
                }
            ) { Text("Close the friend requests window") }
        }
    )
}

/**
 * The one line the Ask-to-join window draws about his friends.
 *
 * A failed read is never drawn as an empty list: it says the read failed, and the
 * list he saw last stays under it. Null means the window draws the friends it has.
 * He is blind, so this sentence is what he hears.
 */
internal fun friendRequestsNoneLine(requestsRead: Boolean): String =
    if (requestsRead) {
        "Friend requests. None."
    } else {
        "The friend requests are not read yet. Close this window and open it again."
    }

internal fun askToJoinLine(
    busy: Boolean,
    failed: Boolean,
    loaded: Boolean,
    count: Int,
    found: Int,
    query: String
): String? = when {
    busy -> "Reading your friends."
    failed -> Friends.READ_FAILED
    !loaded -> "The friends list is not read yet. Choose Refresh the friends list."
    count == 0 -> "Your friends list is empty. Epic sent no friends."
    found == 0 -> "No friend is named \"$query\"."
    else -> null
}
