package com.fortnitecloudsync.eosparties

// Every failure carries a sentence a screen reader can say without the caller
// adding context, plus the raw code for the log. This mirrors the app's habit of
// putting the reason in the message that the UI shows.
class PartyException(
    val operation: String,
    val status: Int?,
    val errorCode: String?,
    val speakable: String
) : Exception(speakable) {

    /** True when the service refused the token itself, not the request. */
    val refused: Boolean get() = status == 401 || status == 403

    // Example: "Party invite failed (404 errors.com.epicgames.party.not_found)".
    val logLine: String
        get() = buildString {
            append(operation)
            append(" failed")
            if (status != null) append(" (HTTP ").append(status).append(")")
            if (!errorCode.isNullOrBlank()) append(" [").append(errorCode).append("]")
        }

    companion object {

        /**
         * The party link was refused. The Epic sign-in is still good, so the line
         * never asks for a new sign-in, and it says the app will try again.
         */
        const val PARTY_LINK_REFUSED =
            "The party service did not accept the party link. It will try again."

        /**
         * The party service kept refusing after a fresh token. The line says what
         * still works, because friends and quests never use the party token.
         */
        const val PARTY_UNAVAILABLE =
            "The party service is not answering. Friends and quests still work."

        /**
         * The service refused the action itself (a 403). A fresh party token
         * cannot mend that, so the line never promises another try.
         */
        const val PARTY_REFUSED =
            "The party service refused that. Sending it again will not help."

        /**
         * The service answered, but the body could not be read as a party. Said
         * instead of `no party`, because no party was not what came back.
         */
        const val PARTY_READ_FAILED =
            "The party could not be read. Check your connection, then refresh."

        // The party service answers with
        // {"errorCode":"...","errorMessage":"...","numericErrorCode":1002,...}.
        private val errorCodePattern = Regex("\"errorCode\"\\s*:\\s*\"([^\"]+)\"")

        /** Epic's own error code from a body, or null when the body has none. */
        fun epicErrorCode(body: String): String? =
            errorCodePattern.find(body)?.groupValues?.get(1)

        fun fromResponse(
            operation: String,
            response: PartyResponse,
            speakable: String? = null
        ): PartyException {
            val serviceCode = errorCodePattern.find(response.body)?.groupValues?.get(1)
            return PartyException(
                operation = operation,
                status = response.status,
                errorCode = serviceCode,
                speakable = speakable ?: sentenceFor(operation, response.status)
            )
        }

        fun fromMessage(operation: String, status: Int?, message: String?): PartyException =
            PartyException(
                operation = operation,
                status = status,
                errorCode = null,
                speakable = message ?: sentenceFor(operation, status)
            )

        /**
         * A failed party read that keeps Epic's status and errorCode in the spoken
         * sentence. The raw code is also kept on the exception for the log and for
         * callers that name the cause (an offline friend, for example).
         */
        fun forRead(
            operation: String,
            response: PartyResponse,
            message: String? = null
        ): PartyException {
            val code = epicErrorCode(response.body)
            val base = message ?: sentenceFor(operation, response.status)
            val said = when {
                base == PARTY_READ_FAILED -> base
                code.isNullOrBlank() ->
                    "$base Epic answered HTTP ${response.status}."
                else ->
                    "$base Epic answered HTTP ${response.status}. Epic's errorCode was $code."
            }
            return PartyException(
                operation = operation,
                status = response.status,
                errorCode = code,
                speakable = said
            )
        }

        // Short, plain sentences. One idea each. They say what happened and what
        // the player can do next, because the app speaks them.
        fun sentenceFor(operation: String, status: Int?): String = when (status) {
            400 -> "The party service did not accept the request for $operation. Check the party and try again."
            // The party token was refused. A new sign-in would not mend it.
            401 -> PARTY_LINK_REFUSED
            // A 403 is the action being refused, and it is not sent again.
            403 -> PARTY_REFUSED
            404 -> "The party service could not find that party or player for $operation. It may have closed."
            409 -> "That cannot happen now for $operation. The party changed. Try again."
            429 -> "The party service is busy for $operation. Wait a moment and try again."
            in 500..599 -> "The party service had a problem with $operation. Try again in a moment."
            null -> "The party service did not answer for $operation. Check your connection."
            else -> "The party service refused $operation. It sent code $status."
        }
    }
}
