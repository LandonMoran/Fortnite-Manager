/**
 * Epic sign-in and token handling for the app, on top of the `epic-auth` module.
 *
 * This replaces the Python `epic_signin_backend` and the auth half of
 * `fortnite_cloud_sync_backend`. The answers are the same JSON text the Python modules returned,
 * so the app's existing parser and the WebView screen do not change.
 *
 * The request itself, including the `User-Agent` line, lives in `epic-auth`
 * (`EpicGamesAuth`); there is no second copy of the header here.
 */
package com.fortnitecloudsync.data.bridge

import com.fortnitecloud.epic.ACCOUNT_BASE_URL
import com.fortnitecloud.epic.EpicGamesAuth
import com.fortnitecloud.epic.EpicSigninBackend
import java.io.File
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

object AuthBridge {

    /** The one session, like the module-level `AUTH` object in the Python backend. */
    private val auth = EpicGamesAuth()

    /** Where the token request writes its steps, or null when it writes none. */
    @Volatile
    private var tracePath: String? = null

    /** A trace path for the current worker thread, so two attempts never share one file. */
    private val threadTracePath = ThreadLocal<String?>()

    // The sign-in pages ----------------------------------------------------------------------

    /** Where to start, and the page that answers with the code. */
    fun startUrls(): String = EpicSigninBackend.startUrls()

    /**
     * One finished page: returns what the browser should do next.
     *
     * `action` is `code`, `load`, `wait` or `stop`, as in the Python module.
     */
    fun readPage(url: String, text: String, source: String): String =
        EpicSigninBackend.readPage(url, text, source)

    /** Start a new sign-in: forget how many times the code was asked for. */
    fun resetSignIn() {
        EpicSigninBackend.reset()
    }

    // The tokens -----------------------------------------------------------------------------

    fun authorizationUrl(): String = auth.getAuthorizationUrl()

    /** The code in a pasted link or text, or null when there is none (Python returned ""). */
    fun extractCodeFromInput(input: String): String? =
        extractCode(input).ifEmpty { null }

    /** The JSON text `exchange_code_login_json` returned, with the same keys. */
    fun exchangeCodeLoginJson(code: String): String {
        val trace = threadTracePath.get() ?: tracePath
        traceStart(trace)
        // Each exchange gets its own object. A worker that is still blocked after
        // a timeout or Leave can then only write its own discarded fields, never
        // the shared session or a newer sign-in.
        val exchangeAuth = EpicGamesAuth()
        val json = exchangeAuth.exchangeCodeLoginJson(code)
        traceAnswer(json, trace)
        return json
    }

    fun verifyToken(): Boolean = auth.verifyToken()

    fun clearSession() {
        auth.clearSession()
    }

    // The session the cloud calls need ---------------------------------------------------------

    fun accessToken(): String? = auth.accessToken

    fun accountId(): String? = auth.accountId

    fun refreshToken(): String? = auth.refreshToken

    /** Put back a session the app kept, so a restart does not look signed out. */
    fun restoreSession(accessToken: String?, accountId: String?, refreshToken: String?) {
        auth.restoreSession(accessToken, accountId, refreshToken)
    }

    // The trace file the app reads while a sign-in hangs ----------------------------------------

    /**
     * Tell the token request where to write its steps, starting empty.
     *
     * The app reads that file while the request is still running, so a request that never
     * returns still shows where it stopped. A folder it cannot write to turns the trace off,
     * as in the Python.
     */
    @Synchronized
    fun setTokenTracePath(path: String?) {
        tracePath = path?.takeIf { it.isNotBlank() }
        val target = tracePath
        if (target != null) {
            try {
                File(target).writeText("")
            } catch (error: Exception) {
                tracePath = null
            }
        }
    }

    /** Give this worker thread its own trace file for one sign-in attempt. */
    fun setThreadTracePath(path: String?) {
        val target = path?.takeIf { it.isNotBlank() }
        threadTracePath.set(target)
        if (target != null) {
            try {
                File(target).writeText("")
            } catch (error: Exception) {
                threadTracePath.set(null)
            }
        }
    }

    fun clearThreadTracePath() {
        threadTracePath.remove()
    }

    @Synchronized
    private fun trace(step: String, target: String?) {
        if (target == null) return
        try {
            File(target).appendText(step + "\n")
        } catch (error: Exception) {
            // A trace that cannot be written must not stop a sign-in.
        }
    }

