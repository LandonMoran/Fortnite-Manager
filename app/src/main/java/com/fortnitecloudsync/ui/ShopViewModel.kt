package com.fortnitecloudsync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloud.epic.EPIC_CLIENT_ID
import com.fortnitecloud.epic.EPIC_CLIENT_SECRET
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.ShopPart
import com.fortnitecloudsync.data.ShopPurchaseLine
import com.fortnitecloudsync.data.ShopUiState
import com.fortnitecloudsync.data.ShopView
import com.fortnitecloudsync.data.ShopWording
import com.fortnitecloudsync.data.afterCatalogFailure
import com.fortnitecloudsync.data.afterHistoryFailure
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.locker.ConnectToken
import com.fortnitecloudsync.locker.LockerApi
import com.fortnitecloudsync.locker.LockerCatalog
import com.fortnitecloudsync.locker.LockerException
import com.fortnitecloudsync.shop.BuyGuard
import com.fortnitecloudsync.shop.PurchaseHistory
import com.fortnitecloudsync.shop.ShopApi
import com.fortnitecloudsync.shop.ShopCatalog
import com.fortnitecloudsync.shop.ShopException
import com.fortnitecloudsync.shop.ShopOffer
import com.fortnitecloudsync.shop.ShopOutcomeUnknown
import com.fortnitecloudsync.shop.ShopService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * The Item shop tab.
 *
 * Browsing is free: the catalog is read once, and the owned marks come from the
 * locker's own cosmetic list. A buy needs two presses: the first says the item
 * and the price, and only the second one, inside the question, sends it.
 * A refund needs one question after he picks a purchase.
 *
 * Nothing here equips an item. Equipping a bought item voids the refund.
 */
class ShopViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(ShopUiState())
    val state: StateFlow<ShopUiState> = _state.asStateFlow()

    // The shop catalog is about 1.7 MB and is read whole, so this transport
    // waits longer than a small call does.
    private val transport = UrlConnectionTransport()
    private val connect = ConnectToken(
        transport = transport,
        clientId = EPIC_CLIENT_ID,
        clientSecret = EPIC_CLIENT_SECRET
    )
    private val guard = BuyGuard()

    private var catalog: ShopCatalog = ShopCatalog.EMPTY
    private var history: PurchaseHistory = PurchaseHistory.EMPTY
    private var ownedIds: Set<String> = emptySet()
    private var ownedRead = false
    private var ownedNoticeSaid = false
    private val noticeSeq = AtomicLong(0L)
    @Volatile
    private var generation = 0L
    /** Bumped for each owned read and on buy/refund/reset, so a stale read is dropped. */
    private var ownedRequest = 0L
    /** True after a buy or refund confirmation, so the balance never replaces it. */
    private var skipBalanceSpeech = false
    /** Bumped for each history read, so a reply from an older read is ignored. */
    private var historyRequest = 0L
    private val jobs = mutableListOf<Job>()

    private fun track(job: Job) {
        synchronized(jobs) { jobs += job }
        job.invokeOnCompletion { synchronized(jobs) { jobs.remove(job) } }
    }

    private fun launchTracked(block: suspend (Long) -> Unit) {
        val gen = generation
        val job = viewModelScope.launch { block(gen) }
        track(job)
    }

    private fun speak(sentence: String) {
        // Speech can start on an IO thread (the token path). The state change runs
        // on the main dispatcher, so ids and state writes stay in order.
        val gen = generation
        viewModelScope.launch {
            if (gen != generation) return@launch
            val id = noticeSeq.incrementAndGet()
            _state.update { it.copy(notice = sentence, noticeId = id) }
        }
    }

    /** The Epic access token the shop reads and writes with. */
    private fun epicToken(gen: Long? = null): String? {
        if (gen != null && gen != generation) return null
        val token = Session.epicToken()
        if (token.isNullOrBlank()) {
            if (gen == null || gen == generation) {
                speak(
                    Session.lastFailureSentence()
                        ?: "Your Epic sign-in failed, so the shop could not open. Sign in again."
                )
            }
            return null
        }
        return token
    }

    // Reading -----------------------------------------------------------------

    /** Sign-out or account change: forget the catalog, owned marks and purchases. */
    fun reset() {
        generation += 1
        synchronized(jobs) {
            jobs.forEach { it.cancel() }
            jobs.clear()
        }
        guard.cancel()
        connect.clear()
        ownedRequest += 1
        historyRequest += 1
        skipBalanceSpeech = false
        catalog = ShopCatalog.EMPTY
        history = PurchaseHistory.EMPTY
        ownedIds = emptySet()
        ownedRead = false
        ownedNoticeSaid = false
        _state.value = ShopUiState()
    }

    fun load() {
        if (_state.value.loaded || _state.value.busy) return
        refresh()
    }

    /** Read the catalog again, and the owned marks with it. */
    fun refresh() {
        _state.value = _state.value.copy(busy = true)
        launchTracked { gen ->
            val account = withContext(Dispatchers.IO) { Session.accountId() }
            if (gen != generation) return@launchTracked
            if (account == null) {
                _state.value = _state.value.copy(busy = false)
                speak("Not signed in to Epic. Sign in to read the shop.")
                return@launchTracked
            }
            val token = withContext(Dispatchers.IO) { epicToken(gen) }
            if (gen != generation) return@launchTracked
            if (token == null) {
                _state.value = _state.value.copy(busy = false)
                return@launchTracked
            }
            val service = ShopService(ShopApi(transport, { token }, account))
            try {
                val fresh = withContext(Dispatchers.IO) { service.catalog() }
                if (gen != generation) return@launchTracked
                catalog = fresh
                ownedRead = false
                ownedNoticeSaid = false
                showCatalog()
                _state.value = _state.value.copy(loaded = true, busy = false, loadFailed = false)
                readOwned(account)
                // The balance and the purchase counts come from the same read.
                readHistory(account)
            } catch (e: ShopException) {
                if (gen != generation) return@launchTracked
                // A failed read keeps no old offers and no open offer, so nothing
                // stale can be opened or bought. It is said as failed, never as empty.
                guard.cancel()
                catalog = ShopCatalog.EMPTY
                ownedRead = false
                _state.value = _state.value.afterCatalogFailure()
                speak(e.speakable)
            } catch (e: Exception) {
                if (gen != generation) return@launchTracked
                guard.cancel()
                catalog = ShopCatalog.EMPTY
                ownedRead = false
                _state.value = _state.value.afterCatalogFailure()
                speak("The item shop could not be read. Check your connection, then refresh the shop.")
            }
        }
    }

    /**
     * The owned marks come from the locker's own cosmetic list, read with the
     * Connect token. A failure here does not hide the shop.
     */
    private fun readOwned(account: String) {
        if (ownedRead) return
        val request = ++ownedRequest
        launchTracked { gen ->
            try {
                val epic = withContext(Dispatchers.IO) { Session.epicToken() }
                if (gen != generation || request != ownedRequest) return@launchTracked
                if (epic.isNullOrBlank()) return@launchTracked
                val bearer = withContext(Dispatchers.IO) {
                    connect.validToken(epic, account) { gen == generation && request == ownedRequest }
                }
                if (gen != generation || request != ownedRequest) return@launchTracked
                val current = AtomicReference<String?>(bearer)
                val renew: () -> String? = {
                    if (gen != generation || request != ownedRequest) {
                        null
                    } else {
                        val fresh = Session.freshEpicToken()
                        if (fresh.isNullOrBlank()) {
                            null
                        } else {
                            runCatching {
                                connect.clear()
                                current.set(null)
                                val renewed = connect.validToken(fresh, account) {
                                    gen == generation && request == ownedRequest
                                }
                                current.set(renewed)
                                renewed
                            }.getOrNull()
                        }
                    }
                }
                val catalogRead = withContext(Dispatchers.IO) {
                    LockerCatalog(
                        LockerApi(
                            transport = transport,
                            accessToken = { current.get() },
                            accountId = account,
                            renewToken = renew
                        )
                    ).read()
                }
                if (gen != generation || request != ownedRequest) return@launchTracked
                // A read that stopped at the page limit is not his whole locker,
                // so it cannot mark the rest of the shop as not owned.
                if (catalogRead.stoppedEarly) {
                    ownedReadFailed(catalogRead.notice)
                    return@launchTracked
                }
                ownedIds = catalogRead.items.map { it.templateId.lowercase(Locale.US) }.toSet()
                ownedRead = true
                showCatalog()
            } catch (e: LockerException) {
                if (gen != generation || request != ownedRequest) return@launchTracked
                // The shop still works, but the own marks did not arrive, and a
                // read that says nothing is a dead end. One sentence, once.
                ownedReadFailed(e.speakable)
            } catch (e: Exception) {
                if (gen != generation || request != ownedRequest) return@launchTracked
                ownedReadFailed(null)
            }
        }
    }

    /**
     * Said once when the owned marks did not arrive: the entry then cannot say
     * "You own this item", and it never pretends the list is empty.
     */
    private fun ownedReadFailed(reason: String?) {
        if (ownedNoticeSaid) return
        ownedNoticeSaid = true
        val detail = reason ?: ("The list of what you own did not load.")
        speak(
            "$detail So the shop cannot mark what you already own. " +
                "Refresh the shop to try again."
        )
    }

    private fun showCatalog() {
        val daily = ShopView.lines(catalog.daily, ownedIds)
        val featured = ShopView.lines(catalog.featured, ownedIds)
        val openId = _state.value.openOfferId
        val openOwned = openId?.let { id ->
            ShopView.entry(catalog.daily + catalog.featured, id, ownedIds)?.owned
        } ?: _state.value.openOwned
        _state.value = _state.value.copy(
            daily = daily,
            featured = featured,
            lines = ShopView.rows(daily, featured, _state.value.part, _state.value.query),
            openOwned = openOwned
        )
    }

    /** Switch the part. Every part draws its own rows, and the entry closes. */
    fun part(chosen: ShopPart) {
        _state.value = _state.value.copy(
            part = chosen,
            openOfferId = null,
            askingBuy = false,
            refunding = null,
            openItemKinds = emptyList(),
            lines = ShopView.rows(
                _state.value.daily,
                _state.value.featured,
                chosen,
                _state.value.query
            )
        )
        guard.cancel()
        when (chosen) {
            ShopPart.PURCHASES -> {
                launchTracked { gen ->
                    val account = withContext(Dispatchers.IO) { Session.accountId() }
                    if (gen != generation) return@launchTracked
                    if (account == null) {
                        speak("Not signed in to Epic. Sign in to read your purchases.")
                    } else {
                        readHistory(account)
                    }
                }
            }
            else -> Unit
        }
    }

    fun query(text: String) {
        _state.value = _state.value.copy(
            query = text,
            lines = ShopView.rows(_state.value.daily, _state.value.featured, _state.value.part, text)
        )
    }

    private fun readHistory(account: String) {
        // A newer read replaces an older one. This is what lets the read after a
        // buy or refund win, even when an earlier history read is still in flight.
        val request = ++historyRequest
        _state.value = _state.value.copy(purchasesBusy = true)
        launchTracked { gen ->
            if (gen != generation || request != historyRequest) return@launchTracked
            val token = withContext(Dispatchers.IO) { epicToken(gen) }
            if (gen != generation || request != historyRequest) return@launchTracked
            if (token == null) {
                skipBalanceSpeech = false
                _state.value = _state.value.copy(purchasesBusy = false)
                return@launchTracked
            }
            try {
                val fresh = withContext(Dispatchers.IO) {
                    ShopService(ShopApi(transport, { token }, account)).history()
                }
                if (gen != generation || request != historyRequest) return@launchTracked
                history = fresh
                showHistory()
            } catch (e: ShopException) {
                if (gen != generation || request != historyRequest) return@launchTracked
                historyFailed(e.speakable)
            } catch (e: Exception) {
                if (gen != generation || request != historyRequest) return@launchTracked
                historyFailed(
                    "Your purchase history could not be read. Check your connection, " +
                        "then refresh the shop."
                )
            }
        }
    }

    /**
     * A failed history read keeps nothing from an older read.
     *
     * The purchases, the refund count, the Return Tickets and the balance all came
     * from one read. Keeping the old rows let him pick a purchase that was already
     * refunded, and the screen said the old refund count as if it were now.
     */
    private fun historyFailed(sentence: String) {
        skipBalanceSpeech = false
        history = PurchaseHistory.EMPTY
        _state.value = _state.value.afterHistoryFailure()
        speak(sentence)
    }

    private fun showHistory() {
        val balanceText = ShopWording.balance(history.balance)
        val changed = balanceText != _state.value.balanceText
        val purchases = history.latest(PurchaseHistory.LATEST).map { purchase ->
            ShopPurchaseLine(
                purchaseId = purchase.purchaseId,
                name = purchase.name,
                day = purchase.spokenDate,
                totalText = purchase.spokenTotal
            )
        }
        // A refund question whose purchase left the history is closed with one
        // sentence. Without it the question vanished and nothing was said.
        val refunding = _state.value.refunding
        val refundGone = refunding != null && purchases.none { it.purchaseId == refunding }
        _state.value = _state.value.copy(
            purchasesBusy = false,
            refundsUsed = history.refundsUsed,
            balanceText = balanceText,
            returnTickets = history.returnTickets,
            purchases = purchases,
            refunding = if (refundGone) null else refunding
        )
        // A buy or refund confirmation owns the one notice slot for this read,
        // so its balance sentence must not replace the confirmation.
        val skipBalance = skipBalanceSpeech
        skipBalanceSpeech = false
        if (refundGone) speak(ShopWording.STALE_REFUND)
        // The balance is said once each time it arrives or changes.
        else if (changed && !skipBalance) speak(balanceText)
    }

    // One entry ---------------------------------------------------------------

    private fun offer(offerId: String): ShopOffer? =
        (catalog.daily + catalog.featured).firstOrNull { it.offerId == offerId }

    /** A tap on a row. A row whose offer is gone says so; it never does nothing. */
    fun open(offerId: String) {
        guard.cancel()
        val found = ShopView.entry(catalog.daily + catalog.featured, offerId, ownedIds)
        if (found == null) {
            speak(ShopWording.OFFER_GONE)
            return
        }
        _state.value = _state.value.copy(
            openOfferId = found.offerId,
            openName = found.name,
            openPrice = found.price,
            openPriceText = found.priceText,
            openOwned = found.owned,
            openItemKinds = found.itemKinds,
            askingBuy = false
        )
    }

    fun close() {
        guard.cancel()
        _state.value = _state.value.copy(
            openOfferId = null,
            openName = "",
            openPrice = null,
            openPriceText = "",
            openOwned = false,
            openItemKinds = emptyList(),
            askingBuy = false
        )
    }

    // Buying ------------------------------------------------------------------

    /** First press. It says the item and the price, and sends nothing. */
    fun buy() {
        if (_state.value.buying || _state.value.refundingBusy || _state.value.purchasesBusy) return
        val openId = _state.value.openOfferId
        if (openId == null) {
            speak(ShopWording.NO_OPEN_OFFER)
            return
        }
        val found = offer(openId)
        if (found == null) {
            speak(ShopWording.OFFER_GONE)
            return
        }
        if (found.owned(ownedIds)) {
            speak("You own ${found.name}, so the shop will not sell it to you again.")
            return
        }
        val asked = guard.ask(found)
        if (asked == null) {
            // No price was read, so there is no price to say and no buy to send.
            speak(
                "The price of ${found.name} is not known, so I cannot buy it. " +
                    "Refresh the shop and try again."
            )
            return
        }
        _state.value = _state.value.copy(askingBuy = true)
        speak("${found.name} costs ${found.spokenPrice}. Choose Buy to confirm.")
    }

    fun cancelBuy() {
        if (_state.value.buying) return
        guard.cancel()
        _state.value = _state.value.copy(askingBuy = false)
    }

    /** Second press. This is the only place a buy goes out. */
    fun confirmBuy() {
        if (_state.value.buying || _state.value.refundingBusy || _state.value.purchasesBusy) return
        val confirmed = guard.confirm()
        if (confirmed == null) {
            // The question expired or was cancelled. Nothing is sent.
            _state.value = _state.value.copy(askingBuy = false)
            speak("The buy question is closed, so nothing was bought. Choose Buy again if you want it.")
            return
        }
        if (confirmed.offer.owned(ownedIds)) {
            _state.value = _state.value.copy(askingBuy = false, openOwned = true)
            speak("You own ${confirmed.offer.name}, so the shop will not sell it to you again.")
            return
        }
        _state.value = _state.value.copy(askingBuy = false, buying = true)
        ownedRequest += 1
        launchTracked { gen ->
            var ownedAccount: String? = null
            try {
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                if (gen != generation) return@launchTracked
                if (account == null) {
                    speak("You are not signed in to Epic, so nothing was bought.")
                    return@launchTracked
                }
                ownedAccount = account
                // epicToken speaks its own sentence when the sign-in has failed.
                val token = withContext(Dispatchers.IO) { epicToken(gen) }
                if (gen != generation) return@launchTracked
                if (token == null) return@launchTracked
                val service = ShopService(ShopApi(transport, { token }, account))
                try {
                    val result = withContext(Dispatchers.IO) { service.purchase(confirmed) }
                    if (gen != generation) return@launchTracked
                    // The new items are owned now. Nothing is equipped here.
                    ownedIds = ownedIds + confirmed.offer.itemIds
                    showCatalog()
                    // A different offer opened during the purchase stays open.
                    if (_state.value.openOfferId == confirmed.offer.offerId) {
                        _state.value = _state.value.copy(
                            openOfferId = null,
                            openName = "",
                            openPrice = null,
                            openPriceText = "",
                            openOwned = false,
                            openItemKinds = emptyList()
                        )
                    }
                    skipBalanceSpeech = true
                    speak(result.sentence)
                    readHistory(account)
                } catch (e: ShopOutcomeUnknown) {
                    if (gen != generation) return@launchTracked
                    // The call may have arrived. The service read the purchases after
                    // it, so show that read, then say that the buy is not known.
                    historyRequest += 1
                    val freshHistory = e.history
                    if (freshHistory != null) {
                        history = freshHistory
                        skipBalanceSpeech = true
                        showHistory()
                    } else if (_state.value.purchasesBusy) {
                        _state.value = _state.value.copy(purchasesBusy = false)
                    }
                    speak(e.speakable)
                } catch (e: ShopException) {
                    if (gen != generation) return@launchTracked
                    // Epic answered, and its answer is a refusal. Nothing was bought.
                    speak(e.speakable)
                } catch (e: Exception) {
                    if (gen != generation) return@launchTracked
                    // Nothing here proves the buy failed, so it is never said.
                    speak(ShopOutcomeUnknown.sentence(confirmed.offer.name, refund = false))
                }
            } finally {
                if (gen == generation) {
                    _state.value = _state.value.copy(buying = false)
                    restartOwnedRead(ownedAccount)
                }
            }
        }
    }

    /** Restart an owned-items read that a buy or refund cancelled. */
    private fun restartOwnedRead(account: String?) {
        if (account != null && !ownedRead) readOwned(account)
    }

    // Refunding ---------------------------------------------------------------

    /** One question before the refund goes. */
    fun askRefund(purchaseId: String) {
        if (_state.value.buying || _state.value.refundingBusy || _state.value.purchasesBusy) return
        val purchase = history.purchases.firstOrNull { it.purchaseId == purchaseId }
        if (purchase == null) {
            speak("That purchase is not in the history I read, so nothing was refunded. Refresh the shop.")
            return
        }
        _state.value = _state.value.copy(refunding = purchaseId)
        speak("${purchase.refundQuestion} Choose Refund to confirm.")
    }

    fun cancelRefund() {
        if (_state.value.refundingBusy) return
        _state.value = _state.value.copy(refunding = null)
    }

    fun confirmRefund() {
        if (_state.value.refundingBusy || _state.value.buying || _state.value.purchasesBusy) return
        val purchaseId = _state.value.refunding
        if (purchaseId == null) {
            speak("The refund question is closed, so nothing was refunded. Choose Refund again if you want it.")
            return
        }
        val purchase = history.purchases.firstOrNull { it.purchaseId == purchaseId }
        if (purchase == null || _state.value.purchases.none { it.purchaseId == purchaseId }) {
            _state.value = _state.value.copy(refunding = null)
            speak("That purchase is not in the history I read, so nothing was refunded. Refresh the shop.")
            return
        }
        // Remove the row at once so a second refund cannot be sent while history reloads.
        val rowsBefore = _state.value.purchases
        _state.value = _state.value.copy(
            refunding = null,
            refundingBusy = true,
            purchases = _state.value.purchases.filterNot { it.purchaseId == purchaseId }
        )
        ownedRequest += 1
        launchTracked { gen ->
            var refunded = false
            var ownedAccount: String? = null
            try {
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                if (gen != generation) return@launchTracked
                if (account == null) {
                    speak("You are not signed in to Epic, so nothing was refunded.")
                    return@launchTracked
                }
                ownedAccount = account
                // epicToken speaks its own sentence when the sign-in has failed.
                val token = withContext(Dispatchers.IO) { epicToken(gen) }
                if (gen != generation) return@launchTracked
                if (token == null) return@launchTracked
                val service = ShopService(ShopApi(transport, { token }, account))
                try {
                    withContext(Dispatchers.IO) { service.refund(purchase) }
                    if (gen != generation) return@launchTracked
                    refunded = true
                    history = history.removed(purchase.purchaseId)
                    // The outcome sentence owns the notice slot: suppress the
                    // balance line before showHistory can speak it.
                    skipBalanceSpeech = true
                    showHistory()
                    speak(purchase.refundedSentence)
                    val removed = (catalog.grantedIds(purchase.offerId) +
                        purchase.itemType.lowercase(Locale.US))
                        .filter { it.isNotBlank() }
                        .toSet()
                    ownedIds = ownedIds - removed
                    showCatalog()
                    readHistory(account)
                } catch (e: ShopOutcomeUnknown) {
                    if (gen != generation) return@launchTracked
                    historyRequest += 1
                    val freshHistory = e.history
                    if (freshHistory != null) {
                        history = freshHistory
                        skipBalanceSpeech = true
                        showHistory()
                    } else if (_state.value.purchasesBusy) {
                        _state.value = _state.value.copy(purchasesBusy = false)
                    }
                    speak(e.speakable)
                } catch (e: ShopException) {
                    if (gen != generation) return@launchTracked
                    speak(e.speakable)
                } catch (e: Exception) {
                    if (gen != generation) return@launchTracked
                    // A refund that may have arrived is never called a failure.
                    speak(ShopOutcomeUnknown.sentence(purchase.name, refund = true))
                }
            } finally {
                if (gen == generation) {
                    val current = _state.value
                    // A failed refund keeps the row so he can try again. History is
                    // the source of truth: a fresh history from an unknown outcome
                    // that already dropped the row wins.
                    val restore = !refunded &&
                        current.purchases.none { it.purchaseId == purchaseId } &&
                        history.purchases.any { it.purchaseId == purchaseId }
                    _state.value = current.copy(
                        refundingBusy = false,
                        purchases = if (restore) rowsBefore else current.purchases
                    )
                    restartOwnedRead(ownedAccount)
                }
            }
        }
    }
}
