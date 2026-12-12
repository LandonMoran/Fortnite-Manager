package com.fortnitecloudsync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.OwnedSpriteLine
import com.fortnitecloudsync.data.OwnedSpritesUiState
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.sprites.SpriteException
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
 * the free catalogue for the plain names. The catalogue is kept in the service,
 * so a Refresh reads the inventory again and never the 1.4 MB catalogue.
 *
 * It is read only. Nothing here claims, extracts, equips or buys anything.
 */
class SpritesViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(OwnedSpritesUiState())
    val state: StateFlow<OwnedSpritesUiState> = _state.asStateFlow()

    private val service = SpritesService(UrlConnectionTransport())
    private var noticeSeq = 0L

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
                val reading = withContext(Dispatchers.IO) {
                    service.read(Session.epicToken(), Session.accountId())
                }
                _state.value = _state.value.copy(
                    loaded = true,
                    busy = false,
                    heading = SpritesText.ownedHeading(reading.sprites.size),
                    lines = reading.sprites.map { OwnedSpriteLine(it.key, it.sentence) },
                    dustLine = reading.dustLine.orEmpty(),
                    starterLine = reading.starterLine.orEmpty(),
                    notice = ""
                )
                if (reading.sprites.isEmpty()) speak(SpritesText.EMPTY)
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
}
