"""1.0.39 edits. Each replacement is exact and counted, so a miss stops the job."""
from pathlib import Path

EOS = "kotlin-core/eosparties/src/main/kotlin/com/fortnitecloudsync/eosparties/"
APP = "app/src/main/java/com/fortnitecloudsync/"


def edit(path, pairs):
    file = Path(path)
    text = file.read_text()
    for old, new in pairs:
        count = text.count(old)
        assert count == 1, f"{path}: {count} matches for {old[:60]!r}"
        text = text.replace(old, new)
    file.write_text(text)


edit(EOS + "Friends.kt", [
    ("import java.util.UUID", "import java.util.Locale\nimport java.util.UUID"),
    (
        "data class Friend(val accountId: String, val displayName: String)",
        '''data class Friend(
    val accountId: String,
    val displayName: String,
    /** `online`, `away` or `offline` when the list said so, else blank. */
    val presence: String = ""
)''',
    ),
    (
        "    private val userAgent: String = EpicUserAgent.VALUE\n) {",
        '''    private val userAgent: String = EpicUserAgent.VALUE,
    /** One line per failed read, with the status and Epic's own code. */
    private val log: (String) -> Unit = {}
) {

    /** True when the last list read did not answer, so empty is not an answer. */
    var lastReadFailed = false
        private set''',
    ),
    (
        '''    /** Every friend of this account. */
    fun all(): List<Friend> {
        val root = readSummary() ?: return emptyList()

        return Json.listOrNull(root["friends"]).orEmpty().mapNotNull { item ->
            val record = Json.mapOrNull(item) ?: return@mapNotNull null
            val id = Json.text(record["accountId"]).orEmpty()
            if (id.isBlank()) return@mapNotNull null
            if (blocked(record)) return@mapNotNull null
            val name = Json.text(record["displayName"])
                ?: Json.text(record["alias"])
                ?: ""
            Friend(id, name)
        }
    }''',
        '''    /**
     * Every friend of this account, from the list route the game reads.
     *
     * The summary is the fallback. Its entries carry no presence, so a friend
     * from the summary is said by name only.
     */
    fun all(): List<Friend> {
        lastReadFailed = false
        readFriendList()?.let { return it }
        val root = readSummary() ?: return emptyList()
        return friendsIn(root["friends"])
    }

    /** The list route: a bare list, with presence when Epic sends it. */
    private fun readFriendList(): List<Friend>? {
        val token = tokenOrThrow(READING)
        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = friendsListUrl(),
                    headers = headers(token),
                    body = null
                )
            )
        } catch (e: Exception) {
            fail(READING, null, null)
            return null
        }
        if (!response.isSuccess) {
            fail(READING, response.status, PartyException.epicErrorCode(response.body))
            return null
        }
        val list = runCatching { Json.listOrNull(Json.parse(response.body)) }.getOrNull()
            ?: return null
        return friendsIn(list)
    }

    /** The friends in a list answer, with presence when an entry carries it. */
    private fun friendsIn(items: Any?): List<Friend> =
        Json.listOrNull(items).orEmpty().mapNotNull { item ->
            val record = Json.mapOrNull(item) ?: return@mapNotNull null
            val id = Json.text(record["accountId"]).orEmpty()
            if (id.isBlank()) return@mapNotNull null
            if (blocked(record)) return@mapNotNull null
            val name = Json.text(record["displayName"])
                ?: Json.text(record["alias"])
                ?: ""
            Friend(id, name, presence(record))
        }

    /** `online`, `away` or `offline`, only when the entry says one of them. */
    private fun presence(record: Map<String, Any?>): String {
        val raw = (Json.text(record["status"]) ?: Json.text(record["presence"])).orEmpty()
        return when (raw.trim().lowercase(Locale.US)) {
            "online" -> "online"
            "away" -> "away"
            "offline" -> "offline"
            else -> ""
        }
    }

    /** One log line: the step, the status and Epic's own code. */
    private fun fail(step: String, status: Int?, code: String?) {
        lastReadFailed = true
        val statusPart = if (status == null) "no answer" else "HTTP $status"
        val codePart = if (code.isNullOrBlank()) "" else " [$code]"
        log("Friends: $step failed ($statusPart)$codePart.")
    }''',
    ),
    (
        '''    /** A failed read says which list could not be read, not that a write failed. */
    private fun readSentence(status: Int, what: String = "friend list"): String = when (status) {
        401, 403 -> "Epic refused the $what. Sign in again."
        404 -> "Epic could not find your $what."
        429 -> "Epic is busy. Try again in a moment."
        in 500..599 -> "Epic had a problem with the $what. Try again in a moment."
        else -> "The $what could not be read. Epic sent code $status."
    }''',
        '''    /**
     * A failed read says plainly that the list did not load and that it will try
     * again. No sign-in line: the friends list uses the Epic token, which works.
     */
    private fun readSentence(status: Int, what: String = "friend list"): String = READ_FAILED''',
    ),
    (
        "    private fun incomingUrl(): String =",
        '''    private fun friendsListUrl(): String =
        friendsBaseUrl.trimEnd('/') + "/friends/api/v1/" +
            PartyJson.encode(accountId) + "/friends"

    private fun incomingUrl(): String =''',
    ),
    (
        '''        /** Enough to read out, few enough to tap without scrolling for long. */
        const val MAX_RESULTS = 10''',
        '''        /** Enough to read out, few enough to tap without scrolling for long. */
        const val MAX_RESULTS = 10

        /** Said when the friends list did not answer. The app tries again once. */
        const val READ_FAILED = "The friends list did not load. It will try again."''',
    ),
])

