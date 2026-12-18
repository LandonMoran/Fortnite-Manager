package com.fortnitecloud.endpoint.security

/**
 * Removes token-shaped text from messages before they are shown or logged.
 *
 * The library never prints a token. This object is a second line of defence for
 * text that comes from somewhere else, for example an error message from a server.
 */
object TokenRedactor {

    private const val MASK = "<redacted>"

    private val jwt = Regex("""eyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]*""")

    private val bearer = Regex("""(?i)\b(bearer\s+)([A-Za-z0-9._~+/=-]{8,})""")

    /** A bare Epic token that appears without a `bearer` prefix. */
    private val egToken = Regex("""(?i)\beg1~[A-Za-z0-9._~+/=-]+""")

    private val formField = Regex(
        """(?i)\b(access_token|refresh_token|authorization_code|code)=([^&\s"']+)""",
    )

    private val jsonField = Regex(
        """(?i)("(?:access_token|refresh_token|authorization_code)"\s*:\s*")([^"]+)(")""",
    )

    /** A 32-hex Epic account id, as it appears in URLs and paths. */
    private val accountId = Regex("""(?i)(?<![0-9a-f])[0-9a-f]{32}(?![0-9a-f])""")

    /** Returns [text] with every token-shaped value and account id replaced by `<redacted>`. */
    fun redact(text: String): String {
        var result = jwt.replace(text, MASK)
        result = bearer.replace(result) { match -> match.groupValues[1] + MASK }
        result = egToken.replace(result, MASK)
        result = formField.replace(result) { match -> match.groupValues[1] + "=" + MASK }
        result = jsonField.replace(result) { match -> match.groupValues[1] + MASK + match.groupValues[3] }
        result = accountId.replace(result, MASK)
        return result
    }
}
