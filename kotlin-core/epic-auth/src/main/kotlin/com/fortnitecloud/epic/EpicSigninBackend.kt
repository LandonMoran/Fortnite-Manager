/**
 * Epic Games sign-in for the app's in-app browser, ported from FA11y's
 * `lib/guis/epic_browser_login.py` (the `overhaul` branch).
 *
 * The browser starts on Epic's sign-in page (`https://www.epicgames.com/id/login`). 1.0.50 started
 * on `https://accounts.epicgames.com/fnauth` instead, but that address answers with a redirect to
 * the sign-in page and a different Epic client id, and it made the page blank in the browser.
 * The code is asked for on every page that looks signed in, as before. Once the user is signed
 * in, the app asks Epic's redirect page for the code.
 *
 * The ask is a once-per-page rule (FA11y's `_redirect_requested`), not a budget spent across the
 * whole sign-in, so the sign-in pages can never use up the try the code page needs. The ask is
 * armed again when a sign-in page loads, and FA11y's `MAX_AUTO_ATTEMPTS` still stops a loop.
 * A reply with a null code and an Epic redirect is followed once (FA11y's `_followed`).
 *
 * The browser only loads URLs and hands each page here, so every decision is made in this
 * plain-JVM code. The answers are the same JSON text the Python module returns, so the Compose
 * screens read them the same way.
 */
package com.fortnitecloud.epic

// The public Fortnite game client id. Epic ships it inside the game client and
// every public tool uses it. It is not Landon's key, not a secret, and never a
// user credential: it only identifies the game client to Epic's sign-in service.
const val EPIC_CLIENT_ID = "ec684b8c687f479fadea3cb2ad83f5c6"

// The Epic Games Store launcher client. This is the Basic credential the EOS
// token routes accept: the live call for the party and the locker answered 200
// with it, and 401 with the game client. It is published inside the launcher,
// not a user secret.
const val EPIC_LAUNCHER_CLIENT_ID = "34a02cf8f4414e29b15921876da36f9a"
const val EPIC_LAUNCHER_CLIENT_SECRET = "daafbccc737745039dfe53949c76ccf"
const val EPIC_LOGIN_URL = "https://www.epicgames.com/id/login"
const val EPIC_ACCOUNT_URL = "https://www.epicgames.com/account/personal"
const val EPIC_REDIRECT_URL =
    "https://www.epicgames.com/id/api/redirect?clientId=ec684b8c687f479fadea3cb2ad83f5c6&responseType=code"

/** How long the browser keeps reading Epic's reply after asking for a code. */
const val REDIRECT_WAIT_SECONDS = 8.0

/** How long it waits for the page to report that it loaded before reading it anyway. */
const val REDIRECT_LOADED_GRACE = 4.0

/** Epic's pages can look signed in before the sign in is done, so only this many ways back. */
const val MAX_AUTO_ATTEMPTS = 2

const val NOT_SIGNED_IN =
    "Epic says you are not signed in to Fortnite yet. Sign in on the page, then try again."

/** Said when a page cannot be read, so sign-in never stops without a word. */
const val PAGE_UNREADABLE = "Epic's page could not be read. Try again."

/** The pages FA11y treats as "signed in" (`_is_logged_in_url`). */
private val LOGGED_IN_MARKERS = listOf(
    "epicgames.com/account",
    "epicgames.com/store",
    "epicgames.com/id/logout",
    "fortnite.com",
    "store.epicgames.com",
    "launcher.store.epicgames.com",
)

/** True on a page that shows the browser is signed in (FA11y's `_is_logged_in_url`). */
fun isLoggedInUrl(url: String?): Boolean {
    if (isFnauthPage(url)) return true
    val lowered = (url ?: "").lowercase()
    if ("epicgames.com/id/login" in lowered) return false
    return LOGGED_IN_MARKERS.any { it in lowered }
}

object EpicSigninBackend {
    private var autoAttempts = 0
    private var autoHold = false
    private var redirectRequested = false
    private val followed = LinkedHashSet<String>()

    /** Start a new sign-in: forget the tries and the redirects already followed. */
    @Synchronized
    fun reset() {
        autoAttempts = 0
        autoHold = false
        redirectRequested = false
        followed.clear()
    }

