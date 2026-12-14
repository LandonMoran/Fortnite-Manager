/**
 * Epic Games sign-in for the app's in-app browser, ported from `epic_signin_backend.py`.
 *
 * The browser starts on Epic's own sign-in page. Once the user is signed in there, the app asks
 * for a code with Epic's redirect page. Epic only fills the code in when the browser is signed
 * in to Fortnite's own sign-in (`accounts.epicgames.com/fnauth`). Without a code the app goes
 * back to the sign-in page and says why, exactly as FA11y does, and stops after two automatic
 * tries.
 *
 * The browser only loads URLs and hands each finished page here, so every decision is made in
 * this plain-JVM code. The answers are the same JSON text the Python module returns, so the
 * Compose screens can read them the same way.
 */
package com.fortnitecloud.epic

// The public Fortnite game client id. Epic ships it inside the game client and
// every public tool uses it. It is not Landon's key, not a secret, and never a
// user credential: it only identifies the game client to Epic's sign-in service.
const val EPIC_CLIENT_ID = "ec684b8c687f479fadea3cb2ad83f5c6"
const val EPIC_LOGIN_URL = "https://www.epicgames.com/id/login"
const val EPIC_REDIRECT_URL =
    "https://www.epicgames.com/id/api/redirect?clientId=ec684b8c687f479fadea3cb2ad83f5c6&responseType=code"

/** Epic's pages can look signed in before the sign in is done, so only this many tries are made. */
const val MAX_AUTO_ATTEMPTS = 2

const val NOT_SIGNED_IN =
    "Epic says you are not signed in to Fortnite yet. Sign in on the page, then try again."

/** Said when a page cannot be read, so sign-in never stops without a word. */
const val PAGE_UNREADABLE = "Epic's page could not be read. Try again."

object EpicSigninBackend {
    private var asked = 0

    /** Start a new sign-in: forget how many times the code was asked for. */
    @Synchronized
    fun reset() {
        asked = 0
    }

    /** Where to start, and the page that answers with the code. */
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

        codeFromAuthUrl(url)?.let { code ->
            return PyJson.dumps(
                linkedMapOf("ok" to true, "action" to "code", "code" to code, "page" to page)
            )
        }

        if (isRedirectEndpoint(url)) {
            val parsed = parseRedirectResponse(text, source)
            val code = parsed?.code
            if (!code.isNullOrEmpty()) {
                return PyJson.dumps(
                    linkedMapOf("ok" to true, "action" to "code", "code" to code, "page" to page)
                )
            }
            val destination = parsed?.destination ?: ""
            if (destination.isNotEmpty() && epicUrl(destination) && asked < MAX_AUTO_ATTEMPTS) {
                asked += 1
                return PyJson.dumps(
                    linkedMapOf("ok" to true, "action" to "load", "url" to destination, "page" to page)
                )
            }
            if (asked < MAX_AUTO_ATTEMPTS) {
                asked += 1
                return PyJson.dumps(
                    linkedMapOf(
                        "ok" to true,
                        "action" to "load",
                        "url" to EPIC_LOGIN_URL,
                        "message" to NOT_SIGNED_IN,
                        "page" to page,
                    )
                )
            }
            return PyJson.dumps(
                linkedMapOf(
                    "ok" to true,
                    "action" to "stop",
                    "message" to NOT_SIGNED_IN,
                    "page" to page,
                )
            )
        }

        if (asked < MAX_AUTO_ATTEMPTS &&
            (isFnauthPage(url) || "epicgames.com/account" in url || "store.epicgames.com" in url)
        ) {
            // Signed in, or already signed in: ask Epic's redirect page for the code.
            asked += 1
            return PyJson.dumps(
                linkedMapOf("ok" to true, "action" to "load", "url" to EPIC_REDIRECT_URL, "page" to page)
            )
        }

        // The sign-in page, and every other page, waits for the user.
        return wait(url)
    }

    private fun wait(url: String): String =
        PyJson.dumps(linkedMapOf("ok" to true, "action" to "wait", "page" to safeUrl(url)))

    /** The sentence to show when Epic refuses the code. */
    fun describeFailure(detail: String? = null): String {
        val reason = PyText.strip(detail ?: "")
        if (reason.isEmpty()) return "Epic did not give a sign-in code. Try again."
        return "Epic refused the sign-in code: $reason"
    }
}
