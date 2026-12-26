package com.github.melancholic.fintrace.core.auth

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.parseQueryString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.io.IOException
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

internal const val ISSUER = "https://sign-in.example/realms/some"
internal const val API = "https://api.example"

internal class MovingClock : Clock {
    var time = Instant.parse("2027-02-03T10:00:00Z")

    override fun now() = time

    fun pass(by: Duration) {
        time += by
    }
}

// What the phone keeps: it outlives a restart, which is another AuthSession over it.
internal class MemoryVault : Vault {
    val kept = mutableMapOf<String, String>()
    var full = false
    var stuck = false

    // Told of each write, to place it among the requests.
    var onWrite: (String) -> Unit = {}

    // Holds a write, already on disk, until completed: the caller's thread has yet to hear of it.
    var writeGate: CompletableDeferred<Unit>? = null

    override suspend fun read(name: String) = kept[name]

    override suspend fun write(name: String, value: String) {
        if (full) throw IOException("No space")
        kept[name] = value
        onWrite(value)
        writeGate?.await()
    }

    override suspend fun delete(name: String) {
        if (stuck) throw IOException("Cannot delete")
        kept.remove(name)
    }
}

internal class FakeBrowser : Browser {
    var answer: BrowserAnswer = BrowserAnswer.Code("the-code", "the-verifier", "the-nonce")
    var asked = 0

    override suspend fun authorize(ask: AuthorizationAsk): BrowserAnswer {
        asked++
        return answer
    }
}

internal class Sent(
    val path: String,
    val form: Map<String, String>,
    val headers: Map<String, String>,
)

// The realm and Core behind one engine, with a refresh token that works once.
internal class FakeServers(
    private val clock: Clock,
    dispatcher: CoroutineDispatcher,
) {
    val sent = mutableListOf<Sent>()
    var user = "u1"
    var nonce = "the-nonce"
    var scope = "openid offline_access"
    private var issued = 0
    private val used = mutableSetOf<String>()
    val revoked = mutableListOf<String>()

    // The next answers of the token endpoint, instead of the realm's.
    val instead = ArrayDeque<suspend io.ktor.client.engine.mock.MockRequestHandleScope.() -> HttpResponseData>()

    // Holds the token endpoint until completed, after the token has been spent.
    var gate: CompletableDeferred<Unit>? = null
    var revokeGate: CompletableDeferred<Unit>? = null
    var coreStatus = HttpStatusCode.OK
    var coreDown = false

    val engine = MockEngine.create {
        this.dispatcher = dispatcher
        addHandler { answer(it) }
    }

    fun refreshes() = sent.count { it.form["grant_type"] == "refresh_token" }

    private suspend fun io.ktor.client.engine.mock.MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        val path = request.url.encodedPath
        val form = if (request.method.value == "POST") {
            parseQueryString(request.body.toByteArray().decodeToString()).entries().associate { it.key to it.value.first() }
        } else {
            emptyMap()
        }
        sent += Sent(path, form, request.headers.entries().associate { it.key to it.value.first() })
        return when {
            path.endsWith("/.well-known/openid-configuration") -> json(
                """{"issuer":"$ISSUER","authorization_endpoint":"$ISSUER/auth",
                "token_endpoint":"$ISSUER/token","revocation_endpoint":"$ISSUER/revoke"}""",
            )

            path.endsWith("/revoke") -> {
                revokeGate?.await()
                revoked += form.getValue("token")
                respond("", HttpStatusCode.OK)
            }

            path.endsWith("/token") -> instead.removeFirstOrNull()?.invoke(this) ?: token(form)

            coreDown -> throw IOException("Unreachable")

            coreStatus != HttpStatusCode.OK -> respond("", coreStatus)

            else -> json(
                """{"id":"$user","username":"name-of-$user","firstName":"First","lastName":null,"email":null,"createdAt":"2027-01-01T00:00:00+00:00"}"""
            )
        }
    }

    // The token is spent when the request arrives, whether or not its answer does.
    fun spend(token: String) = used.add(token)

    private suspend fun io.ktor.client.engine.mock.MockRequestHandleScope.token(form: Map<String, String>): HttpResponseData {
        val presented = form["refresh_token"]
        if (presented != null && !spend(presented)) return invalidGrant()
        val number = ++issued
        gate?.await()
        val claims = """{"iss":"$ISSUER","aud":"$CLIENT_ID","nonce":"$nonce","exp":${clock.now().epochSeconds + 300}}"""
        val idToken = "x." + Base64.UrlSafe.encode(claims.encodeToByteArray()) + ".y"
        return json(
            """{"access_token":"access-$number","refresh_token":"refresh-$number","expires_in":300,
            "scope":"$scope","id_token":"$idToken"}""",
        )
    }
}

internal fun io.ktor.client.engine.mock.MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK,) =
    respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

internal fun io.ktor.client.engine.mock.MockRequestHandleScope.invalidGrant() =
    json("""{"error":"invalid_grant"}""", HttpStatusCode.BadRequest)

internal fun io.ktor.client.engine.mock.MockRequestHandleScope.page(status: HttpStatusCode) =
    respond("<html></html>", status, headersOf(HttpHeaders.ContentType, "text/html"))