    /**
     * Where to start, and the page that answers with the code.
     *
     * The start page is Epic's sign-in page. It is the page `accounts.epicgames.com/fnauth`
     * sends a signed-out browser to, so the browser ends there anyway, and it is the page that
     * shows the form he has to fill in.
     */
    @Synchronized
    fun startUrls(): String {
        reset()
        return PyJson.dumps(
            linkedMapOf(
                "ok" to true,
                "login" to EPIC_LOGIN_URL,
                "redirect" to EPIC_REDIRECT_URL,
                "fnauth" to FNAUTH_URL,
            )
        )
    }

    private fun epicUrl(url: String?): Boolean {
        val parsed = PyText.urlParse(url ?: "")
        val host = parsed.hostname ?: ""
        return parsed.scheme == "https" && (host == "epicgames.com" || host.endsWith(".epicgames.com"))
    }

    /** One finished page: what the app should do next. */
    @Synchronized
    fun readPage(url: String?, text: String?, source: String?): String {
        return try {
            reply(url ?: "", text ?: "", source ?: "")
        } catch (error: Exception) {
            // A broken page must not break sign-in, and it must not stop it silently either:
            // the app gets one plain sentence that says what happened.
            pageError(url)
        }
    }

    /**
     * The answer for a page the reader could not handle: one plain sentence, and the page
     * without its query, so no sign-in code is repeated.
     */
    internal fun pageError(url: String?): String = PyJson.dumps(
        linkedMapOf(
            "ok" to false,
            "action" to "wait",
            "message" to PAGE_UNREADABLE,
            "page" to safeUrl(url ?: ""),
        )
    )

    private fun reply(url: String, text: String, source: String): String {
        val page = safeUrl(url)

        // 1. A code in Fortnite's own redirect is the sign-in itself.
        codeFromAuthUrl(url)?.let { code ->
            return PyJson.dumps(
                linkedMapOf("ok" to true, "action" to "code", "code" to code, "page" to page)
            )
        }

        // 2. Epic's redirect page: read the reply before deciding anything else.
        if (isRedirectEndpoint(url)) {
            val parsed = parseRedirectResponse(text, source)
            if (parsed == null) {
                // Nothing readable yet. The page may fill the answer in late, so the browser
                // keeps reading it for REDIRECT_WAIT_SECONDS.
                return wait(page)
            }
            val code = parsed.code
            if (!code.isNullOrEmpty()) {
                return PyJson.dumps(
                    linkedMapOf("ok" to true, "action" to "code", "code" to code, "page" to page)
                )
            }
            val destination = PyText.strip(parsed.destination ?: "")
            if (destination.isNotEmpty() && epicUrl(destination) && destination !in followed) {
                // An intermediate redirect may still reuse the saved browser session, and a
                // browser signed in on Epic's site alone is sent back to the sign-in page.
                followed.add(destination)
                return PyJson.dumps(
                    linkedMapOf(
                        "ok" to true,
                        "action" to "load",
                        "url" to destination,
                        "message" to NOT_SIGNED_IN,
                        "page" to page,
                    )
                )
            }
            // Epic answered, and it named no usable code: the browser is not signed in to
            // Fortnite. Say so, and put the sign-in page back so he is never left on Epic's
            // reply. The ask is held until a sign-in page loads again.
            autoHold = true
            return PyJson.dumps(
                linkedMapOf(
                    "ok" to true,
                    "action" to "stop",
                    "message" to NOT_SIGNED_IN,
                    "url" to EPIC_LOGIN_URL,
                    "page" to page,
                )
            )
        }

        // 3. Back on a sign-in page: whatever signed-in page comes next is a real sign in,
        // and the ask is armed again for it.
        if (isLoginPage(url)) {
            autoHold = false
            autoAttempts = 0
            redirectRequested = false
            return wait(page)
        }

        // 4. A page that shows the browser is signed in: ask for the code, once for this page.
        if (isLoggedInUrl(url)) {
            if (autoHold || redirectRequested || autoAttempts >= MAX_AUTO_ATTEMPTS) {
                return wait(page)
            }
            redirectRequested = true
            autoAttempts += 1
            return PyJson.dumps(
                linkedMapOf("ok" to true, "action" to "load", "url" to EPIC_REDIRECT_URL, "page" to page)
            )
        }

        // 5. Every other page, including the sign-in page, waits for the person.
        return wait(page)
    }

    private fun wait(page: String): String =
        PyJson.dumps(linkedMapOf("ok" to true, "action" to "wait", "page" to page))

    /** The sentence to show when Epic refuses the code. */
    fun describeFailure(detail: String? = null): String {
        val reason = PyText.strip(detail ?: "")
        if (reason.isEmpty()) return "Epic did not give a sign-in code. Try again."
        return "Epic refused the sign-in code: $reason"
    }
}
