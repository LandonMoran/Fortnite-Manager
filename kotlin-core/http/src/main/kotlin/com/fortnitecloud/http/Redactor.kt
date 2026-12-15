package com.fortnitecloud.http

/**
 * Removes token-shaped text, device keys and account ids from anything that is
 * written to a log.
 *
 * The client never writes a token, a device key or an account id to the log in
 * the first place. This object is the second lock: a URL, a header or a reply
 * that carries one by mistake is masked before it reaches the sink.
 */
object Redactor {

    const val MASK = "<redacted>"

    private val jwt = Regex("""eyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]*""")

    private val bearer = Regex("""(?i)\b(bearer\s+)([A-Za-z0-9._~+/=-]{6,})""")

    private val basic = Regex("""(?i)\b(basic\s+)([A-Za-z0-9+/=]{8,})""")

    private val egToken = Regex("""(?i)\beg1~[A-Za-z0-9._~+/=-]+""")

    private val jsonField = Regex(
        """(?i)("(?:access_token|refresh_token|authorization_code|id_token|secret|deviceId|device_id|account_id|accountId)"\s*:\s*")([^"]*)(")"""
    )

    private val formField = Regex(
        """(?i)\b(access_token|refresh_token|authorization_code|device_id|account_id|secret|code)=([^&\s"']+)"""
    )

    private val accountId = Regex("""(?<![0-9a-fA-F])[0-9a-fA-F]{32}(?![0-9a-fA-F])""")

    private val uuid = Regex(
        """\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"""
    )

    /** Returns [text] with every token, device key and account id masked. */
    fun redact(text: String): String {
        var result = jwt.replace(text, MASK)
        result = bearer.replace(result) { match -> match.groupValues[1] + MASK }
        result = basic.replace(result) { match -> match.groupValues[1] + MASK }
        result = egToken.replace(result, MASK)
        result = jsonField.replace(result) { match -> match.groupValues[1] + MASK + match.groupValues[3] }
        result = formField.replace(result) { match -> match.groupValues[1] + "=" + MASK }
        result = uuid.replace(result, MASK)
        result = accountId.replace(result, MASK)
        return result
    }

    /** Redacts a URL before it is logged: the path and query are included. */
    fun redactUrl(url: String): String = redact(url)
}
