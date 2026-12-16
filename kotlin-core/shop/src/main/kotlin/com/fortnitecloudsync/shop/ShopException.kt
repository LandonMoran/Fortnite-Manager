package com.fortnitecloudsync.shop

/**
 * The call went out, and the answer does not prove what happened.
 *
 * A timeout, no reply at all, a 5xx, a 409 or a 200 with no proof of the change
 * all mean the same thing: the app does not know. It says so, names the item, and
 * says what he must check. It never says the buy failed and never says it worked,
 * because either sentence can be false and one of them costs him V-Bucks.
 */
class ShopOutcomeUnknown(
    /** The item, in plain words, so the sentence names it. */
    val itemName: String,
    /** True for a refund, false for a buy. */
    val refund: Boolean,
    /** The purchases as they stood after the call, when that read answered. */
    val history: PurchaseHistory? = null
) : Exception(spoken(itemName, refund, history)) {

    /** The sentences, said as they are: what is not known, then what was read. */
    val speakable: String get() = message.orEmpty()

    /** The same unknown, with the purchases that were read after it. */
    fun withHistory(read: PurchaseHistory?): ShopOutcomeUnknown =
        ShopOutcomeUnknown(itemName, refund, read)

    companion object {
        /** `I do not know if the buy of The Best Cat went through. ...` */
        fun sentence(name: String, refund: Boolean): String {
            val what = if (refund) "refund" else "buy"
            return "I do not know if the $what of $name went through. " +
                "Check your V-Bucks balance and your purchase history before you try again."
        }

        /**
         * The whole answer: the unknown, then what the purchase read said. A read
         * that answered is said as a read; one that failed is said as not read.
         */
        fun spoken(name: String, refund: Boolean, history: PurchaseHistory?): String {
            val after = if (history == null) {
                "I could not read your purchases either, so check the Purchases part of " +
                    "the item shop later."
            } else {
                "I read your purchases after it, so the Purchases part of the item shop " +
                    "shows them now."
            }
            return sentence(name, refund) + " " + after
        }
    }
}

/**
 * The call never left the app: there is no sign-in token, or the offer has no
 * price. Nothing changed in the account, so the sentence says so.
 */
class ShopNothingSent(speakable: String) : ShopException(null, null, speakable) {
    override val nothingSent: Boolean get() = true
}

// One failure of the item shop, with a sentence a screen reader can say as it
// is. The status and the service code stay for the log.
open class ShopException(
    val status: Int?,
    val errorCode: String?,
    val speakable: String
) : Exception(speakable) {

    /**
     * True when the call never left the app: no token, no price.
     *
     * The outcome is known then (nothing changed), so a write that catches this
     * says what was asked for and what to do, and never says the outcome is not
     * known. Only a call that may have reached Epic is said as unknown.
     */
    open val nothingSent: Boolean get() = false

    companion object {
        private val codePattern = Regex("\"errorCode\"\\s*:\\s*\"([^\"]+)\"")

        fun fromResponse(operation: String, status: Int, body: String): ShopException {
            val code = codePattern.find(body)?.groupValues?.get(1)
            return ShopException(status, code, sentenceFor(operation, status, code))
        }

        fun fromMessage(status: Int?, speakable: String): ShopException =
            ShopException(status, null, speakable)

        /**
         * The four things that go wrong on a buy or a refund, in plain words,
         * then the plain sentences for a refused call.
         */
        fun sentenceFor(operation: String, status: Int, errorCode: String?): String {
            val code = errorCode.orEmpty().lowercase()

            if (code.contains("already_refunded") || code.contains("already refunded")) {
                return "That purchase is already refunded."
            }
            if (code.contains("already_owned") || code.contains("already owned")) {
                return "You already own that item."
            }
            if (code.contains("insufficient") || code.contains("not_enough") || code.contains("not enough")) {
                return "You do not have enough V-Bucks for that."
            }
            if (code.contains("not_refundable") || code.contains("refund_not_allowed")) {
                return "That item cannot be refunded."
            }
            if (code.contains("refund") &&
                (code.contains("not_allowed") || code.contains("ineligible") || code.contains("undo_timeout"))
            ) {
                return "That item cannot be refunded."
            }
            if (
                code.contains("not_in_catalog") || code.contains("not_available") ||
                code.contains("notavailable") || code.contains("catalog_out_of_date") ||
                code.contains("catalogentry_not_found") || code.contains("offer_not_found") ||
                code.contains("no longer")
            ) {
                return "That offer is no longer in the item shop."
            }

            return when (status) {
                400 -> "Epic did not accept $operation. Try again."
                401 -> "Epic refused $operation. Please sign in again."
                403 -> "Epic refused $operation. Your account does not have permission for it."
                404 -> "Epic could not find what $operation needed."
                409 -> "Epic was still working on the last change for $operation. Try again."
                429 -> "Epic is busy with $operation. Wait a moment and try again."
                in 500..599 -> "Epic had a problem with $operation. Try again in a moment."
                else -> "Epic refused $operation. It sent code $status."
            }
        }
    }
}
