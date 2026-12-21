package com.fortnitecloudsync.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.AppBackend
import com.fortnitecloudsync.data.AppSettings
import com.fortnitecloudsync.data.AppSettingsStore
import com.fortnitecloudsync.data.AuthRepository
import com.fortnitecloudsync.data.CloudStorageRepository
import com.fortnitecloudsync.data.DownloadSaver
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.IslandLaunchPrivacy
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.PartyChanges
import com.fortnitecloudsync.data.PartyPrivacy
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.StatusCache
import com.fortnitecloudsync.data.TeamSize
import com.fortnitecloudsync.data.UsualMode
import com.fortnitecloudsync.data.Wording
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SignInProof
import com.fortnitecloudsync.data.model.FortniteSetting
import com.fortnitecloudsync.data.model.SettingsGroup
import com.fortnitecloudsync.data.model.SettingsTab
import com.fortnitecloud.discovery.CreativeIsland
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloudsync.eosparties.AcceptPartyInvite
import com.fortnitecloudsync.eosparties.EosPartyApi
import com.fortnitecloudsync.eosparties.FetchPartyState
import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.eosparties.Friends
import com.fortnitecloudsync.eosparties.InvitePartyMember
import com.fortnitecloudsync.eosparties.KickPartyMember
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.PartyInvite
import com.fortnitecloudsync.eosparties.PartyJoinRequest
import com.fortnitecloudsync.eosparties.PartyState
import com.fortnitecloudsync.eosparties.PromotePartyMember
import com.fortnitecloudsync.eosparties.RequestToJoinParty
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.partysocial.ChatApi
import com.fortnitecloudsync.partysocial.ChatException
import com.fortnitecloudsync.partysocial.ChatKey
import com.fortnitecloudsync.partysocial.ChatKeyStore
import com.fortnitecloudsync.partysocial.ChatMessage
import com.fortnitecloudsync.partysocial.EpicChat
import com.fortnitecloudsync.partysocial.Whisper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The whole screen state, and the small types it holds. */

/** One member, as the Party tab speaks them. */
data class PartyMemberLine(
    val accountId: String,
    val name: String,
    val role: String,
    val platform: String
)

/**
 * The facts one party read puts on screen, built in one place.
 *
 * The Party tab's own read and the 15 second watch both use this, so the status
 * line, the member rows and the role can never come from two different reads.
 */
data class PartyScreenFacts(
    val statusLine: String,
    val members: List<PartyMemberLine>,
    val isLeader: Boolean,
    val leaderKnown: Boolean,
    val partyId: String,
    val chatConversationId: String,
    /** The union count of memberIds and members, or null when no player was named. */
    val partyCount: Int? = null
) {
    companion object {

        fun of(
            state: PartyState,
            account: String,
            usual: UsualMode,
            wording: Wording
        ): PartyScreenFacts {
            val party = state.party
            val leader = party?.leaderId.orEmpty()
            // One count for every screen: the union of member records and member ids,
            // so a record that names a player in only one list is still counted once.
            val records = party?.members.orEmpty()
            val recordAccounts = records.map { it.accountId }.filter { it.isNotBlank() }.distinct()
            val idAccounts = party?.memberIds.orEmpty().filter { it.isNotBlank() }
            val accounts = (recordAccounts + idAccounts).distinct()
            val memberLines = accounts.map { accountId ->
                val member = records.firstOrNull { it.accountId == accountId }
                PartyMemberLine(
                    accountId = accountId,
                    name = member?.displayName?.ifBlank { "Player " + accountId.takeLast(4) }
                        ?: ("Player " + accountId.takeLast(4)),
                    // A role is said only when the record named the leader. A
                    // party whose leader is not known has no "member" role to
                    // claim either.
                    role = when {
                        leader.isBlank() -> ""
                        accountId == leader -> "leader"
                        else -> "member"
                    },
                    platform = member?.let { PartyStatusLine.platform(it) } ?: "Unknown platform"
                )
            }
            return PartyScreenFacts(
                statusLine = PartyStatusLine.text(state, account, usual, wording),
                // The same account twice is one player: a repeated record made the
                // party size too big and said one player twice.
                members = memberLines,
                isLeader = leader.isNotBlank() && leader == account,
                leaderKnown = leader.isNotBlank(),
                partyId = party?.id.orEmpty(),
                chatConversationId = party?.chatConversationId.orEmpty(),
                partyCount = party?.let { PartyStatusLine.partySize(it) }
            )
        }
    }
}

/** The words a team size is said with, and the party facts Home reads. */
object PartyWords {

