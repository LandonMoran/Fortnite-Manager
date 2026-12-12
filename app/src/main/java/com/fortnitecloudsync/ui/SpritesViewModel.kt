package com.fortnitecloudsync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.OwnedSpriteGroupLine
import com.fortnitecloudsync.data.OwnedSpriteLine
import com.fortnitecloudsync.data.OwnedSpritesUiState
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.sprites.SpriteException
import com.fortnitecloudsync.sprites.SpriteReading
import com.fortnitecloudsync.sprites.SpriteViews
import com.fortnitecloudsync.sprites.SpritesService
import com.fortnitecloudsync.sprites.SpritesText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Sprites tab: his own Sprites, read once and kept for the session.
 *
 * One read is three calls: an EOS token, the Sprite module of his inventory, and
 * the free catalogue for the plain names and the seasons. The catalogue is kept
 * in the service, so a Refresh reads the inventory again and never the 1.4 MB
 * catalogue.
 *
 * The two views — this season, and every season — are drawn from the one reading
 * that is kept here, so the switch between them sends nothing.
 *
 * It is read only. Nothing here claims, extracts, equips or buys anything.
 */
class SpritesViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(OwnedSpritesUiState())
    val state: StateFlow<OwnedSpritesUiState> = _state.asStateFlow()

    private val service = SpritesService(UrlConnectionTransport())
    private var noticeSeq = 0L

    /** The one answer both views are drawn from. */
    private var reading: SpriteReading? = null

    /** Say one sentence once. The screen says it when [OwnedSpritesUiState.noticeId] changes. */
    private fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
    }

    /** The tab opened. Read once, unless the read already happened. */
    fun load() {
        if (_state.value.loaded || _state.value.busy) return
        refresh()
    }

    /** He asked again. One read of the inventory; the token and catalogue are reused. */
    fun refresh() {
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch {
            try {
                // A missing token is said as a sign-in problem, and no request is sent
                // with an empty bearer.
                val epic = withContext(Dispatchers.IO) { Session.epicToken() }
                if (epic.isNullOrBlank()) {
                    _state.value = _state.value.copy(busy = false)
                    speak(Session.lastFailureSentence() ?: SignInWords.NOT_FINISHED)
                    return@launch
                }
                val answer = withContext(Dispatchers.IO) {
                    service.read(epic, Session.accountId())
                }
                reading = answer
                _state.value = present(answer, _state.value.showAll)
                if (answer.sprites.isEmpty()) speak(SpritesText.EMPTY)
            } catch (e: SpriteException) {
                _state.value = _state.value.copy(busy = false)
                // A refused token is dropped, so the next read mints a fresh one.
                if (e.status == 401) service.forgetToken()
                speak(e.spoken)
            } catch (e: Exception) {
                _state.value = _state.value.copy(busy = false)
                speak(SpritesText.FAILED)
            }
        }
    }

    /**
     * The one control. This season's Sprites and every season's Sprites are both
     * already in the answer, so this sends nothing and reads nothing.
     */
    fun toggleAll() {
        val answer = reading ?: return
        _state.value = present(answer, !_state.value.showAll)
    }

    /** One reading, drawn in the view he asked for. */
    private fun present(answer: SpriteReading, showAll: Boolean): OwnedSpritesUiState {
        val season = SpriteViews.season(answer)
        val groups = SpriteViews.all(answer)
        return _state.value.copy(
            loaded = true,
            busy = false,
            showAll = showAll,
            heading = if (showAll) SpritesText.ALL_HEADING else season.heading,
            countLine = if (showAll) {
                SpritesText.allCount(answer.sprites.size, groups.size)
            } else {
                season.countLine
            },
            lines = season.sprites.map { OwnedSpriteLine(it.key, it.sentence) },
            otherLine = if (showAll) "" else season.otherLine,
            groups = groups.map { group ->
                OwnedSpriteGroupLine(
                    heading = group.heading,
                    lines = group.sprites.map { OwnedSpriteLine(it.key, it.sentence) }
                )
            },
            toggleLabel = if (showAll) SpritesText.SHOW_SEASON else SpritesText.SHOW_ALL,
            dustLine = answer.dustLine.orEmpty(),
            starterLine = answer.starterLine.orEmpty(),
            totalCount = answer.sprites.size,
            groupCount = groups.size,
            notice = "",
            noticeId = _state.value.noticeId
        )
    }
}
