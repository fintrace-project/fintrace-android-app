package com.github.melancholic.fintrace.core.auth

import com.github.melancholic.fintrace.core.domain.ConnectionSettings
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.domain.User
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val SETTINGS = ConnectionSettings(API, ISSUER, "access-id", "access-secret")

@OptIn(ExperimentalCoroutinesApi::class)
class AuthSessionTest {
    private val clock = MovingClock()
    private val vault = MemoryVault()
    private val browser = FakeBrowser()

    private class Phone(
        val auth: AuthSession,
        val servers: FakeServers,
    ) {
        val state get() = auth.state.value
    }

    private fun TestScope.phone(servers: FakeServers = FakeServers(clock, StandardTestDispatcher(testScheduler))): Phone {
        val scope = CoroutineScope(backgroundScope.coroutineContext + SupervisorJob())
        val realm = Realm(servers.engine, localHttp = false)
        return Phone(AuthSession(vault, realm, browser, servers.engine, scope, localHttp = false, clock), servers)
    }

    private suspend fun TestScope.signedIn(): Phone = phone().apply {
        auth.change(SETTINGS)
        assertEquals(SignInResult.DONE, auth.signIn())
        servers.sent.clear()
    }

    private fun signedInAs(
        phone: Phone,
        id: String,
        expired: Boolean = false
    ) = assertEquals(SessionState.SignedIn(User(id, "name-of-$id", "First", null), expired), phone.state)

    @Test
    fun `signing in asks Core who it is, and the answer is kept for the next start`() = runTest {
        val phone = phone()
        phone.auth.change(SETTINGS)

        assertEquals(SignInResult.DONE, phone.auth.signIn())

        signedInAs(phone, "u1")
        val exchange = phone.servers.sent.single { it.form["grant_type"] == "authorization_code" }
        assertEquals("the-verifier", exchange.form["code_verifier"])
        assertEquals(REDIRECT_URI, exchange.form["redirect_uri"])
        // Access's service token is the BFF's to see, not the realm's.
        assertNull(exchange.headers["CF-Access-Client-Secret"])
        val profile = phone.servers.sent.last()
        assertEquals("Bearer access-1", profile.headers["Authorization"])
        assertEquals("access-secret", profile.headers["CF-Access-Client-Secret"])

        val restarted = phone(phone.servers)
        assertEquals("access-1", restarted.auth.current())
        signedInAs(restarted, "u1")
        assertEquals(0, phone.servers.refreshes())
    }

    @Test
    fun `a sign-in that does not end at Core's answer keeps nothing`() = runTest {
        val cases: List<Triple<String, FakeServers.() -> Unit, SignInResult>> = listOf(
            Triple("another nonce", { nonce = "another" }, SignInResult.REFUSED),
            Triple("no offline access", { scope = "openid" }, SignInResult.REFUSED),
            Triple("Core refuses", { coreStatus = HttpStatusCode.Unauthorized }, SignInResult.REFUSED),
            Triple("an edge's redirect", { coreStatus = HttpStatusCode.Found }, SignInResult.REFUSED),
            Triple("Core fails", { coreStatus = HttpStatusCode.BadGateway }, SignInResult.OFFLINE),
            Triple("Core unreachable", { coreDown = true }, SignInResult.OFFLINE),
        )
        for ((name, arrange, expected) in cases) {
            val phone = phone().also { it.servers.arrange() }
            phone.auth.change(SETTINGS)

            assertEquals(expected, phone.auth.signIn(), name)
            runCurrent()

            assertEquals(SessionState.SignedOut, phone.state, name)
            assertNull(vault.kept[SESSION], name)
            // The realm's session nobody holds a token for is ended.
            assertEquals(listOf("refresh-1"), phone.servers.revoked, name)
        }
    }

    @Test
    fun `closing the browser cancels, and an error of the realm refuses`() = runTest {
        val phone = phone()
        phone.auth.change(SETTINGS)

        browser.answer = BrowserAnswer.Cancelled
        assertEquals(SignInResult.CANCELLED, phone.auth.signIn())
        browser.answer = BrowserAnswer.Refused
        assertEquals(SignInResult.REFUSED, phone.auth.signIn())

        assertEquals(SessionState.SignedOut, phone.state)
        assertEquals(0, phone.servers.sent.count { it.path.endsWith("/token") })
    }

    @Test
    fun `no settings, no sign-in and no browser`() = runTest {
        assertEquals(SignInResult.REFUSED, phone().auth.signIn())
        assertEquals(0, browser.asked)
    }

    @Test
    fun `callers at once make one refresh`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        phone.servers.gate = CompletableDeferred()