edit(EOS + "PartyException.kt", [
    (
        '''        const val PARTY_LINK_REFUSED =
            "The party service did not accept the party link. It will try again."''',
        '''        const val PARTY_LINK_REFUSED =
            "The party service did not accept the party link. It will try again."

        /**
         * The party service kept refusing after a fresh token. The line says what
         * still works, because friends and quests never use the party token.
         */
        const val PARTY_UNAVAILABLE =
            "The party service is not answering. Friends and quests still work."''',
    ),
])

edit(EOS + "FetchPartyState.kt", [
    (
        '''                PartyException.PARTY_LINK_REFUSED
            } else {
                "I could not load your party."
            }''',
        '''                PartyException.PARTY_UNAVAILABLE
            } else {
                PartyException.PARTY_UNAVAILABLE
            }''',
    ),
    (
        '''                PartyException.PARTY_LINK_REFUSED
            } else {
                "I could not load that party."
            }''',
        '''                PartyException.PARTY_UNAVAILABLE
            } else {
                PartyException.PARTY_UNAVAILABLE
            }''',
    ),
])

edit(EOS + "EosPartyApi.kt", [
    (
        '''                    "Party call: $operation was refused (HTTP ${response.status})" +
                        epicCode(response) + ". Trying once more with a fresh party token."''',
        '''                    "Party call: $operation ($method $path) was refused " +
                        "(HTTP ${response.status})" + epicCode(response) +
                        ". Trying once more with a fresh party token."''',
    ),
    (
        '''                "Party call: $operation failed (HTTP ${response.status})" +
                    epicCode(response) + "."''',
        '''                "Party call: $operation ($method $path) failed " +
                    "(HTTP ${response.status})" + epicCode(response) + "."''',
    ),
])

edit(APP + "data/token/SessionKeeper.kt", [
    (
        "        const val PARTY_REFUSED = PartyException.PARTY_LINK_REFUSED",
        "        const val PARTY_REFUSED = PartyException.PARTY_UNAVAILABLE",
    ),
    (
        "    fun renewPartyToken(): String? = synchronized(partyLock) {",
        '''    /**
     * A fresh Epic `eg1` token now, for a service that refused the saved one.
     * The device key renews it first, so no browser and no code are needed.
     */
    fun freshEpicToken(): String? = synchronized(partyLock) {
        val saved = store.read() ?: return null
        store.write(saved.copy(epicExpiresAtMs = 0L))
        epicToken()
    }

    fun renewPartyToken(): String? = synchronized(partyLock) {''',
    ),
])

