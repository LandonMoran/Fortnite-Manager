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
    val failed: Boolean = false,
    /**
     * The season's name in the reply's own words, or null when the reply named no
     * season. The screen says `this season` when it is null, never a typed name.
     */
    val seasonLabel: String? = null
)

/**
 * Reads the Sprite service's list, on its own thread.
 *
 * The call needs no key and no token, so it runs before or after a sign-in and
 * never touches the account. A list that arrived is kept for the session. A read
 * that failed is not kept: the tab says one sentence, and the next time the tab
 * opens it tries once more, so a bad minute on a phone connection does not leave
 * the list dead until the app restarts.
 */
object SpriteCatalogController {

    private val _state = MutableStateFlow(SpritesUiState())
    val state: StateFlow<SpritesUiState> = _state.asStateFlow()

    private val reading = AtomicBoolean(false)

    @Volatile
    private var api: SpriteCatalogApi? = null

    /**
     * Start the read. A call while one runs, or after a list arrived, does
     * nothing. A call after a failure tries again.
     */
    fun load() {
        val current = _state.value
        if (current.loaded) return
        if (!reading.compareAndSet(false, true)) return
        _state.value = current.copy(loading = true, failed = false)
        Thread({
            try {
                // The whole list is read in one reply on the shared client and
                // its one timeout policy.
                val service = api ?: SpriteCatalogApi(
                    UrlConnectionTransport()
                ).also { api = it }
                val season = service.fetch()
                if (season == null) {
                    // A failed read is not kept: the helper is dropped so the next
                    // try makes a new call instead of answering the old failure.
                    api = null
                    _state.value = SpritesUiState(loading = false, loaded = false, failed = true)
                } else {
                    _state.value = SpritesUiState(
                        cards = season.cards,
                        loading = false,
                        loaded = true,
                        failed = false,
                        seasonLabel = season.seasonLabel
                    )
                }
            } catch (e: Exception) {
                // No list, and no crash. The reason is kept for the copy log, so a
                // Sprite list that never loads can be read instead of guessed.
                StatusLog.detail("sprite list read failed: " + (e.message ?: e.javaClass.simpleName))
                api = null
                _state.value = SpritesUiState(loading = false, loaded = false, failed = true)
            } finally {
                reading.set(false)
            }
        }, "sprite-catalog").apply { isDaemon = true }.start()
    }
}
