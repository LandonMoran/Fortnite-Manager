package com.fortnitecloudsync.locker

// One failure of the Locker service, with a sentence a screen reader can say as
// it is. The status and the service code stay for the log.
class LockerException(
    val status: Int?,
    val errorCode: String?,
    val speakable: String
) : Exception(speakable) {

    companion object {
        private val errorCodePattern = Regex("\"errorCode\"\\s*:\\s*\"([^\"]+)\"")

        fun fromResponse(operation: String, status: Int, body: String): LockerException =
            LockerException(status, errorCodePattern.find(body)?.groupValues?.get(1), sentenceFor(operation, status))

        fun fromMessage(status: Int?, speakable: String): LockerException =
            LockerException(status, null, speakable)

        // Short, plain sentences. One idea each.
        fun sentenceFor(operation: String, status: Int): String = when (status) {
            400 -> "The locker service did not accept $operation. Try again."
            401 -> "The locker service refused $operation. Please sign in again."
            403 -> "The locker service refused $operation. A new sign-in will not help."
            404 -> "The locker service could not find your locker for $operation."
            429 -> "The locker service is busy for $operation. Wait a moment and try again."
            in 500..599 -> "The locker service had a problem with $operation. Try again in a moment."
            else -> "The locker service refused $operation. It sent code $status."
        }
    }
}
