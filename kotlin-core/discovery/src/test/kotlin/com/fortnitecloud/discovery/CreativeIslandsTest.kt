package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CreativeIslandsTest {

    private val searchHtml = """
        <html><body>
        <a class="island byepic" href="/island/1111-2222-3333">
          <div class="island-img">
            <img src="https://cdn.example/star_s.jpeg" alt="Star Wars &amp; Tycoon">
            <div class="players"><svg viewBox="0 0 24 24" /> 22.5K</div>
            <div class="players" style="left:auto;right:8px"><svg viewBox="0 0 24 24" /> 95.2%</div>
          </div>
          <h3 class="island-title">Star Wars &amp; Tycoon</h3>
        </a>
        <a href='/island/444455556666' class='island'>
          <img src="https://cdn.example/small_s.jpeg" alt="Small Island">
          <h3 class='island-title'>Small <b>Island</b> &#039;Test&#039;</h3>
          <div class="players"><svg viewBox="0 0 24 24"></svg> 36</div>
        </a>
        <a class="island" href="/island/not-a-code">Not an island card</a>
        </body></html>
    """.trimIndent()

    private val islandJson = """
        {
          "code": "3729-0643-9775",
          "creatorCode": "prettyboy",
          "title": "TILTED ZONE WARS ⭐ (AM)",
          "createdIn": "UEFN",
          "tags": ["zonewars", "free for all"],
          "earnsPayout": true
        }
    """.trimIndent()

    private val privacyInfo = """
        <table><tr><td style="white-space:nowrap">Island Queue Privacy</td><td>Unrestricted</td></tr></table>
    """.trimIndent()

    @Test
    fun `search reads fortnite gg with browser headers and fills the island cards`() {
        val transport = FakeTransport { DiscoveryResponse(200, searchHtml) }
        val islands = CreativeIslands(transport).search("star wars")

        assertEquals(listOf("1111-2222-3333", "4444-5555-6666"), islands.map { it.code })
        assertEquals("Star Wars & Tycoon", islands[0].title)
        assertEquals("Epic Games", islands[0].creator)
        assertEquals(22500, islands[0].playersNow)
        assertEquals("Star Wars & Tycoon, by Epic Games, 22.5 thousand playing now", islands[0].speakable)
        assertEquals("Small Island 'Test'", islands[1].title)
        assertEquals("", islands[1].creator)
        assertEquals(36, islands[1].playersNow)
        assertEquals("Small Island 'Test', 36 playing now", islands[1].speakable)

        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals("https://fortnite.gg/creative?search=star%20wars", request.url)
        assertTrue(request.headers.contains("Referer" to "https://fortnite.gg/"))
        assertTrue(request.headers.any { it.first == "User-Agent" && it.second.contains("Chrome/120") })
        assertTrue(request.headers.any { it.first == "Sec-CH-UA" && it.second.contains("Google Chrome") })
        assertTrue(request.headers.contains("Sec-Fetch-Dest" to "document"))
    }

    @Test
    fun `search falls back to browser TLS direct transport when plain is blocked`() {
        val plain = FakeTransport {
            DiscoveryResponse(403, "<title>Just a moment...</title>")
        }
        val browser = FakeTransport { DiscoveryResponse(200, searchHtml) }
        val islands = CreativeIslands(plain, browser).search("star wars")

        assertEquals(listOf("1111-2222-3333", "4444-5555-6666"), islands.map { it.code })
        assertEquals(1, plain.requests.size)
        val request = browser.requests.single()
        assertEquals("https://fortnite.gg/creative?search=star%20wars", request.url)
        assertTrue(request.headers.contains("Referer" to "https://fortnite.gg/"))
        assertTrue(request.headers.any { it.first == "Sec-CH-UA" && it.second.contains("Google Chrome") })
        assertTrue(request.headers.contains("Sec-CH-UA-Platform" to "\"Windows\""))
    }

    @Test
    fun `search falls back to browser TLS direct transport after a plain connection failure`() {
        val plain = FakeTransport { throw java.io.IOException("connection reset") }
        val browser = FakeTransport { DiscoveryResponse(200, searchHtml) }
        val islands = CreativeIslands(plain, browser).search("star wars")

        assertEquals(listOf("1111-2222-3333", "4444-5555-6666"), islands.map { it.code })
        assertEquals(1, plain.requests.size)
        assertEquals(
            "https://fortnite.gg/creative?search=star%20wars",
            browser.requests.single().url,
        )
    }

    @Test
    fun `a failed page read is one plain sentence and no address`() {
        val plain = FakeTransport { DiscoveryResponse(500, "") }
        val browser = FakeTransport { DiscoveryResponse(500, "") }
        val failure = assertThrows(DiscoveryFailure::class.java) {
            CreativeIslands(plain, browser).search("star wars")
        }
        assertEquals(CreativeIslands.SEARCH_FAILED, failure.message)
        assertTrue(failure.message!!.endsWith("."))
        assertTrue(!failure.message!!.contains("http", ignoreCase = true))
        assertEquals(1, plain.requests.size)
        assertEquals(1, browser.requests.size)
    }

    @Test
    fun `search fails directly when both fortnite gg transports refuse and sends no proxy request`() {
        val refusal = DiscoveryResponse(403, "<title>Just a moment...</title>")
        val plain = FakeTransport { refusal }
        val browser = FakeTransport { refusal }
        val failure = assertThrows(DiscoveryFailure::class.java) {
            CreativeIslands(plain, browser).search("star wars")
        }
        assertEquals(CreativeIslands.SEARCH_FAILED, failure.message)
        assertEquals(
            listOf("https://fortnite.gg/creative?search=star%20wars"),
            plain.requests.map { it.url },
        )
        assertEquals(
            listOf("https://fortnite.gg/creative?search=star%20wars"),
            browser.requests.map { it.url },
        )
    }

    @Test
    fun `a failed direct connection is one plain sentence and no further request`() {
        val plain = FakeTransport { throw java.io.IOException("connection reset") }
        val browser = FakeTransport { throw java.io.IOException("connection reset") }
        val failure = assertThrows(DiscoveryFailure::class.java) {
            CreativeIslands(plain, browser).search("star wars")
        }
        assertEquals(CreativeIslands.SEARCH_FAILED, failure.message)
        assertEquals(1, plain.requests.size)
        assertEquals(1, browser.requests.size)
        assertEquals(
            "https://fortnite.gg/creative?search=star%20wars",
            plain.requests.single().url,
        )
        assertEquals(
            "https://fortnite.gg/creative?search=star%20wars",
            browser.requests.single().url,
        )
    }

    @Test
    fun `a cloudflare challenge body is refused with no island data`() {
        val transport = FakeTransport {
            DiscoveryResponse(200, "<html><title>Just a moment...</title></html>")
        }
        val failure = assertThrows(DiscoveryFailure::class.java) {
            CreativeIslands(transport, transport).search("star wars")
        }
        assertEquals(CreativeIslands.SEARCH_FAILED, failure.message)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun `the current cloudflare challenge page is refused with no island data`() {
        val challenge = """
            <html><head><title>Fortnite.GG</title></head><body>
            <div id="challenge-running"></div><div id="challenge-body-text"></div>
            <script>window._cf_chl_opt = {};</script>
            </body></html>
        """.trimIndent()
        val transport = FakeTransport { DiscoveryResponse(200, challenge) }
        val failure = assertThrows(DiscoveryFailure::class.java) {
            CreativeIslands(transport, transport).search("star wars")
        }
        assertEquals(CreativeIslands.SEARCH_FAILED, failure.message)
    }

    @Test
    fun `by code normalizes the code and reads Epic public island data`() {
        val transport = FakeTransport { DiscoveryResponse(200, islandJson) }
        val island = CreativeIslands(transport).byCode("372906439775")

        assertEquals("3729-0643-9775", island?.code)
        assertEquals("TILTED ZONE WARS ⭐ (AM)", island?.title)
        assertEquals("prettyboy", island?.creator)
        assertNull(island?.playersNow)

        val request = transport.requests.single()
        assertEquals(
            "https://api.fortnite.com/ecosystem/v1/islands/3729-0643-9775",
            request.url,
        )
        assertEquals(
            listOf("Content-Type" to "application/json", "User-Agent" to "FA11y/1.0"),
            request.headers,
        )
    }

    @Test
    fun `by code does not use the browser fallback for Epic data`() {
        val plain = FakeTransport { DiscoveryResponse(404, """{"errors":[{"code":"not_found"}]}""") }
        val browser = FakeTransport {
            throw AssertionError("browser fallback must not be called for Epic data")
        }
        assertNull(CreativeIslands(plain, browser).byCode("0000-0000-0000"))
        assertTrue(browser.requests.isEmpty())
    }

    @Test
    fun `an unknown code is null and a bad code sends nothing`() {
        val unknown = FakeTransport { DiscoveryResponse(404, """{"errors":[{"code":"not_found"}]}""") }
        assertNull(CreativeIslands(unknown).byCode("0000-0000-0000"))

        val noCall = FakeTransport { DiscoveryResponse(200, islandJson) }
        val failure = assertThrows(DiscoveryFailure::class.java) {
            CreativeIslands(noCall).byCode("1234")
        }
        assertEquals(CreativeIslands.BAD_CODE, failure.message)
        assertTrue(noCall.requests.isEmpty())
    }

    @Test
    fun `privacy reads the island queue privacy row from fortnite gg`() {
        val transport = FakeTransport { DiscoveryResponse(200, privacyInfo) }
        assertEquals(IslandPrivacy.PARTY_CHOICE, CreativeIslands(transport).privacy("3729-0643-9775"))
        assertEquals("https://fortnite.gg/island/3729-0643-9775/info", transport.requests.single().url)

        val public = FakeTransport { DiscoveryResponse(200, privacyInfo.replace("Unrestricted", "Public")) }
        assertEquals(IslandPrivacy.PUBLIC, CreativeIslands(public).privacy("3729-0643-9775"))

        val private = FakeTransport { DiscoveryResponse(200, privacyInfo.replace("Unrestricted", "Private")) }
        assertEquals(IslandPrivacy.PRIVATE, CreativeIslands(private).privacy("3729-0643-9775"))

        val missing = FakeTransport { DiscoveryResponse(200, "<table></table>") }
        assertEquals(IslandPrivacy.UNKNOWN, CreativeIslands(missing).privacy("3729-0643-9775"))
    }

    @Test
    fun `privacy falls back to browser TLS direct transport when plain is blocked`() {
        val plain = FakeTransport { DiscoveryResponse(403, "Just a moment...") }
        val browser = FakeTransport { DiscoveryResponse(200, privacyInfo) }
        assertEquals(
            IslandPrivacy.PARTY_CHOICE,
            CreativeIslands(plain, browser).privacy("3729-0643-9775"),
        )
        assertEquals(1, plain.requests.size)
        assertEquals(
            "https://fortnite.gg/island/3729-0643-9775/info",
            browser.requests.single().url,
        )
        assertTrue(
            browser.requests.single().headers.any {
                it.first == "Sec-CH-UA" && it.second.contains("Google Chrome")
            }
        )
    }

    @Test
    fun `privacy fails when both fortnite gg transports refuse and sends no proxy request`() {
        val refusal = DiscoveryResponse(403, "Just a moment...")
        val plain = FakeTransport { refusal }
        val browser = FakeTransport { refusal }
        val failure = assertThrows(DiscoveryFailure::class.java) {
            CreativeIslands(plain, browser).privacy("372906439775")
        }
        assertEquals(CreativeIslands.PRIVACY_FAILED, failure.message)
        assertEquals(
            listOf("https://fortnite.gg/island/3729-0643-9775/info"),
            plain.requests.map { it.url },
        )
        assertEquals(
            listOf("https://fortnite.gg/island/3729-0643-9775/info"),
            browser.requests.map { it.url },
        )
    }

    @Test
    fun `privacy values have plain labels`() {
        assertEquals("Public", IslandPrivacy.PUBLIC.label)
        assertEquals("Private", IslandPrivacy.PRIVATE.label)
        assertEquals("Party choice", IslandPrivacy.PARTY_CHOICE.label)
        assertEquals("Not read", IslandPrivacy.UNKNOWN.label)
    }
}
