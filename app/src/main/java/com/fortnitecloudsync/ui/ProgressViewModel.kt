package com.fortnitecloudsync.ui

import com.fortnitecloud.http.EpicTime

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.ProgressUiState
import com.fortnitecloudsync.data.QuestLine
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.progress.AthenaProgress
import com.fortnitecloudsync.progress.FileQuestTextStore
import com.fortnitecloudsync.progress.LevelXp
import com.fortnitecloudsync.progress.ProgressText
import com.fortnitecloudsync.progress.QuestFilters
import com.fortnitecloudsync.progress.QuestProgress
import com.fortnitecloudsync.progress.QuestTextApi
import com.fortnitecloudsync.progress.progressLine
import com.fortnitecloudsync.progress.rowLabel
import com.fortnitecloudsync.progress.rowText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The Progress tab.
 *
 * One QueryProfile read on athena gives the level, the XP and every quest. The
 * quest words come from fn-api.cc one row at a time, and are kept for the
 * session. Nothing here writes. The XP left in the level comes from the same
 * read, through `LevelXp`, and every read is logged so the curve can be checked.
 */
class ProgressViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(ProgressUiState())
    val state: StateFlow<ProgressUiState> = _state.asStateFlow()

    private val transport = UrlConnectionTransport()

    // The words are kept on the phone, so a row has real text before the list is
    // asked for again. The list itself is read by the gzip transport inside.
    private val text = QuestTextApi(
        transport,
        log = { line ->
            StatusLog.withGeneration(StatusLog.currentGeneration()) { StatusLog.add(line) }
        },
        logDetail = { line ->
            StatusLog.withGeneration(StatusLog.currentGeneration()) { StatusLog.detail(line) }
        },
        store = FileQuestTextStore(File(getApplication<Application>().filesDir, "quest-text.json")),
        batchPauseMs = QuestTextApi.DEFAULT_BATCH_PAUSE_MS
    )
    private var progress: AthenaProgress? = null
    private var generation = 0
    private var refreshJob: kotlinx.coroutines.Job? = null
    private var questTextJob: kotlinx.coroutines.Job? = null

    /** When the numbers in [state] were read. 0 before the first read. */
    private var readAt = 0L
    private var noticeSeq = 0L

    private fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
    }

    private fun token(): String? = Session.epicToken()?.takeIf { it.isNotBlank() }

    /** Sign-out or account change: forget the last account's level, XP and quests. */
    fun reset() {
        generation += 1
        refreshJob?.cancel()
        refreshJob = null
        questTextJob?.cancel()
        questTextJob = null
        progress = null
        readAt = 0L
        _state.value = ProgressUiState()
    }

    fun load() {
        if (_state.value.loaded || _state.value.busy) return
        refresh()
    }

    fun refresh() {
        val gen = generation
        val logGen = StatusLog.currentGeneration()
        _state.value = _state.value.copy(busy = true)
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            // Reading the saved account is encrypted-storage work, off the UI thread.
            val account = withContext(Dispatchers.IO) { Session.accountId() }
            if (gen != generation) return@launch
            if (account == null) {
                _state.value = _state.value.copy(busy = false)
                speak("Not signed in. Sign in to read your progress.")
                return@launch
            }
            val bearer = withContext(Dispatchers.IO) { token() }
            if (gen != generation) return@launch
            if (bearer == null) {
                _state.value = _state.value.copy(busy = false)
                speak(Session.lastFailureSentence() ?: "Not signed in. Sign in to read your progress.")
                return@launch
            }
            // A Refresh he asked for clears the memos that stop a repeated read,
            // so a list that failed once is tried again on this Refresh.
            text.retryFailed()
            val answer = withContext(Dispatchers.IO) { AthenaQuery.answer(transport, bearer, account) }
            if (gen != generation) return@launch
            val fresh = answer.progress
            if (fresh == null) {
                _state.value = _state.value.copy(busy = false)
                // A refusal is Epic's answer, so it is never called a connection problem.
                speak(SignInWords.profileFailure(
                    refused = answer.refused,
                    unreadable = answer.unreadable,
                    forbidden = answer.forbidden
                ))
                return@launch
            }
            progress = fresh
            // The raw numbers are a detail line: they go to the copy log, never
            // to the drawn and spoken status list.
            StatusLog.withGeneration(logGen) {
                StatusLog.detail(LevelXp.logLine(fresh.bookLevel, fresh.bookXp, fresh.seasonNumber))
            }
            readAt = EpicTime.nowMillis()
            // The saved quest words are read and parsed off the UI thread.
            val questLines = withContext(Dispatchers.IO) {
                StatusLog.withGeneration(logGen) {
                    text.preload()
                    lines(fresh)
                }
            }
            if (gen != generation) return@launch
            _state.value = _state.value.copy(
                loaded = true,
                busy = false,
                ageText = QuestFilters.readAgeText(readAt, readAt),
                levelText = (fresh.bookLevel ?: fresh.level)?.let { ProgressText.level(it) }.orEmpty(),
                xpText = fresh.xp?.let { ProgressText.xp(it) }.orEmpty(),
                nextLevelText = fresh.nextLevelText,
                accountLevelText = fresh.accountLevel?.let { ProgressText.accountLevel(it) }.orEmpty(),
                seasonText = fresh.seasonNumber?.let { ProgressText.season(it) }.orEmpty(),
                winsText = fresh.seasonWins?.let { ProgressText.wins(it) }.orEmpty(),
                quests = questLines
            )
            // The level and XP are on screen now. The quest words are read after
            // them, so a slow text call never holds up the numbers.
            questTextJob?.cancel()
            questTextJob = viewModelScope.launch {
                val listRead = withContext(Dispatchers.IO) {
                    StatusLog.withGeneration(logGen) { text.fetchAll() }
                }
                if (gen != generation) return@launch
                if (!listRead) {
                    // The list failed, so the quests he owns are asked for one small
                    // batch at a time. The parse runs off the main thread too.
                    withContext(Dispatchers.IO) {
                        StatusLog.withGeneration(logGen) {
                            text.fetchMissing(fresh.orderedQuests().map { it.templateId })
                        }
                    }
                }
                if (gen != generation) return@launch
                val rows = withContext(Dispatchers.IO) {
                    StatusLog.withGeneration(logGen) {
                        text.preload()
                        lines(fresh)
                    }
                }
                if (gen != generation) return@launch
                _state.value = _state.value.copy(quests = rows)
            }
        }
    }

    private fun lines(source: AthenaProgress): List<QuestLine> =
        source.orderedQuests().map { quest ->
            val words = text.cached(quest.templateId)
            if (words?.rowText().isNullOrBlank()) {
                // No words in any of the three places. The quest is still his,
                // so the row stays under its template id, and that id goes to
                // the log so it can be found.
                StatusLog.detail(
                    "Quest text: no words for ${quest.templateId}, so the row says its template id."
                )
            }
            // The words when they arrived, else the template id: never a blank row.
            val label = quest.rowLabel(words)
            QuestLine(
                templateId = quest.templateId,
                label = label,
                progressText = quest.progressLine(words) ?: ProgressText.NOT_AVAILABLE,
                claimed = quest.claimed,
                description = words?.description.orEmpty(),
                expiry = quest.expiry.orEmpty()
            )
        }

    /** Read the words for one row, once. */
    fun questText(templateId: String) {
        val source = progress ?: return
        val gen = generation
        val logGen = StatusLog.currentGeneration()
        questTextJob?.cancel()
        questTextJob = viewModelScope.launch {
            val known = withContext(Dispatchers.IO) {
                StatusLog.withGeneration(logGen) { text.cached(templateId) != null }
            }
            if (gen != generation) return@launch
            if (known) return@launch
            withContext(Dispatchers.IO) {
                StatusLog.withGeneration(logGen) { text.fetch(templateId) }
            }
            if (gen != generation) return@launch
            val rows = withContext(Dispatchers.IO) {
                StatusLog.withGeneration(logGen) {
                    text.preload()
                    lines(source)
                }
            }
            if (gen != generation) return@launch
            _state.value = _state.value.copy(quests = rows)
        }
    }

    /** Say the description and the expiry of the row he tapped. */
    fun openQuest(templateId: String) {
        val quest: QuestProgress? = quest(templateId)
        val row = _state.value.quests.firstOrNull { it.templateId == templateId }
        if (quest == null && row == null) {
            speak("That quest is not in your profile. Refresh your quests.")
            return
        }
        val gen = generation
        val logGen = StatusLog.currentGeneration()
        viewModelScope.launch {
            // The saved quest words are read off the UI thread.
            val words = withContext(Dispatchers.IO) {
                StatusLog.withGeneration(logGen) {
                    text.preload()
                    text.cached(templateId)
                }
            }
            if (gen != generation) return@launch
            val description = words?.description.orEmpty().ifBlank {
                "No description came from Epic for this quest."
            }
            val expiry = quest?.expiry.orEmpty().ifBlank { row?.expiry.orEmpty() }
            speak(if (expiry.isBlank()) description else "$description Expires $expiry.")
        }
    }

    /**
     * Say how old the numbers on screen are.
     *
     * The screen calls this as it draws, so a list read ten minutes ago never
     * reads as a fresh one.
     */
    fun refreshAge() {
        if (readAt <= 0L || _state.value.ageText.isBlank()) return
        val line = QuestFilters.readAgeText(EpicTime.nowMillis(), readAt)
        if (line != _state.value.ageText) _state.value = _state.value.copy(ageText = line)
    }

    /** One quest, for a caller that already holds the profile. */
    fun quest(templateId: String): QuestProgress? =
        progress?.quests?.firstOrNull { it.templateId == templateId }
}
