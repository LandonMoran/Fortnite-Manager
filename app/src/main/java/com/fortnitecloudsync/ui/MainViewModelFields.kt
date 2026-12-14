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
import com.fortnitecloudsync.data.ChangeGate
import com.fortnitecloudsync.data.CloudStorageRepository
import com.fortnitecloudsync.data.DownloadSaver
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.ModeCatalog
import com.fortnitecloudsync.data.GameMode
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.PartyChanges
import com.fortnitecloudsync.data.PartyPrivacy
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.SharedPreferencesAppSettingsStore
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SessionLog
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.StatusCache
import com.fortnitecloudsync.data.StatusLines
import com.fortnitecloudsync.data.TeamSize
import com.fortnitecloudsync.data.UsualMode
import com.fortnitecloudsync.data.Wording
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SignInProof
import com.fortnitecloudsync.data.model.FortniteSetting
import com.fortnitecloudsync.data.model.SettingsGroup
import com.fortnitecloudsync.data.model.SettingsTab
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.ModeSearch
import com.fortnitecloud.discovery.UrlConnectionTransport as DiscoveryTransport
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
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The fields every part uses, and the small helpers: speech, the log and the status line. */
abstract class MainViewModelFields(application: Application) : AndroidViewModel(application) {

    internal val authRepository = AuthRepository()
    internal val cloudRepository = CloudStorageRepository(authRepository)

    internal val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    internal val timestampFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    // The settings file exactly as it was downloaded: the editor's draft starts from it,
    // and it is saved as a backup before the first upload.
    internal var baseSettingsBytes: ByteArray? = null

    /** The SHA-1 of the settings file the editor loaded, as Epic lists it. */
    internal var baseSettingsSha1: String? = null

    // The token request writes its steps here, in the app's cache folder.
    internal val traceFile: File by lazy { File(getApplication<Application>().cacheDir, "epic-token-trace.log") }

    // The last party read, kept so the status line can be rebuilt after a change.
    internal var partyState: PartyState = PartyState.NONE
    internal var invitePermission: InvitePermission? = null
    internal var usual = UsualMode()
    internal var noticeSeq = 0L
    internal val settingsStore: AppSettingsStore = SharedPreferencesAppSettingsStore(application)
    internal var settings = AppSettings.DEFAULT
    internal var lastMembers: Map<String, String> = emptyMap()
    internal val chatStore: FileChatKeyStore = FileChatKeyStore(application)
    internal var chatApi: ChatApi? = null
    internal var chatKeys: ChatKey? = null
    internal var chat: EpicChat? = null
    internal var partyReadOnce = false

    // One change at a time. A second tap hears ChangeGate.LOADING and sends nothing.
    internal val changeGate = ChangeGate()
    internal fun appVersion(app: Application): String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "unknown" }

    internal fun accountLabel(): String {
        val account = Session.accountId().orEmpty()
        val name = partyState.party?.members
            ?.firstOrNull { it.accountId == account }
            ?.displayName
            .orEmpty()
        return if (name.isNotBlank()) name else "account ending ${account.takeLast(6)}"
    }

    /** Say one sentence once. The screen watches [AppState.noticeId]. */
    internal fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
        log(sentence)
    }

    internal fun launchWithLoading(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true)
            try {
                block()
            } finally {
                _state.value = _state.value.copy(isLoading = false)
            }
        }
    }
    fun formatFileSize(bytes: Long): String = cloudRepository.formatSize(bytes)

    fun formatDate(dateStr: String?): String {
        if (dateStr.isNullOrBlank()) return "Unknown"
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSSSS",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss"
        )
        val output = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        for (fmt in formats) {
            try {
                val parser = SimpleDateFormat(fmt, Locale.US)
                val pos = ParsePosition(0)
                val parsed = parser.parse(dateStr, pos)
                if (parsed != null && pos.index == dateStr.length) {
                    return output.format(parsed)
                }
            } catch (_: Exception) {
            }
        }
        return dateStr
    }

    // Public hook so UI (e.g. the in-app WebView login) can record progress in
    // the same status log the user can read and copy.
    fun appendLog(message: String) = log(message)

    /**
     * A detail line for the copy log only.
     *
     * The status list is drawn on the Log screen and the sign-in screen and is
     * spoken, so a developer dump such as `Island 1234-5678: ...` never goes
     * there. It goes to the copy log, where he can send it to someone.
     */
    internal fun logDetail(message: String) {
        SessionLog.add(message)
    }

    internal fun log(message: String) {
        // The Log screen keeps the same line, so its Copy button has everything.
        SessionLog.add(message)
        val ts = timestampFormat.format(Date())
        val entry = "[$ts] $message"
        // One lock around the read and the write: two writers used to read the
        // same list and the slower one put its copy over the faster one, so a
        // line was lost.
        StatusLines.appendTo(
            read = { _state.value.statusMessages },
            write = { lines -> _state.value = _state.value.copy(statusMessages = lines) },
            entry = entry
        )
    }

    internal fun getFilenameFromUri(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        val segment = uri.lastPathSegment
        if (!segment.isNullOrBlank()) return segment
        return null
    }
}