    /** `Solo` reads as `Solo`, and every other size takes its plural, as in `Solos`. */
    fun teamPlural(team: String): String = when (team.trim().lowercase(Locale.US)) {
        "solo" -> "Solo"
        "duo" -> "Duos"
        "trio" -> "Trios"
        "squad", "squads" -> "Squads"
        else -> team.trim()
    }

    /** One team size, as a full word he can hear, never a letter. */
    fun teamWord(team: String): String = when (team.trim().lowercase(Locale.US)) {
        "solo" -> "Solo"
        "duo" -> "Duo"
        "trio" -> "Trio"
        "squad", "squads" -> "Squads"
        else -> team.trim()
    }
}

/** The two groups at the top of the Settings tab. */
enum class SettingsPane { CHOICE, MODE, FORTNITE, APP, LOG }

/**
 * A switch he asked for, held until he confirms it. The code and the name are the
 * ones the Fortnite reply gave for the row he picked.
 */
data class PendingSwitch(
    val code: String,
    val name: String,
    val teamKey: String,
    val spoken: String
)

/** Where a chat goes: the party, or one friend. */
data class ChatTarget(val title: String, val conversationId: String?, val friendId: String?)

/** One line of a chat, with the name TalkBack says. */
data class ChatLine(val id: String, val sender: String, val text: String, val mine: Boolean)

/** The chat key, kept in the app's own files so it survives a launch. */
internal class FileChatKeyStore(context: Context) : ChatKeyStore {
    private val file = File(context.filesDir, "chat-key.json")
    override fun read(): String? = runCatching { file.readText() }.getOrNull()
    override fun write(json: String) {
        runCatching { file.writeText(json) }
    }
    override fun clear() {
        runCatching { file.delete() }
    }
}

