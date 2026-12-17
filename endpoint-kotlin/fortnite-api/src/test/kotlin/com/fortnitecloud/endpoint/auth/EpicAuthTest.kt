package com.fortnitecloud.endpoint.auth

import com.fortnitecloud.endpoint.EpicEndpoints
import com.fortnitecloud.endpoint.MockResponse
import com.fortnitecloud.endpoint.MockServer
import com.fortnitecloud.endpoint.ServiceEndpoints
import com.fortnitecloud.endpoint.TestTokens
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class EpicAuthTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: MockServer
    private lateinit var store: SessionStore

    private val now: Instant = Instant.parse("2026-01-01T00:00:00Z")
    private val clock: Clock = Clock.fixed(now, ZoneOffset.UTC)

    @BeforeEach
    fun setUp() {
        server = MockServer()
        store = SessionStore(tempDir.resolve("session.json"))
    }

    @AfterEach
    fun tearDown() {
        server.close()
    }

    private fun auth(): EpicAuth = EpicAuth(
        store = store,
        endpoints = ServiceEndpoints(accountBase = server.baseUrl),
        clock = clock,
    )

    @Test
    fun `login sends the one-time code and saves the session`() {
        val accessToken = TestTokens.jwt(listOf("social:party", "+social:friends"))
        server.on(
            "POST",
            TOKEN_PATH,
            MockResponse(200, TestTokens.tokenResponse(accessToken, "refresh-1")),
        )

        val session = auth().loginWithCode("code-1")

        val request = server.requests.single()
        assertEquals("POST", request.method)
        assertEquals(TOKEN_PATH, request.path)
        assertEquals("application/x-www-form-urlencoded", request.header("Content-Type"))
        val expectedBasic = Base64.getEncoder().encodeToString(
            "${EpicEndpoints.CLIENT_ID}:${EpicEndpoints.CLIENT_SECRET}".toByteArray(),
        )
        assertEquals("Basic $expectedBasic", request.header("Authorization"))
        val form = request.form()
        assertEquals("authorization_code", form["grant_type"])
        assertEquals("code-1", form["code"])
        assertEquals("eg1", form["token_type"])

        assertEquals("account-1", session.accountId)
        assertEquals("Blind Player", session.displayName)
        assertEquals(now.plusSeconds(3600), session.accessTokenExpiresAt)
        assertEquals(now.plusSeconds(86400), session.refreshTokenExpiresAt)
        assertFalse(session.toString().contains(accessToken))
        assertFalse(session.toString().contains("refresh-1"))

        val saved = store.load()
        assertNotNull(saved)
        assertEquals(accessToken, saved!!.accessToken)
        assertEquals("refresh-1", saved.refreshToken)
        assertEquals("account-1", saved.accountId)
        assertEquals("Blind Player", saved.displayName)
        assertEquals(2, JwtPermissions.permissions(saved.accessToken).size)
        assertTrue(JwtPermissions.has(saved.accessToken, "social:party"))
        assertTrue(JwtPermissions.has(saved.accessToken, "social:friends"))
    }

    @Test
    fun `the real token fields displayName and refresh_expires are read`() {
        val accessToken = TestTokens.jwt()
        val body = TestTokens.tokenResponse(accessToken, "refresh-real", refreshExpiresIn = 28800)
        assertTrue(body.contains("\"displayName\""))
        assertTrue(body.contains("\"refresh_expires\""))
        server.on("POST", TOKEN_PATH, MockResponse(200, body))

        val session = auth().loginWithCode("code-real")

        assertEquals("Blind Player", session.displayName)
        assertEquals(now.plusSeconds(28800), session.refreshTokenExpiresAt)
    }

    @Test
    fun `a zero refresh_expires falls back to refresh_expires_in`() {
        val accessToken = TestTokens.jwt()
        val body = """{"access_token":"$accessToken","expires_in":3600,"refresh_token":"refresh-zero","refresh_expires":0,"refresh_expires_in":7200,"account_id":"account-1","displayName":"Blind Player"}"""
        server.on("POST", TOKEN_PATH, MockResponse(200, body))

        val session = auth().loginWithCode("code-zero-expiry")

        assertEquals(now.plusSeconds(7200), session.refreshTokenExpiresAt)
    }

    @Test
    fun `the older display_name and refresh_expires_in names are still read`() {
        val accessToken = TestTokens.jwt()
        val body = """{"access_token":"$accessToken","expires_in":3600,"refresh_token":"refresh-old-shape","refresh_expires_in":7200,"account_id":"account-1","display_name":"Old Shape"}"""
        server.on("POST", TOKEN_PATH, MockResponse(200, body))

        val session = auth().loginWithCode("code-old-shape")

        assertEquals("Old Shape", session.displayName)
        assertEquals(now.plusSeconds(7200), session.refreshTokenExpiresAt)
    }

    @Test
    fun `a blank access token is rejected`() {
        server.on(
            "POST",
            TOKEN_PATH,
            MockResponse(200, TestTokens.tokenResponse("   ", "refresh-1")),
        )

        org.junit.jupiter.api.assertThrows<com.fortnitecloud.endpoint.http.MalformedResponseException> {
            auth().loginWithCode("code-blank-access")
        }
    }

    @Test
    fun `blank refresh token and account id fall back to the saved session`() {
        store.save(
            EpicSession(
                accountId = "account-old",
                displayName = "Blind Player",
                accessToken = TestTokens.jwt(),
                refreshToken = "refresh-old",
                accessTokenExpiresAt = now.plusSeconds(30),
                refreshTokenExpiresAt = now.plusSeconds(86400),
            ),
        )
        val newAccess = TestTokens.jwt(listOf("social:party"))
        server.on(
            "POST",
            TOKEN_PATH,
            MockResponse(
                200,
                TestTokens.tokenResponse(
                    accessToken = newAccess,
                    refreshToken = "  ",
                    accountId = " ",
                ),
            ),
        )

        val session = auth().refresh()

        assertEquals(newAccess, session.accessToken)
        assertEquals("refresh-old", session.refreshToken)
        assertEquals("account-old", session.accountId)
    }

    @Test
    fun `the session file is owner read and write only`() {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
        server.on(
            "POST",
            TOKEN_PATH,
            MockResponse(200, TestTokens.tokenResponse(TestTokens.jwt(), "refresh-1")),
        )

        auth().loginWithCode("code-1")

        val permissions = Files.getPosixFilePermissions(store.file)
        assertEquals(
            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            permissions,
        )
    }

    @Test
    fun `refresh rotates both tokens and keeps the account details`() {
        val oldAccess = TestTokens.jwt()
        store.save(
            EpicSession(
                accountId = "account-1",
                displayName = "Blind Player",
                accessToken = oldAccess,
                refreshToken = "refresh-old",
                accessTokenExpiresAt = now.plusSeconds(30),
                refreshTokenExpiresAt = now.plusSeconds(86400),
            ),
        )
        val newAccess = TestTokens.jwt(listOf("social:party"))
        server.on(
            "POST",
            TOKEN_PATH,
            MockResponse(
                200,
                TestTokens.tokenResponse(
                    accessToken = newAccess,
                    refreshToken = "refresh-new",
                    accountId = null,
                    displayName = null,
                ),
            ),
        )

        val token = auth().accessToken()

        assertEquals(newAccess, token)
        val request = server.requests.single()
        assertEquals("refresh_token", request.form()["grant_type"])
        assertEquals("refresh-old", request.form()["refresh_token"])
        assertEquals("eg1", request.form()["token_type"])

        val saved = store.load()!!
        assertEquals("refresh-new", saved.refreshToken)
        assertEquals(newAccess, saved.accessToken)
        assertEquals("account-1", saved.accountId)
        assertEquals("Blind Player", saved.displayName)
    }

    @Test
    fun `a token far from expiry is not refreshed`() {
        val access = TestTokens.jwt()
        store.save(
            EpicSession(
                accountId = "account-1",
                displayName = "Blind Player",
                accessToken = access,
                refreshToken = "refresh-old",
                accessTokenExpiresAt = now.plusSeconds(600),
                refreshTokenExpiresAt = now.plusSeconds(86400),
            ),
        )

        assertEquals(access, auth().accessToken())
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `a failed refresh tells the user to log in again`() {
        store.save(
            EpicSession(
                accountId = "account-1",
                displayName = "Blind Player",
                accessToken = TestTokens.jwt(),
                refreshToken = "expired-refresh",
                accessTokenExpiresAt = now.minusSeconds(60),
                refreshTokenExpiresAt = now.minusSeconds(60),
            ),
        )
        server.on(
            "POST",
            TOKEN_PATH,
            MockResponse(
                400,
                """{"errorCode":"invalid_grant","errorMessage":"The refresh token is invalid"}""",
            ),
        )

        val error = org.junit.jupiter.api.assertThrows<com.fortnitecloud.endpoint.http.EpicApiException> {
            auth().accessToken()
        }

        assertEquals(400, error.statusCode)
        assertTrue(error.message.orEmpty().contains("Log in again"))
        assertFalse(error.message.orEmpty().contains("expired-refresh"))
    }

    @Test
    fun `two callers that need a refresh together spend the refresh token once`() {
        val oldAccess = TestTokens.jwt()
        store.save(
            EpicSession(
                accountId = "account-1",
                displayName = "Blind Player",
                accessToken = oldAccess,
                refreshToken = "refresh-old",
                accessTokenExpiresAt = now.plusSeconds(30),
                refreshTokenExpiresAt = now.plusSeconds(86400),
            ),
        )
        val newAccess = TestTokens.jwt(listOf("social:party"))
        val firstStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger(0)
        val bodies = CopyOnWriteArrayList<String>()
        val transport = com.fortnitecloud.endpoint.http.EpicTransport { request ->
            val number = calls.incrementAndGet()
            bodies += request.body.orEmpty()
            if (number == 1) {
                firstStarted.countDown()
                assertTrue(release.await(2, TimeUnit.SECONDS))
            }
            com.fortnitecloud.endpoint.http.EpicResponse(
                200,
                TestTokens.tokenResponse(newAccess, "refresh-new"),
            )
        }
        val auth = EpicAuth(store = store, transport = transport, clock = clock)
        val results = arrayOfNulls<String>(2)
        val first = Thread { results[0] = auth.accessToken() }
        first.start()
        assertTrue(firstStarted.await(2, TimeUnit.SECONDS))
        val second = Thread { results[1] = auth.accessToken() }
        second.start()
        Thread.sleep(150)
        release.countDown()
        first.join(3_000)
        second.join(3_000)

        assertEquals(1, calls.get())
        assertEquals(listOf(newAccess, newAccess), results.toList())
        assertTrue(bodies.single().contains("refresh_token=refresh-old"))
        assertEquals("refresh-new", store.load()!!.refreshToken)
    }

    @Test
    fun `concurrent explicit refreshes each use the newest refresh token`() {
        store.save(
            EpicSession(
                accountId = "account-1",
                displayName = "Blind Player",
                accessToken = TestTokens.jwt(),
                refreshToken = "refresh-old",
                accessTokenExpiresAt = now.plusSeconds(30),
                refreshTokenExpiresAt = now.plusSeconds(86400),
            ),
        )
        val firstStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger(0)
        val used = CopyOnWriteArrayList<String>()
        val transport = com.fortnitecloud.endpoint.http.EpicTransport { request ->
            val number = calls.incrementAndGet()
            val body = request.body.orEmpty()
            used += body.substringAfter("refresh_token=").substringBefore("&")
            if (number == 1) {
                firstStarted.countDown()
                assertTrue(release.await(2, TimeUnit.SECONDS))
            }
            com.fortnitecloud.endpoint.http.EpicResponse(
                200,
                TestTokens.tokenResponse(TestTokens.jwt(), "refresh-$number"),
            )
        }
        val auth = EpicAuth(store = store, transport = transport, clock = clock)
        val first = Thread { auth.refresh() }
        first.start()
        assertTrue(firstStarted.await(2, TimeUnit.SECONDS))
        val second = Thread { auth.refresh() }
        second.start()
        Thread.sleep(150)
        release.countDown()
        first.join(3_000)
        second.join(3_000)

        assertEquals(2, calls.get())
        assertEquals(listOf("refresh-old", "refresh-1"), used)
        assertEquals("refresh-2", store.load()!!.refreshToken)
    }

    private companion object {
        const val TOKEN_PATH = "/account/api/oauth/token"
    }
}
