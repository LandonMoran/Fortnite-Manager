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

    // Example: "Party invite failed (404 errors.com.epicgames.party.not_found)".
    val logLine: String
        get() = buildString {
            append(operation)
            append(" failed")
            if (status != null) append(" (HTTP ").append(status).append(")")
            if (!errorCode.isNullOrBlank()) append(" [").append(errorCode).append("]")
        }

    companion object {

        // The party service answers with
        // {"errorCode":"...","errorMessage":"...","numericErrorCode":1002,...}.
        private val errorCodePattern = Regex("\"errorCode\"\\s*:\\s*\"([^\"]+)\"")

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

        // Short, plain sentences. One idea each. They say what happened and what
        // the player can do next, because the app speaks them.
        fun sentenceFor(operation: String, status: Int?): String = when (status) {
            400 -> "The party service did not accept the request for $operation. Check the party and try again."
            401, 403 -> "The party service refused $operation. Please sign in again."
            404 -> "The party service could not find that party or player for $operation. It may have closed."
            409 -> "That cannot happen now for $operation. The party changed. Try again."
            429 -> "The party service is busy for $operation. Wait a moment and try again."
            in 500..599 -> "The party service had a problem with $operation. Try again in a moment."
            null -> "The party service did not answer for $operation. Check your connection."
            else -> "The party service refused $operation. It sent code $status."
        }
    }
}