data class AppState(
    val isAuthenticated: Boolean = false,
    /** The signed-in Epic account id, or empty when signed out. */
    val accountId: String = "",
    val isLoading: Boolean = false,
    /** True only while a settings file list, open, apply, discard or save runs. */
    val settingsBusy: Boolean = false,
    /** Why the last sign-in attempt failed, for the sign-in screen to show. */
    val signInError: String? = null,
    /** True when a saved sign-in exists and the last saved check did not answer. */
    val savedSignInRetry: Boolean = false,
    /** True while the saved sign-in check runs again after a tap. */
    val savedSignInChecking: Boolean = false,
    /** The first launch proof, kept so the gate does not prove the sign-in again. */
    val sessionProof: SignInProof? = null,
    /** True while sign-out is clearing the saved tokens and backups on disk. */
    val signingOut: Boolean = false,
    val cloudFiles: List<CloudFile> = emptyList(),
    val statusMessages: List<String> = emptyList(),
    val settingsLoaded: Boolean = false,
    val settingsTabs: List<SettingsTab> = emptyList(),
    val settingsChanges: List<String> = emptyList(),
    val settingsStatus: String = "",
    val settingsFileName: String = "",
    /** True while the settings file picker is open, before any file is read. */
    val settingsPickerOpen: Boolean = false,
    /** The settings files the picker lists, in the order he hears them. */
    val settingsFileChoices: List<CloudFile> = emptyList(),
    /** The sentence the picker draws when it has no rows to show. */
    val settingsPickerNote: String = "",

    // The shell: four tabs, and the spoken line each one starts with.
    val shell: ShellState = ShellState(),
    val statusLine: String = "",
    val appVersion: String = "",
    val accountLabel: String = "",
    /**
     * The sign-in state in plain words, for the Settings screen: `Signed in.`,
     * `Not signed in.` or `Sign-in expired.` It is spoken, never only drawn.
     */
    val signInLine: String = "Not signed in.",
    val cloudStatus: String = "Cloud sync: not checked yet",

    // The Party tab.
    val partyMembers: List<PartyMemberLine> = emptyList(),
    /** One union count of the party's players, or null before a read or with no party. */
    val partyPlayerCount: Int? = null,
    val invites: List<PartyInvite> = emptyList(),
    val joinRequests: List<PartyJoinRequest> = emptyList(),
    val joinability: Joinability? = null,
    /** Who can invite people to the party, as the party service last said. */
    val invitePermission: InvitePermission? = null,
    /** Fill, read from the party. Null when the party record omits it. */
    val partyFill: Fill? = null,
    val partyLoaded: Boolean = false,
    val partyBusy: Boolean = false,
    /**
     * Why the last party read failed, in one full sentence, so the tab draws the
     * reason as well as speaking it. Null after a read that worked.
     */
    val partyFailure: String? = null,
    val selfAccountId: String = "",
    val partyId: String = "",
    val isLeader: Boolean = false,
    /** False when the party record named no leader, so "you are not the leader" is wrong. */
    val leaderKnown: Boolean = true,
    val chatConversationId: String = "",

    // Inviting a friend, and the chat inside the Party tab.
    val friendQuery: String = "",
    val friends: List<Friend> = emptyList(),
    val friendsBusy: Boolean = false,
    /** The friends the query keeps, from the list already read. Never a new call. */
    val friendResults: List<Friend> = emptyList(),
    /** True once a friends read has finished, so an empty list is a real answer. */
    val friendsLoaded: Boolean = false,
    /** True when the last friends read failed, so the screen says so and not "empty". */
    val friendsFailed: Boolean = false,
    val chatTarget: ChatTarget? = null,
    val chatTitle: String = "",
    val chatMessages: List<ChatLine> = emptyList(),
    val chatText: String = "",
    val chatBusy: Boolean = false,
    /** True while the open chat's messages are being read. */
    val chatLoading: Boolean = false,
    /** True once the open chat's messages were read. */
    val chatLoaded: Boolean = false,
    /** True when the open chat's messages could not be read. */
    val chatFailed: Boolean = false,
    /** The one sentence shown when the open chat could not be read. */
    val chatFailure: String? = null,
    /** The unread count of the open chat, or null when no record was read. */
    val chatUnread: Int? = null,

    // App settings, and a switch that waits for his yes.
    val appSettings: AppSettings = AppSettings.DEFAULT,
    val settingsPane: SettingsPane = SettingsPane.CHOICE,
    val pendingSwitch: PendingSwitch? = null,

    // The Mode tab.
    val usualMode: UsualMode = UsualMode(),
    val searchQuery: String = "",
    val searchResults: List<ModeResult> = emptyList(),
    val searchBusy: Boolean = false,
    /** The query whose live search finished, kept so rotation keeps the result line. */
    val searchFinishedFor: String? = null,

    // The Mode screen's live list, straight from the links API.
    val modeListLoading: Boolean = false,
    val modeListLoaded: Boolean = false,
    val modeListNote: String = "",

    // Creative islands, from fortnite.gg and Epic's public island data.
    val creativeQuery: String = "",
    val creativeCodeInput: String = "",
    val creativeSearchBusy: Boolean = false,
    val creativeLookupBusy: Boolean = false,
    val creativePrivacyBusy: Boolean = false,
    /** The Public or Private choice for a Party choice island at launch. */
    val creativePrivacyChoice: IslandLaunchPrivacy = IslandLaunchPrivacy.PUBLIC,
    val creativeResults: List<CreativeIsland> = emptyList(),
    val creativeSelected: CreativeIsland? = null,
    val creativeNote: String = "",

    // Home. The level and the XP come from the athena profile, and the mode line
    // comes from the live party and from nothing else.
    /** His level, as a plain number with no cap. Null until the profile is read. */
    val homeLevel: Int? = null,
    /** His XP, from the same read. Null until the profile is read. */
    val homeXp: Int? = null,
    /** True once the profile read answered, so a missing number is a real answer. */
    val homeLevelRead: Boolean = false,
    /** True while the Home read is out. */
    val homeBusy: Boolean = false,
    /** One plain sentence about the last Home read, or empty. */
    val homeNote: String = "",
    /** The playlist the live party names, such as `Zero Build`. Null when it names none. */
    val partyPlaylist: String? = null,
    /** The team size the live party names, as one full word: Solo, Duo, Trio or Squad. */
    val partyTeam: String? = null,
    /** True when the party record named both a playlist and a team size. */
    val partyModeKnown: Boolean = false,

    // The last sentence to speak, and a number so the screen says each one once.
    val notice: String = "",
    val noticeId: Long = 0L
) {

    /**
     * The live mode line, in full words: `Mode, Zero Build Solos, fill.`
     *
     * It is built from the party record alone. No saved value stands in for it:
     * when he is in no party it says so, and when the party names no mode it says
     * that instead of guessing. Fill is left out of a Solo match, where it means
     * nothing.
     */
    val modeLine: String
        get() {
            if (partyId.isBlank()) return MODE_NOT_IN_PARTY
            if (!partyModeKnown || partyPlaylist.isNullOrBlank() || partyTeam.isNullOrBlank()) {
                return "Mode, the party does not name a mode yet. Say Refresh the party to read it again."
            }
            val team = PartyWords.teamPlural(partyTeam)
            val head = "Mode, ${partyPlaylist.trim()} $team"
            val solo = partyTeam.equals("Solo", ignoreCase = true)
            val fill = when {
                solo -> ""
                partyFill == Fill.ON -> ", fill"
                partyFill == Fill.OFF -> ", no fill"
                else -> ", the fill setting is not read yet"
            }
            return "$head$fill."
        }

    companion object {
        /** Said on Home when he is in no party at all. */
        const val MODE_NOT_IN_PARTY = "Mode, not in a party."
    }
}
