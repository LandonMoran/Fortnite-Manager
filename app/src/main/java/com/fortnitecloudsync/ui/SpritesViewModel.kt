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
import kotlinx.coroutines.Job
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
 * catalogue. A catalogue that failed is not kept, so a Refresh tries it again and
 * the names and seasons arrive on the second try.
 *
 * Every Sprite he owns is drawn, in groups by Chapter and Season: there is no
 * filter and no second view, so a Sprite of a past season is never hidden.
 *
 * It is read only. Nothing here claims, extracts, equips or buys anything.
 */
class SpritesViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(OwnedSpritesUiState())
    val state: StateFlow<OwnedSpritesUiState> = _state.asStateFlow()

    // The catalogue this read keeps is about 1.4 MB. It uses the same shared
    // client and timeout policy as every other call.
    private val service = SpritesService(UrlConnectionTransport())
    private var noticeSeq = 0L
    @Volatile
    private var generation = 0L
    private val jobs = mutableListOf<Job>()

    private fun launchTracked(block: suspend (Long) -> Unit) {
        val gen = generation
        val job = viewModelScope.launch { block(gen) }
        synchronized(jobs) { jobs += job }
        job.invokeOnCompletion { synchronized(jobs) { jobs.remove(job) } }
    }

    /** The one answer both views are drawn from. */
    private var reading: SpriteReading? = null

    /** Say one sentence once. The screen says it when [OwnedSpritesUiState.noticeId] changes. */
    private fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
    }

    private fun clearNotice() {
        if (_state.value.notice.isBlank()) return
        noticeSeq += 1
        _state.value = _state.value.copy(notice = "", noticeId = noticeSeq)
    }

    /** Sign-out or account change: forget the last account's Sprites and token. */
    fun reset() {
        generation += 1
        synchronized(jobs) {
            jobs.forEach { it.cancel() }
            jobs.clear()
        }
        reading = null
        service.forgetToken()
        _state.value = OwnedSpritesUiState()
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
        launchTracked { gen ->
            try {
                // A missing token is said as a sign-in problem, and no request is sent
                // with an empty bearer. The account is read with the token, so a
                // token minted for one account is never filed under another.
                val identity = withContext(Dispatchers.IO) {
                    Session.epicToken() to Session.accountId()
                }
                if (gen != generation) return@launchTracked
                val epic = identity.first
                val account = identity.second
                if (epic.isNullOrBlank()) {
                    _state.value = _state.value.copy(busy = false)
                    speak(Session.lastFailureSentence() ?: SignInWords.NOT_FINISHED)
                    return@launchTracked
                }
                val answer = withContext(Dispatchers.IO) {
                    service.read(epic, account) { gen == generation }
                }
                if (gen != generation) return@launchTracked
                reading = answer
                clearNotice()
                _state.value = present(answer)
                if (answer.sprites.isEmpty()) speak(SpritesText.EMPTY)
            } catch (e: SpriteException) {
                if (gen != generation) return@launchTracked
                _state.value = _state.value.copy(busy = false)
                // A refused token is dropped, so the next read mints a fresh one.
                if (e.status == 401) service.forgetToken()
                speak(e.spoken)
            } catch (e: Exception) {
                if (gen != generation) return@launchTracked
                _state.value = _state.value.copy(busy = false)
                speak(SpritesText.FAILED)
            }
        }
    }

    /** One reading, drawn as the groups he hears. */
    private fun present(answer: SpriteReading): OwnedSpritesUiState {
        val groups = SpriteViews.groups(answer)
        return _state.value.copy(
            loaded = true,
            busy = false,
            heading = SpritesText.HEADING,
            countLine = SpritesText.allCount(answer.sprites.size, groups.size),
            groups = groups.map { group ->
                OwnedSpriteGroupLine(
                    heading = group.heading,
                    lines = group.sprites.map { OwnedSpriteLine(it.key, it.sentence) }
                )
            },
            dustLine = answer.dustLine.orEmpty(),
            starterLine = answer.starterLine.orEmpty(),
            totalCount = answer.sprites.size,
            groupCount = groups.size,
            levelCap = answer.levelCap
        )
    }
}
