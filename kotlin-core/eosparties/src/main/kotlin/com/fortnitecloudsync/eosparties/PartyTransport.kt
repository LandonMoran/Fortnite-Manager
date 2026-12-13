package com.fortnitecloudsync.eosparties

// The party module speaks to one HTTP service and nothing else, so the whole
// network surface is three small types. Tests swap in a fake transport and
// compare the exact request string; the app swaps in UrlConnectionTransport.
data class PartyRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String?,
    // A big read asks for gzip by name. It is off unless the caller asks, so a
    // small call and a ported call send the header their reference sends.
    val gzip: Boolean = false
)

data class PartyResponse(
    val status: Int,
    val body: String,
    // Response headers. The chat service sends Retry-After with a 429, and the
    // caller needs it. Empty for the transports and tests that do not set it.
    val headers: Map<String, String> = emptyMap()
) {
    val isSuccess: Boolean get() = status in 200..299

    fun header(name: String): String? = headers.entries
        .firstOrNull { it.key.equals(name, ignoreCase = true) }
        ?.value
}

interface PartyTransport {
    fun send(request: PartyRequest): PartyResponse
}

// One user agent for every Epic call the app makes, party and chat alike. The
// services log it, so it names the app and nothing else. There is no second
// value anywhere in these modules.
object EpicUserAgent {
    const val VALUE = "FortniteCloudSync/1.0 (EOS)"
}