edit(APP + "data/Session.kt", [
    (
        "    /** The EAS token the party and chat services accept. */",
        '''    /** A fresh `eg1` token now, for a service that refused the saved one. */
    fun freshEpicToken(): String? = keeper?.freshEpicToken()

    /** The EAS token the party and chat services accept. */''',
    ),
])

edit(APP + "data/StatusLine.kt", [
    (
        "import com.fortnitecloudsync.eosparties.PartyState",
        "import com.fortnitecloudsync.eosparties.PartyState\nimport java.util.Locale",
    ),
    (
        '''        val named = code?.let { describe(it) }
        val modeName = named?.first ?: usual.modeName
        val size = party.members.size.takeIf { it > 0 }
            ?: party.memberIds.size.takeIf { it > 0 }
            ?: 1
        val teamWord = named?.second
            ?: if (code != null) teamFromSize(size) else usual.teamWord
        val fill = fillSetting(party, selfAccountId) ?: usual.fill''',
        '''        val named = code?.let { describe(it) }
        val size = party.members.size.takeIf { it > 0 }
            ?: party.memberIds.size.takeIf { it > 0 }
            ?: 1
        // The mode comes from the party's playlist and from nowhere else. A party
        // that names no known playlist says so, instead of a remembered mode.
        val teamWord = named?.second ?: if (named != null) teamFromSize(size) else ""
        val fill = fillSetting(party, selfAccountId) ?: usual.fill''',
    ),
    (
        '''        return when (wording) {
            Wording.SHORT ->
                "$modeName, $teamWord, ${fillWord(fill)}. ${partyWord(size)}. $leader"
            Wording.FRIENDLY ->
                "You are in $modeName, $teamWord, ${fillWord(fill)}. " +
                    "${partyWord(size)}. $leader"
        }''',
        '''        val mode = modeLabel(named?.first, teamWord)
        return when (wording) {
            Wording.SHORT ->
                "$mode ${fillWord(fill)}. ${partyWord(size)}. $leader"
            Wording.FRIENDLY ->
                "You are in a party. $mode ${fillWord(fill)}. " +
                    "${partyWord(size)}. $leader"
        }''',
    ),
    (
        '''    /** The line when there is no party. */
    fun noParty(usual: UsualMode, wording: Wording = Wording.SHORT): String = when (wording) {
        Wording.SHORT ->
            "No party. Your usual mode is ${usual.modeName}, ${usual.teamWord}, ${fillWord(usual.fill)}."
        Wording.FRIENDLY ->
            "You are not in a party. Your usual mode is " +
                "${usual.modeName}, ${usual.teamWord}, ${fillWord(usual.fill)}."
    }''',
        '''    /**
     * The line when there is no party. No mode is said, because the party is the
     * only place a mode comes from.
     */
    fun noParty(usual: UsualMode, wording: Wording = Wording.SHORT): String =
        "Mode, not in a party."

    /** `Mode, Zero Build Solos.` A party that names no known playlist says so. */
    fun modeLabel(modeName: String?, teamWord: String?): String {
        val team = teamPlural(teamWord)
        return when {
            modeName.isNullOrBlank() -> "Mode, not known from the party."
            team.isNullOrBlank() -> "Mode, $modeName."
            else -> "Mode, $modeName $team."
        }
    }

    /** `solo` -> `Solos`, for the plain label the screen says. */
    fun teamPlural(teamKey: String?): String? = when (teamKey.orEmpty().lowercase(Locale.US)) {
        "solo" -> "Solos"
        "duo" -> "Duos"
        "trio" -> "Trios"
        "squad" -> "Squads"
        else -> null
    }''',
    ),
])

edit(APP + "data/PresenceController.kt", [
    ('val mode: String = "Unknown mode",', 'val mode: String = "not in a party",'),
])

edit(APP + "ui/PresenceTabScreen.kt", [
    (
        '''            "Mode. ${state.mode}",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { contentDescription = "Mode. ${state.mode}" }''',
        '''            "Mode, ${state.mode}",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { contentDescription = "Mode, ${state.mode}" }''',
    ),
])

print("apply139: ok")
