package com.github.melancholic.fintrace.core.auth

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.logging.SIMPLE
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.time.Duration.Companion.seconds

private val CONNECT_TIMEOUT = 10.seconds
private val REQUEST_TIMEOUT = 20.seconds

// Nothing the realm said: no network, a timeout, a 5xx, a 429, a page that is not its own.
internal class RealmUnreachable(
    reason: String,
) : IOException(reason)

// The realm's own "no", or an address where there is no realm.
internal class RealmRefused(
    val error: String?,
) : Exception("The realm refused: $error")

internal class Endpoints(
    val authorization: String,
    val token: String,
    val revocation: String,
)

// Holds secrets: never a data class, whose text would show them.
internal class Grant(
    val accessToken: String,
    val expiresIn: Long,
    val refreshToken: String?,
    val idToken: String?,
    val scopes: Set<String>,
)

internal class Realm(
    engine: HttpClientEngine,
    private val localHttp: Boolean,
) {
    private val http = HttpClient(engine) {
        // A redirect is a sign-in page or a proxy, and would carry the token along.
        followRedirects = false
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT.inWholeMilliseconds
            requestTimeoutMillis = REQUEST_TIMEOUT.inWholeMilliseconds
        }
        install(Logging) {
            logger = Logger.SIMPLE
            level = LogLevel.INFO
        }
    }

    suspend fun discover(issuer: String): Endpoints {
        val document = answer { http.get("$issuer/.well-known/openid-configuration") }
        fun endpoint(name: String) = document.text(name)?.takeIf { isAllowedAddress(it, localHttp) } ?: throw RealmRefused(null)
        if (document.text("issuer") != issuer) throw RealmRefused(null)
        return Endpoints(
            endpoint("authorization_endpoint"),
            endpoint("token_endpoint"),
            endpoint("revocation_endpoint"),
        )
    }

    suspend fun exchange(
        tokenEndpoint: String,
        code: String,
        verifier: String
    ): Grant = grant(
        tokenEndpoint,
        "grant_type" to "authorization_code",
        "client_id" to CLIENT_ID,
        "redirect_uri" to REDIRECT_URI,
        "code" to code,
        "code_verifier" to verifier,
    )

    suspend fun refresh(tokenEndpoint: String, refreshToken: String): Grant = grant(
        tokenEndpoint,
        "grant_type" to "refresh_token",
        "client_id" to CLIENT_ID,
        "refresh_token" to refreshToken,
    )

    suspend fun revoke(revocationEndpoint: String, refreshToken: String) {
        post(
            revocationEndpoint,
            "client_id" to CLIENT_ID,
            "token" to refreshToken,
            "token_type_hint" to "refresh_token",
        )
    }

    private suspend fun grant(endpoint: String, vararg fields: Pair<String, String>): Grant {
        val json = answer { post(endpoint, *fields) }
        return Grant(
            accessToken = json.text("access_token") ?: throw RealmUnreachable("No token in the answer"),
            expiresIn = (json["expires_in"] as? JsonPrimitive)?.longOrNull ?: 0,
            refreshToken = json.text("refresh_token"),
            idToken = json.text("id_token"),
            scopes = json.text("scope").orEmpty().split(' ').toSet(),
        )
    }

    private suspend fun post(endpoint: String, vararg fields: Pair<String, String>): HttpResponse = reaching {
        http.submitForm(endpoint, parameters { fields.forEach { (name, value) -> append(name, value) } })
    }

    private suspend fun answer(request: suspend () -> HttpResponse): JsonObject = reaching {
        val response = request()
        val status = response.status.value
        if (status == 429 || status >= 500) throw RealmUnreachable("$status")
        val json = response.contentType()
            ?.takeIf { it.match(ContentType.Application.Json) }
            ?.let { Json.parseToJsonElement(response.bodyAsText()) as? JsonObject }
        when {
            response.status.isSuccess() && json != null -> json
            status == 404 -> throw RealmRefused(null)
            else -> throw RealmRefused(json?.text("error"))
        }
    }

    // What fails here may quote the answer, tokens and all: only its kind is passed on.
    private suspend fun <T> reaching(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: RealmRefused) {
        throw e
    } catch (e: RealmUnreachable) {
        throw e
    } catch (e: Exception) {
        throw RealmUnreachable(e::class.simpleName.orEmpty())
    }
}

internal fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
