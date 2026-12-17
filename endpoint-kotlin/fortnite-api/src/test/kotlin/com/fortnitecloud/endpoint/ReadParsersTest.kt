package com.fortnitecloud.endpoint

import com.fortnitecloud.endpoint.http.AccessTokenProvider
import com.fortnitecloud.endpoint.http.MalformedResponseException
import com.fortnitecloud.endpoint.http.MnemonicNotFoundException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ReadParsersTest {

    private lateinit var server: MockServer

    @BeforeEach
    fun setUp() {
        server = MockServer()
    }

    @AfterEach
    fun tearDown() {
        server.close()
    }

    private fun endpoints() = ServiceEndpoints(
        creativeBase = server.baseUrl,
        linksBase = server.baseUrl,
    )

    @Test
    fun `creative rejects a malformed results value and a malformed entry`() {
        val creative = CreativeClient(AccessTokenProvider { "token" }, endpoints())
        val path = "/fortnite/api/game/v2/creative/favorites/me"

        server.on("GET", path, MockResponse(200, """{"results":"none"}"""))
        assertThrows(MalformedResponseException::class.java) { creative.favorites("me") }

        server.on("GET", path, MockResponse(200, """{"results":[{"linkCode":42}]}"""))
        assertThrows(MalformedResponseException::class.java) { creative.favorites("me") }

        server.on(
            "GET",
            path,
            MockResponse(200, """{"results":[{"linkCode":"1234-5678-9012","linkType":17}]}"""),
        )
        assertThrows(MalformedResponseException::class.java) { creative.favorites("me") }

        server.on(
            "GET",
            path,
            MockResponse(200, """{"results":[{"linkCode":"1234-5678-9012","linkData":{"linkType":{}}}]}"""),
        )
        assertThrows(MalformedResponseException::class.java) { creative.favorites("me") }

        server.on("GET", path, MockResponse(200, """{"results":[{"linkCode":"1234-5678-9012"}]}"""))
        val page = creative.favorites("me")
        assertEquals("1234-5678-9012", page.results.single().linkCode)
    }

    @Test
    fun `links lookup rejects a response with no link type as malformed`() {
        val links = LinksClient(AccessTokenProvider { "token" }, endpoints())
        val path = "/links/api/fn/mnemonic/playlist_defaultsolo"

        server.on("GET", path, MockResponse(200, """{"mnemonic":"playlist_defaultsolo"}"""))
        assertThrows(MalformedResponseException::class.java) { links.lookup("playlist_defaultsolo") }

        server.on("GET", path, MockResponse(200, """{"linkType":17}"""))
        assertThrows(MalformedResponseException::class.java) { links.lookup("playlist_defaultsolo") }

        server.on("GET", path, MockResponse(404, """{"errorCode":"errors.com.epicgames.links.link_not_found"}"""))
        assertThrows(MnemonicNotFoundException::class.java) { links.lookup("playlist_defaultsolo") }

        server.on("GET", path, MockResponse(200, """{"mnemonic":"playlist_defaultsolo","linkType":"BR:Playlist"}"""))
        assertEquals("BR:Playlist", links.lookup("playlist_defaultsolo").linkType)
    }

    @Test
    fun `links lookup ignores a blank mnemonic and keeps the requested name`() {
        val links = LinksClient(AccessTokenProvider { "token" }, endpoints())
        val path = "/links/api/fn/mnemonic/playlist_defaultsolo"

        server.on(
            "GET",
            path,
            MockResponse(200, """{"mnemonic":"   ","linkType":"BR:Playlist"}"""),
        )
        assertEquals("playlist_defaultsolo", links.lookup("playlist_defaultsolo").mnemonic)

        server.on(
            "GET",
            path,
            MockResponse(
                200,
                """{"linkData":{"mnemonic":"","linkType":"BR:Playlist"},"mnemonic":"  "}""",
            ),
        )
        assertEquals("playlist_defaultsolo", links.lookup("playlist_defaultsolo").mnemonic)
    }
}
