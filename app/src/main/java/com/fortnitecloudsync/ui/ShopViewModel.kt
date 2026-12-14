package com.fortnitecloudsync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloud.epic.EPIC_CLIENT_ID
import com.fortnitecloud.epic.EPIC_CLIENT_SECRET
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.ShopLine
import com.fortnitecloudsync.data.ShopPart
import com.fortnitecloudsync.data.ShopPurchaseLine
import com.fortnitecloudsync.data.ShopUiState
import com.fortnitecloudsync.data.ShopWording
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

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
    private val transport = UrlConnectionTransport(
        readTimeoutMs = UrlConnectionTransport.BIG_READ_TIMEOUT_MS
    )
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
    private var noticeSeq = 0L

    private fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
    }

    private fun accountId(): String? = Session.accountId()

    /** The Epic access token the shop reads and writes with. */
    private fun epicToken(): String? {
        val token = Session.epicToken()
        if (token.isNullOrBlank()) {
            speak(
                Session.lastFailureSentence()
                    ?: "Your Epic sign-in failed, so the shop could not open. Sign in again."
            )
            return null
        }
        return token
    }

    // Reading -----------------------------------------------------------------

    fun load() {
        if (_state.value.loaded || _state.value.busy) return
        refresh()
    }

    /** Read the catalog again, and the owned marks with it. */
    fun refresh() {
        val account = accountId() ?: run {
            speak("Not signed in to Epic. Sign in to read the shop.")
            return
        }
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch {
            val token = withContext(Dispatchers.IO) { epicToken() }
            if (token == null) {
                _state.value = _state.value.copy(busy = false)
                return@launch
            }
            val service = ShopService(ShopApi(transport, { token }, account))
            try {
                val fresh = withContext(Dispatchers.IO) { service.catalog() }
                catalog = fresh
                ownedRead = false
                showCatalog()
                _state.value = _state.value.copy(loaded = true, busy = false)
                readOwned(account)
                // The balance and the purchase counts come from the same read.
                readHistory(account)
            } catch (e: ShopException) {
                _state.value = _state.value.copy(busy = false)
                speak(e.speakable)
            } catch (e: Exception) {
                _state.value = _state.value.copy(busy = false)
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
        viewModelScope.launch {
            try {
                val epic = withContext(Dispatchers.IO) { Session.epicToken() } ?: return@launch
                val bearer = withContext(Dispatchers.IO) { connect.validToken(epic) }
                val items = withContext(Dispatchers.IO) {
                    LockerCatalog(LockerApi(transport, { bearer }, account)).all()
                }
                ownedIds = items.map { it.templateId.lowercase(Locale.US) }.toSet()
                ownedRead = true
                showCatalog()
            } catch (e: LockerException) {
                // The shop still works. The marks stay off until a refresh works.
            } catch (e: Exception) {
                // Same.
            }
        }
    }

    private fun line(offer: ShopOffer): ShopLine = ShopLine(
        offerId = offer.offerId,
        name = offer.name,
        priceText = offer.spokenPrice,
        price = offer.vbucks,
        owned = offer.owned(ownedIds)
    )

    private fun showCatalog() {
        val daily = catalog.daily.map { line(it) }
        val featured = catalog.featured.map { line(it) }
        _state.value = _state.value.copy(
            daily = daily,
            featured = featured,
            lines = visible(daily, featured, _state.value.part, _state.value.query)
        )
    }

    private fun visible(
        daily: List<ShopLine>,
        featured: List<ShopLine>,
        part: ShopPart,
        query: String
    ): List<ShopLine> {
        val source = when (part) {
            ShopPart.DAILY -> daily
            ShopPart.FEATURED -> featured
            ShopPart.PURCHASES -> emptyList()
        }
        val q = query.trim()
        return if (q.isBlank()) source else source.filter { it.name.contains(q, ignoreCase = true) }
    }

    fun part(chosen: ShopPart) {
        _state.value = _state.value.copy(
            part = chosen,
            openOfferId = null,
            askingBuy = false,
            refunding = null,
            lines = visible(_state.value.daily, _state.value.featured, chosen, _state.value.query)
        )
        guard.cancel()
        if (chosen == ShopPart.PURCHASES) readHistory(accountId() ?: return)
    }

    fun query(text: String) {
        _state.value = _state.value.copy(
            query = text,
            lines = visible(_state.value.daily, _state.value.featured, _state.value.part, text)
        )
    }

    private fun readHistory(account: String) {
        if (_state.value.purchasesBusy) return
        _state.value = _state.value.copy(purchasesBusy = true)
        viewModelScope.launch {
            val token = withContext(Dispatchers.IO) { epicToken() }
            if (token == null) {
                _state.value = _state.value.copy(purchasesBusy = false)
                return@launch
            }
            try {
                val fresh = withContext(Dispatchers.IO) {
                    ShopService(ShopApi(transport, { token }, account)).history()
                }
                history = fresh
                showHistory()
            } catch (e: ShopException) {
                historyFailed(e.speakable)
            } catch (e: Exception) {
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
        history = PurchaseHistory.EMPTY
        _state.value = _state.value.afterHistoryFailure()
        speak(sentence)
    }

    private fun showHistory() {
        val balanceText = ShopWording.balance(history.balance)
        val changed = balanceText != _state.value.balanceText
        _state.value = _state.value.copy(
            purchasesBusy = false,
            refundsUsed = history.refundsUsed,
            balanceText = balanceText,
            returnTickets = history.returnTickets,
            purchases = history.latest(PurchaseHistory.LATEST).map { purchase ->
                ShopPurchaseLine(
                    purchaseId = purchase.purchaseId,
                    name = purchase.name,
                    day = purchase.spokenDate,
                    totalText = purchase.spokenTotal
                )
            }
        )
        // The balance is said once each time it arrives or changes.
        if (changed) speak(balanceText)
    }

    // One entry ---------------------------------------------------------------

    private fun offer(offerId: String): ShopOffer? =
        (catalog.daily + catalog.featured).firstOrNull { it.offerId == offerId }

    fun open(offerId: String) {
        val found = offer(offerId) ?: return
        guard.cancel()
        _state.value = _state.value.copy(
            openOfferId = found.offerId,
            openName = found.name,
            openPrice = found.vbucks,
            openPriceText = found.spokenPrice,
            openOwned = found.owned(ownedIds),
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
            askingBuy = false
        )
    }

    // Buying ------------------------------------------------------------------

    /** First press. It says the item and the price, and sends nothing. */
    fun buy() {
        val found = _state.value.openOfferId?.let { offer(it) } ?: return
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
        guard.cancel()
        _state.value = _state.value.copy(askingBuy = false)
    }

    /** Second press. This is the only place a buy goes out. */
    fun confirmBuy() {
        val confirmed = guard.confirm()
        if (confirmed == null) {
            // The question expired or was cancelled. Nothing is sent.
            _state.value = _state.value.copy(askingBuy = false)
            speak("The buy question is closed, so nothing was bought. Choose Buy again if you want it.")
            return
        }
        val account = accountId()
        if (account == null) {
            _state.value = _state.value.copy(askingBuy = false)
            speak("You are not signed in to Epic, so nothing was bought.")
            return
        }
        _state.value = _state.value.copy(askingBuy = false)
        viewModelScope.launch {
            // epicToken speaks its own sentence when the sign-in has failed.
            val token = withContext(Dispatchers.IO) { epicToken() } ?: return@launch
            val service = ShopService(ShopApi(transport, { token }, account))
            try {
                val result = withContext(Dispatchers.IO) { service.purchase(confirmed) }
                // The new items are owned now. Nothing is equipped here.
                ownedIds = ownedIds + confirmed.offer.itemIds
                showCatalog()
                _state.value = _state.value.copy(
                    openOfferId = null,
                    openName = "",
                    openPrice = null,
                    openPriceText = "",
                    openOwned = false
                )
                speak(result.sentence)
                readHistory(account)
            } catch (e: ShopOutcomeUnknown) {
                // The call may have arrived. The service read the purchases after
                // it, so show that read, then say that the buy is not known.
                e.history?.let { fresh ->
                    history = fresh
                    showHistory()
                }
                speak(e.speakable)
            } catch (e: ShopException) {
                // Epic answered, and its answer is a refusal. Nothing was bought.
                speak(e.speakable)
            } catch (e: Exception) {
                // Nothing here proves the buy failed, so it is never said.
                speak(ShopOutcomeUnknown.sentence(confirmed.offer.name, refund = false))
            }
        }
    }

    // Refunding ---------------------------------------------------------------

    /** One question before the refund goes. */
    fun askRefund(purchaseId: String) {
        val purchase = history.purchases.firstOrNull { it.purchaseId == purchaseId }
        if (purchase == null) {
            speak("That purchase is not in the history I read, so nothing was refunded. Refresh the shop.")
            return
        }
        _state.value = _state.value.copy(refunding = purchaseId)
        speak("${purchase.refundQuestion} Choose Refund to confirm.")
    }

    fun cancelRefund() {
        _state.value = _state.value.copy(refunding = null)
    }

    fun confirmRefund() {
        val purchaseId = _state.value.refunding
        if (purchaseId == null) {
            speak("The refund question is closed, so nothing was refunded. Choose Refund again if you want it.")
            return
        }
        val purchase = history.purchases.firstOrNull { it.purchaseId == purchaseId }
        if (purchase == null) {
            speak("That purchase is not in the history I read, so nothing was refunded. Refresh the shop.")
            return
        }
        val account = accountId()
        if (account == null) {
            _state.value = _state.value.copy(refunding = null)
            speak("You are not signed in to Epic, so nothing was refunded.")
            return
        }
        _state.value = _state.value.copy(refunding = null)
        viewModelScope.launch {
            // epicToken speaks its own sentence when the sign-in has failed.
            val token = withContext(Dispatchers.IO) { epicToken() } ?: return@launch
            val service = ShopService(ShopApi(transport, { token }, account))
            try {
                withContext(Dispatchers.IO) { service.refund(purchase) }
                speak(purchase.refundedSentence)
                ownedIds = ownedIds - purchase.itemType.lowercase(Locale.US)
                showCatalog()
                readHistory(account)
            } catch (e: ShopOutcomeUnknown) {
                speak(e.speakable)
            } catch (e: ShopException) {
                speak(e.speakable)
            } catch (e: Exception) {
                // A refund that may have arrived is never called a failure.
                speak(ShopOutcomeUnknown.sentence(purchase.name, refund = true))
            }
        }
    }
}
