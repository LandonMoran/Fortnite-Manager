package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.progress.SpriteCard
import com.fortnitecloudsync.progress.SpriteCatalogApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What the Sprites tab shows: the season's cards, and whether the one read is
 * still running, done, or failed.
 *
 * [cards] is empty until the read answers, and it stays empty when the read
 * fails, so the screen never draws a Sprite the service did not send.
 */
data class SpritesUiState(
    val cards: List<SpriteCard> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val failed: Boolean = false
)

/**
 * Reads the Sprite service's list once for the session, on its own thread.
 *
 * The call needs no key and no token, so it runs before or after a sign-in and
 * never touches the account. A failed read is kept: the tab says one sentence
 * and does not call again until the app starts, so a dead connection is not
 * hammered.
 */
object SpriteCatalogController {

    private val _state = MutableStateFlow(SpritesUiState())
    val state: StateFlow<SpritesUiState> = _state.asStateFlow()

    private val reading = AtomicBoolean(false)

    @Volatile
    private var api: SpriteCatalogApi? = null

    /** Start the one read. A second call while it runs, or after it, does nothing. */
    fun load() {
        val current = _state.value
        if (current.loaded || current.failed) return
        if (!reading.compareAndSet(false, true)) return
        _state.value = current.copy(loading = true)
        Thread({
            try {
                val service = api ?: SpriteCatalogApi(UrlConnectionTransport()).also { api = it }
                val season = service.fetch()
                _state.value = if (season == null) {
                    SpritesUiState(loading = false, loaded = false, failed = true)
                } else {
                    SpritesUiState(cards = season.cards, loading = false, loaded = true, failed = false)
                }
            } catch (e: Exception) {
                // No list, and no crash.
                _state.value = SpritesUiState(loading = false, loaded = false, failed = true)
            } finally {
                reading.set(false)
            }
        }, "sprite-catalog").apply { isDaemon = true }.start()
    }
}