        val callers = List(5) { async { phone.auth.current() } }
        runCurrent()
        phone.servers.gate!!.complete(Unit)

        assertEquals(List(5) { "access-2" }, callers.map { it.await() })
        assertEquals(1, phone.servers.refreshes())
    }

    @Test
    fun `a token is renewed only close to its end`() = runTest {
        val phone = signedIn()

        clock.pass(4.minutes)
        assertEquals("access-1", phone.auth.current())
        clock.pass(31.seconds)
        assertEquals("access-2", phone.auth.current())

        assertEquals(1, phone.servers.refreshes())
    }

    @Test
    fun `the new refresh token is stored before the new access token is handed out`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        val order = mutableListOf<String>()
        vault.onWrite = { order += "stored ${"refresh-2" in it}" }

        order += "got ${phone.auth.current()}"

        assertEquals(listOf("stored true", "got access-2"), order)
    }

    @Test
    fun `a token that could not be stored is not used, and is stored before it is`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        vault.full = true

        assertFailsWith<IOException> { phone.auth.current() }

        vault.full = false
        assertEquals("access-2", phone.auth.current())
        assertTrue("refresh-2" in vault.kept.getValue(SESSION))
        // The spent token was not presented again.
        assertEquals(1, phone.servers.refreshes())
    }

    @Test
    fun `a caller cancelled in the middle does not cancel the refresh`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        phone.servers.gate = CompletableDeferred()

        val caller = launch { phone.auth.current() }
        runCurrent()
        caller.cancelAndJoin()
        val next = async { phone.auth.current() }
        runCurrent()
        phone.servers.gate!!.complete(Unit)

        assertEquals("access-2", next.await())
        assertEquals(1, phone.servers.refreshes())
        assertTrue("refresh-2" in vault.kept.getValue(SESSION))
    }

    @Test
    fun `an answer lost on the way ends the session at the next try, and nothing is deleted`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        phone.servers.instead += {
            phone.servers.spend("refresh-1")
            throw IOException("Cut")
        }

        assertFailsWith<IOException> { phone.auth.current() }
        signedInAs(phone, "u1")

        assertNull(phone.auth.current())
        signedInAs(phone, "u1", expired = true)
        assertNull(phone.auth.current())
        assertEquals(2, phone.servers.refreshes())
        assertNotNull(vault.kept[SESSION])

        // After a restart too: the dead token is not sent again.
        val restarted = phone(phone.servers)
        assertNull(restarted.auth.current())
        signedInAs(restarted, "u1", expired = true)
        assertEquals(2, phone.servers.refreshes())
    }

    @Test
    fun `a restart between the answer and the store asks the realm once, and signs out of the tokens`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        vault.full = true
        assertFailsWith<IOException> { phone.auth.current() }

        vault.full = false
        val restarted = phone(phone.servers)

        assertNull(restarted.auth.current())
        signedInAs(restarted, "u1", expired = true)
    }

    @Test
    fun `no verdict of the realm keeps the token`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        val answers =
            listOf<Pair<String, suspend io.ktor.client.engine.mock.MockRequestHandleScope.() -> io.ktor.client.request.HttpResponseData>>(
                "no network" to { throw IOException("No network") },
                "a timeout" to {
                    delay(1.minutes)
                    invalidGrant()
                },
                "500" to { page(HttpStatusCode.InternalServerError) },
                "503 with the realm's error" to { json("""{"error":"invalid_grant"}""", HttpStatusCode.ServiceUnavailable) },
                "429" to { json("""{"error":"invalid_grant"}""", HttpStatusCode.TooManyRequests) },
                "a captive portal" to { page(HttpStatusCode.OK) },
                "a challenge page" to { page(HttpStatusCode.Forbidden) },
                "a redirect" to { page(HttpStatusCode.Found) },
                "another error" to { json("""{"error":"invalid_client"}""", HttpStatusCode.Unauthorized) },
                "no token" to { json("{}") },
                "not JSON" to { json("{") },
            )
        for ((name, answer) in answers) {
            phone.servers.instead += answer

            assertFailsWith<IOException>(name) { phone.auth.current() }

            signedInAs(phone, "u1")
        }

        assertEquals("access-2", phone.auth.current())
    }

    @Test
    fun `a token Core refused is renewed, once`() = runTest {
        val phone = signedIn()

        phone.auth.refused("access-1")
        assertEquals("access-2", phone.auth.current())
        // An old refusal arriving late.
        phone.auth.refused("access-1")
        assertEquals("access-2", phone.auth.current())

        assertEquals(1, phone.servers.refreshes())
    }

    @Test
    fun `another user over an expired session takes its place`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        phone.servers.instead += { invalidGrant() }
        assertNull(phone.auth.current())

        phone.servers.user = "u2"
        assertEquals(SignInResult.DONE, phone.auth.signIn())

        signedInAs(phone, "u2")
        assertEquals("access-2", phone.auth.current())
    }

    @Test
    fun `a refresh answered after another sign-in does not overwrite it`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        val gate = CompletableDeferred<Unit>()
        phone.servers.instead += {
            gate.await()
            json("""{"access_token":"late","refresh_token":"late-refresh","expires_in":300}""")
        }
        val waiting = async { phone.auth.current() }
        runCurrent()

        phone.servers.user = "u2"
        assertEquals(SignInResult.DONE, phone.auth.signIn())
        gate.complete(Unit)

        assertNull(waiting.await())
        signedInAs(phone, "u2")
        assertEquals("access-2", phone.auth.current())
        assertTrue("late" !in vault.kept.getValue(SESSION))
    }

    @Test
    fun `signing out forgets the tokens before the realm is told, and does not wait for it`() = runTest {
        val phone = signedIn()
        phone.servers.revokeGate = CompletableDeferred()

        phone.auth.forget()

        assertEquals(SessionState.SignedOut, phone.state)
        assertNull(vault.kept[SESSION])
        assertEquals(emptyList(), phone.servers.revoked)
        runCurrent()
        phone.servers.revokeGate!!.complete(Unit)
        runCurrent()
        assertEquals(listOf("refresh-1"), phone.servers.revoked)
        assertNull(phone.auth.current())
    }

    @Test
    fun `a sign-in cancelled while its tokens are written is kept whole`() = runTest {
        val phone = phone()
        phone.auth.change(SETTINGS)
        val gate = CompletableDeferred<Unit>()
        vault.writeGate = gate
        val signingIn = launch { phone.auth.signIn() }
        runCurrent()

        signingIn.cancel()
        gate.complete(Unit)
        signingIn.join()
        runCurrent()

        signedInAs(phone, "u1")
        assertEquals(emptyList(), phone.servers.revoked)
        assertEquals("access-1", phone.auth.current())
        val restarted = phone(phone.servers)
        assertEquals("access-1", restarted.auth.current())
        signedInAs(restarted, "u1")
    }

    @Test
    fun `a sign-out whose tokens stay on disk can be tried again`() = runTest {
        val phone = signedIn()
        vault.stuck = true
        assertFailsWith<IOException> { phone.auth.forget() }
        signedInAs(phone, "u1")

        vault.stuck = false
        phone.auth.forget()
        runCurrent()

        assertEquals(SessionState.SignedOut, phone.state)
        assertNull(vault.kept[SESSION])
        assertEquals(listOf("refresh-1"), phone.servers.revoked)
    }

    @Test
    fun `signing out in the middle of a refresh revokes what it brought`() = runTest {
        val phone = signedIn()
        clock.pass(5.minutes)
        phone.servers.gate = CompletableDeferred()
        val waiting = async { phone.auth.current() }
        runCurrent()

        phone.auth.forget()
        phone.servers.gate!!.complete(Unit)

        assertNull(waiting.await())
        runCurrent()
        assertNull(vault.kept[SESSION])
        assertEquals(setOf("refresh-1", "refresh-2"), phone.servers.revoked.toSet())
    }

    @Test
    fun `tokens go nowhere but to the servers they were given for`() = runTest {
        val phone = signedIn()

        phone.auth.change(SETTINGS.copy(baseUrl = "https://another.example"))

        signedInAs(phone, "u1", expired = true)
        assertNull(phone.auth.current())
        phone.auth.change(SETTINGS.copy(accessClientSecret = "rotated"))
        signedInAs(phone, "u1")
        assertEquals("access-1", phone.auth.current())
    }

    @Test
    fun `an address that is refused changes nothing`() = runTest {
        val phone = signedIn()

        assertFailsWith<IllegalArgumentException> { phone.auth.change(SETTINGS.copy(issuer = "http://sign-in.example")) }

        assertEquals(SETTINGS, phone.auth.settings.value)
        signedInAs(phone, "u1")
    }

    @Test
    fun `tokens that cannot be read sign the app out of them`() = runTest {
        signedIn()
        vault.kept[SESSION] = "not what was written"

        val restarted = phone()
        assertNull(restarted.auth.current())

        assertEquals(SessionState.SignedOut, restarted.state)
        assertEquals(SETTINGS, restarted.auth.settings.value)
    }
}
