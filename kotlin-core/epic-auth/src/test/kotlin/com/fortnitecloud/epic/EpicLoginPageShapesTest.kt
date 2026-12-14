package com.fortnitecloud.epic

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * FA11y's own sign-in tests (`tests/test_epic_login.py`), as Kotlin tests.
 *
 * The three page shapes are the ones a phone's WebView really hands back for Epic's reply:
 * plain JSON, JSON inside `<pre>` with the source escaped, and the JSON as a browser's viewer
 * draws it (`<span class="key">`), where the braces are no longer in the text.
 */
class EpicLoginPageShapesTest {
    private val warning =
        "Do not share this code with any 3rd party service. It allows full access to your Epic account."

    // What Epic answers when the browser is not signed in (captured from the live endpoint).
    private val signedOut =
        """{"warning":"$warning","redirectUrl":"https://accounts.epicgames.com/fnauth",""" +
            """"authorizationCode":null,"exchangeCode":null,"sid":null}"""

    // The same answer for a browser that is signed in to Fortnite.
    private val signedIn =
        """{"warning":"$warning","redirectUrl":"https://accounts.epicgames.com/fnauth?code=abc123",""" +
            """"authorizationCode":"abc123","exchangeCode":null,"sid":null}"""

    private val codePage =
        "https://www.epicgames.com/id/api/redirect?clientId=cid&responseType=code"

    private fun action(answer: String) =
        JsonParser.parseString(answer).asJsonObject

    @Test
    fun `a signed out reply has no code`() {
        val reply = parseRedirectResponse(signedOut)
        assertNull(reply?.code)
        assertEquals("https://accounts.epicgames.com/fnauth", reply?.destination)
    }

    @Test
    fun `a signed in reply gives the code`() {
        assertEquals("abc123", parseRedirectResponse(signedIn)?.code)
    }

    @Test
    fun `the code comes from the redirect when the code field is missing`() {
        val text =
            """{"redirectUrl":"https://accounts.epicgames.com/fnauth?code=fromurl&state=x"}"""
        assertEquals("fromurl", parseRedirectResponse(text)?.code)
    }

    /** Shape 1: the JSON the page shows, as plain text. */
    @Test
    fun `the reply is found in a formatted page text`() {
        val text = "{\n  \"warning\": \"$warning\",\n  " +
            "\"redirectUrl\": \"https://accounts.epicgames.com/fnauth?code=abc123\",\n  " +
            "\"authorizationCode\": \"abc123\"\n}"
        assertEquals("abc123", parseRedirectResponse("Pretty-print\n$text")?.code)
    }

    /** Shape 2: page source, with the JSON inside `<pre>` and the source escaped. */
    @Test
    fun `the reply is found in page source with escaped characters`() {
        val source = "<html><head><meta charset=\"utf-8\"></head><body><pre>" +
            "{\"redirectUrl\":\"https://accounts.epicgames.com/fnauth?code=abc123&amp;state=x\"," +
            "\"authorizationCode\":\"abc123\"}</pre><div class=\"json-formatter-container\"></div>" +
            "</body></html>"
        assertEquals("abc123", parseRedirectResponse(source)?.code)
    }

    /** Shape 3: the browser's JSON viewer, which drops the braces into their own spans. */
    @Test
    fun `the reply is found in a browser formatted page`() {
        val source = "<div class=\"json-formatter-container\"><span>{</span>" +
            "<span class=\"key\">\"redirectUrl\"</span>: " +
            "<span class=\"string\">\"https://accounts.epicgames.com/fnauth?code=abc123\"</span>, " +
            "<span class=\"key\">\"authorizationCode\"</span>: " +
            "<span class=\"string\">\"abc123\"</span><span>}</span></div>"
        assertEquals("abc123", parseRedirectResponse(source)?.code)
    }

    @Test
    fun `the reply is found when the web view returns it as a json string`() {
        // The Python test passes json.dumps(SIGNED_IN): the same document, quoted.
        val quoted = com.google.gson.JsonPrimitive(signedIn).toString()
        assertEquals("abc123", parseRedirectResponse(quoted)?.code)
    }

    @Test
    fun `the first text with a reply wins`() {
        assertNull(parseRedirectResponse("", "nothing here", signedOut, signedIn)?.code)
    }

    @Test
    fun `a page without a reply gives none`() {
        assertNull(parseRedirectResponse("", "<html><body>Epic Games</body></html>"))
        assertNull(parseRedirectResponse("{\"redirectUrl\": broken"))
    }

    @Test
    fun `the log form of a url leaves the query out`() {
        assertEquals(
            "https://accounts.epicgames.com/fnauth",
            safeUrl("https://accounts.epicgames.com/fnauth?code=secret")
        )
    }