    /**
     * The steps the Python request wrote before it sent anything: the address lookup and a short
     * connection test on the first IPv4 addresses. A dead IPv6 path is what makes Android hang on
     * this request, so these lines are what says where it stopped.
     */
    private fun traceStart(target: String?) {
        if (target == null) return
        val host = try {
            URI(ACCOUNT_BASE_URL).host ?: ""
        } catch (error: Exception) {
            ""
        }
        trace("built the request for $host", target)

        var ipv4 = listOf<String>()
        try {
            val infos = java.net.InetAddress.getAllByName(host)
            ipv4 = infos.filterIsInstance<Inet4Address>().map { it.hostAddress }.distinct().sorted()
            val ipv6 = infos.filterNot { it is Inet4Address }.map { it.hostAddress }.distinct().sorted()
            trace("lookup gave ${ipv4.size} IPv4 and ${ipv6.size} IPv6 address(es)", target)
        } catch (error: Exception) {
            trace("lookup failed: ${error.message ?: error.javaClass.simpleName}", target)
        }

        for (address in ipv4.take(2)) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(address, 443), 3000)
                }
                trace("connected to the sign-in server at $address", target)
                break
            } catch (error: Exception) {
                trace("no answer from $address: ${error.message ?: error.javaClass.simpleName}", target)
            }
        }

        trace("sent the code to Epic", target)
    }

    /** What Epic answered, read back out of the message the module returned. */
    private fun traceAnswer(json: String, target: String?) {
        if (target == null) return
        val message = jsonStringValue(json, "message") ?: ""
        when {
            json.contains("\"success\": true") -> trace("Epic answered with status 200", target)
            message.startsWith("The sign-in request failed: ") -> {
                val reason = message.removePrefix("The sign-in request failed: ")
                trace("the request failed: $reason", target)
            }
            message.startsWith("Authentication failed: ") -> {
                val rest = message.removePrefix("Authentication failed: ")
                val status = rest.takeWhile { it.isDigit() }
                if (status.isNotEmpty()) trace("Epic answered with status $status", target)
            }
        }
    }

    // The code in a pasted link or text ---------------------------------------------------------

    /** `extract_code_from_input`: the code in a pasted link, a JSON answer or a bare code. */
    private fun extractCode(input: String): String {
        if (input.isEmpty()) return ""
        val trimmed = pyStrip(input)
        val code = extractCodePayload(trimmed)
        if (code.isNotEmpty()) return code

        val compact = trimmed.replace(WHITESPACE, "")
        if (compact != trimmed) {
            val fromCompact = extractCodePayload(compact)
            if (fromCompact.isNotEmpty()) return fromCompact
        }
        return ""
    }

    private fun extractCodePayload(payload: String): String {
        if (payload.isEmpty()) return ""
        val trimmed = pyStrip(payload)

        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            val code = jsonStringValue(trimmed, "authorizationCode")
            if (!code.isNullOrEmpty()) return code
            val redirect = jsonStringValue(trimmed, "redirectUrl")
            if (!redirect.isNullOrEmpty()) {
                val fromRedirect = extractCodeFromUrl(redirect)
                if (fromRedirect.isNotEmpty()) return fromRedirect
            }
        }

        if (trimmed.startsWith("http")) {
            val fromUrl = extractCodeFromUrl(trimmed)
            if (fromUrl.isNotEmpty()) return fromUrl
        }

        AUTH_CODE_FIELD.find(trimmed)?.let { return it.groupValues[1] }

        REDIRECT_URL_FIELD.find(trimmed)?.let { match ->
            val fromRedirect = extractCodeFromUrl(match.groupValues[1])
            if (fromRedirect.isNotEmpty()) return fromRedirect
        }

        if (RAW_CODE.matches(trimmed)) return trimmed
        if (FALLBACK_RAW_CODE.matches(trimmed)) return trimmed
        return ""
    }

    /** The code in a URL's query, or in a link given as plain text. */
    private fun extractCodeFromUrl(urlOrCode: String): String {
        if (urlOrCode.isEmpty()) return ""
        val query = queryOf(urlOrCode)
        parseQuery(query)["code"]?.firstOrNull()?.let { return it }
        CODE_QUERY.find(urlOrCode)?.let { return it.groupValues[1] }
        return ""
    }

    private fun queryOf(url: String): String {
        val question = url.indexOf('?')
        if (question < 0) return ""
        val rest = url.substring(question + 1)
        val hash = rest.indexOf('#')
        return if (hash < 0) rest else rest.substring(0, hash)
    }

    /** `parse_qs` for the one field read here: `+` is a space, `%XX` is a byte. */
    private fun parseQuery(query: String): Map<String, List<String>> {
        if (query.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, MutableList<String>>()
        for (field in query.split('&')) {
            if (field.isEmpty()) continue
            val equals = field.indexOf('=')
            val name = unquotePlus(if (equals >= 0) field.substring(0, equals) else field)
            val value = unquotePlus(if (equals >= 0) field.substring(equals + 1) else "")
            out.getOrPut(name) { mutableListOf() }.add(value)
        }
        return out
    }

    private fun unquotePlus(text: String): String = unquote(text.replace("+", " "))

    private fun unquote(text: String): String {
        if ('%' !in text) return text
        val bytes = java.io.ByteArrayOutputStream(text.length)
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            if (ch == '%' && index + 2 < text.length) {
                val high = hexValue(text[index + 1])
                val low = hexValue(text[index + 2])
                if (high >= 0 && low >= 0) {
                    bytes.write(high * 16 + low)
                    index += 3
                    continue
                }
            }
            val end = if (index + 1 < text.length && Character.isHighSurrogate(ch)) index + 2 else index + 1
            bytes.write(text.substring(index, end).toByteArray(Charsets.UTF_8))
            index = end
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun hexValue(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }

    /**
     * The string value of one key in a JSON object, or null.
     *
     * Only the two string fields this file reads are needed, so the object is scanned rather
     * than decoded. Python needed a valid JSON document first; this reads the same fields and
     * simply accepts a few documents Python would have rejected.
     */
    private fun jsonStringValue(text: String, key: String): String? {
        val marker = "\"$key\""
        var index = text.indexOf(marker)
        while (index >= 0) {
            var scan = index + marker.length
            while (scan < text.length && pyIsSpace(text[scan])) scan++
            if (scan < text.length && text[scan] == ':') {
                scan++
                while (scan < text.length && pyIsSpace(text[scan])) scan++
                if (scan < text.length && text[scan] == '"') {
                    scan++
                    val raw = StringBuilder()
                    var closed = false
                    while (scan < text.length) {
                        val ch = text[scan++]
                        if (ch == '\\' && scan < text.length) {
                            raw.append(ch).append(text[scan++])
                            continue
                        }
                        if (ch == '"') {
                            closed = true
                            break
                        }
                        raw.append(ch)
                    }
                    if (closed) return unescapeJson(raw.toString())
                }
            }
            index = text.indexOf(marker, index + 1)
        }
        return null
    }

    /** The escapes `json.loads` undoes in a string: `\"`, `\\`, `\n`, `\uXXXX` and the rest. */
    private fun unescapeJson(text: String): String {
        if ('\\' !in text) return text
        val out = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            if (ch != '\\' || index + 1 >= text.length) {
                out.append(ch)
                index++
                continue
            }
            val next = text[index + 1]
            index += 2
            when (next) {
                '"' -> out.append('"')
                '\\' -> out.append('\\')
                '/' -> out.append('/')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'u' -> {
                    if (index + 4 <= text.length) {
                        val hex = text.substring(index, index + 4)
                        val value = hex.toIntOrNull(16)
                        if (value != null) {
                            out.append(value.toChar())
                            index += 4
                        } else {
                            out.append("\\u")
                        }
                    } else {
                        out.append("\\u")
                    }
                }
                else -> out.append('\\').append(next)
            }
        }
        return out.toString()
    }

    // Python's own text rules, for the small parts this file needs -------------------------------

    /** `str.strip()`: it also strips the control and non-breaking spaces below U+3000. */
    private fun pyStrip(text: String): String {
        var start = 0
        var end = text.length
        while (start < end && pyIsSpace(text[start])) start++
        while (end > start && pyIsSpace(text[end - 1])) end--
        return text.substring(start, end)
    }

    private fun pyIsSpace(ch: Char): Boolean = when (ch) {
        ' ', '\t', '\n', '\u000B', '\u000C', '\r', '\u001C', '\u001D', '\u001E', '\u001F',
        '\u0085', '\u00A0', '\u1680', '\u2028', '\u2029', '\u202F', '\u205F', '\u3000' -> true
        else -> ch in '\u2000'..'\u200A'
    }

    private val WHITESPACE = Regex("\\s+")

    private val CODE_QUERY = Regex("(?:^|[?&#])code=([^&\\s#]+)", RegexOption.IGNORE_CASE)
    private val AUTH_CODE_FIELD = Regex("[\"']authorizationCode[\"']\\s*:\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val REDIRECT_URL_FIELD = Regex("[\"']redirectUrl[\"']\\s*:\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val RAW_CODE = Regex("^[a-zA-Z0-9]{20,40}$")
    private val FALLBACK_RAW_CODE = Regex("^[A-Za-z0-9._~-]{20,512}$")
}