    @Test
    fun `only fortnites own redirect counts as a code`() {
        assertEquals("abc", codeFromAuthUrl("https://accounts.epicgames.com/fnauth?code=abc"))
        assertNull(codeFromAuthUrl("https://www.epicgames.com/id/login/google/callback?code=abc&state=x"))
        assertNull(codeFromAuthUrl("https://evil.example/fnauth?code=abc"))
        assertNull(codeFromAuthUrl("https://accounts.epicgames.com/fnauth"))
        assertNull(codeFromAuthUrl(""))
    }

    @Test
    fun `the pages of the sign in are told apart`() {
        assertEquals(true, isRedirectEndpoint(codePage))
        assertEquals(false, isRedirectEndpoint("https://www.epicgames.com/id/login"))
        assertEquals(true, isFnauthPage(FNAUTH_URL))
        assertEquals(true, isFnauthPage("$FNAUTH_URL/"))
        assertEquals(
            false,
            isFnauthPage("https://accounts.epicgames.com/auth/login?clientId=1&returnPath=%2Ffnauth")
        )
        assertEquals(
            true,
            isLoginPage("https://accounts.epicgames.com/auth/login?clientId=1&returnPath=%2Ffnauth")
        )
        assertEquals(true, isLoginPage("https://www.epicgames.com/id/login?lang=en"))
        assertEquals(false, isLoginPage(FNAUTH_URL))
    }

    // 1.0.51: the browser starts on the page with the form. `fnauth` answers a signed-out
    // browser with a redirect to that page and a different Epic client, so starting there
    // gained nothing and left the browser blank.
    @Test
    fun `the sign in starts on the page with the form`() {
        val start = action(EpicSigninBackend.startUrls())
        assertEquals(EPIC_LOGIN_URL, start["login"].asString)
        assertEquals(FNAUTH_URL, start["fnauth"].asString)
    }

    // The three shapes again, through the code that the screen calls: Epic's reply is read
    // from the page text and from the page source, and the code comes out of either.
    @Test
    fun `every page shape gives the code through the sign in reader`() {
        EpicSigninBackend.reset()
        val plain = action(EpicSigninBackend.readPage(codePage, signedIn, ""))
        assertEquals("code", plain["action"].asString, "plain text")
        assertEquals("abc123", plain["code"].asString)

        EpicSigninBackend.reset()
        val source = "<html><body><pre>" +
            signedIn.replace("&", "&amp;") + "</pre></body></html>"
        val fromSource = action(EpicSigninBackend.readPage(codePage, "", source))
        assertEquals("code", fromSource["action"].asString, "page source")
        assertEquals("abc123", fromSource["code"].asString)

        EpicSigninBackend.reset()
        val viewer = "<div class=\"json-formatter-container\"><span>{</span>" +
            "<span class=\"key\">\"redirectUrl\"</span>: " +
            "<span class=\"string\">\"https://accounts.epicgames.com/fnauth?code=abc123\"</span>, " +
            "<span class=\"key\">\"authorizationCode\"</span>: " +
            "<span class=\"string\">\"abc123\"</span><span>}</span></div>"
        val fromViewer = action(EpicSigninBackend.readPage(codePage, "", viewer))
        assertEquals("code", fromViewer["action"].asString, "browser viewer")
        assertEquals("abc123", fromViewer["code"].asString)
    }

    @Test
    fun `a code in the url is taken without reading the page`() {
        EpicSigninBackend.reset()
        val answer = action(
            EpicSigninBackend.readPage("https://accounts.epicgames.com/fnauth?code=zzz", "", "")
        )
        assertEquals("code", answer["action"].asString)
        assertEquals("zzz", answer["code"].asString)
        assertEquals("https://accounts.epicgames.com/fnauth", answer["page"].asString)
    }

    @Test
    fun `a signed out reply goes back to the sign in page once`() {
        EpicSigninBackend.reset()
        val first = action(EpicSigninBackend.readPage(codePage, signedOut, ""))
        assertEquals("load", first["action"].asString, "the reply names Fortnite's own page")
        assertEquals(FNAUTH_URL, first["url"].asString)
        assertEquals(NOT_SIGNED_IN, first["message"].asString)

        // The same destination is followed only once, so it cannot loop.
        val second = action(EpicSigninBackend.readPage(codePage, signedOut, ""))
        assertEquals("stop", second["action"].asString)
        assertEquals(NOT_SIGNED_IN, second["message"].asString)
        assertEquals(
            EPIC_LOGIN_URL,
            second["url"].asString,
            "he is never left on Epic's reply, and the page he gets is the one with the form"
        )
    }

    @Test
    fun `an unreadable reply keeps the reader reading`() {
        EpicSigninBackend.reset()
        val answer = action(EpicSigninBackend.readPage(codePage, "{\"weird\":", "<html>"))
        assertEquals("wait", answer["action"].asString, "the reply can arrive late")
    }
}
