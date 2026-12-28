package com.github.melancholic.fintrace.core.api

import com.github.melancholic.fintrace.core.api.contract.api.AccountsApi
import com.github.melancholic.fintrace.core.api.contract.api.BalanceAnchorsApi
import com.github.melancholic.fintrace.core.api.contract.api.CategoriesApi
import com.github.melancholic.fintrace.core.api.contract.api.IconsApi
import com.github.melancholic.fintrace.core.api.contract.api.OperationsApi
import com.github.melancholic.fintrace.core.api.contract.api.StatisticsApi
import com.github.melancholic.fintrace.core.api.contract.api.TransfersApi
import com.github.melancholic.fintrace.core.api.contract.api.UsersApi
import com.github.melancholic.fintrace.core.api.contract.api.WorkspacesApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.logging.SIMPLE
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.AttributeKey
import kotlinx.datetime.format.DateTimeComponents
import kotlinx.datetime.format.parseOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val CONNECT_TIMEOUT = 10.seconds
private val REQUEST_TIMEOUT = 30.seconds

// Above the 6 minutes the BFF gives the import's route, so that its answer arrives.
private val IMPORT_TIMEOUT = 7.minutes

private val ANSWER_READ_BY_CALLER = AttributeKey<Unit>("AnswerReadByCaller")

// The engine stays the caller's to close.
class CoreClient(
    private val baseUrl: String,
    engine: HttpClientEngine,
    extraHeaders: Map<String, String> = emptyMap(),
    onDate: (Instant) -> Unit = {},
    token: suspend () -> String?,
) : AutoCloseable {
    init {
        // The engine's own complaint would quote the value, a secret pasted with its line end.
        extraHeaders.forEach { (name, value) ->
            require(value.all { it in ' '..'~' }) { "The header $name holds a character that cannot be sent" }
        }
    }

    private val http =
        HttpClient(engine) {
            // A redirect is a sign-in page or a proxy, never Core: followed, it could read as a 200.
            followRedirects = false
            // In the client, so a call whose result nobody reads still throws.
            HttpResponseValidator {
                validateResponse { response ->
                    if (ANSWER_READ_BY_CALLER in response.call.request.attributes) return@validateResponse
                    requireSuccess(response)
                    // After the check: a captive portal's clock is not Core's.
                    dateOf(response)?.let(onDate)
                }
            }
            install(HttpTimeout) {
                connectTimeoutMillis = CONNECT_TIMEOUT.inWholeMilliseconds
                requestTimeoutMillis = REQUEST_TIMEOUT.inWholeMilliseconds
            }
            install(ContentNegotiation) { json(CoreJson) }
            install(
                createClientPlugin("BearerToken") {
                    onRequest { request, _ -> token()?.let { request.bearerAuth(it) } }
                },
            )
            defaultRequest { extraHeaders.forEach { (name, value) -> headers[name] = value } }
            install(Logging) {
                // The default one needs an SLF4J binding on Android and is silent without it.
                logger = Logger.SIMPLE
                level = LogLevel.INFO
                sanitizeHeader { name ->
                    name == HttpHeaders.Authorization || extraHeaders.keys.any { it.equals(name, ignoreCase = true) }
                }
            }
        }

    val accounts = AccountsApi(baseUrl, http)
    val anchors = BalanceAnchorsApi(baseUrl, http)
    val categories = CategoriesApi(baseUrl, http)
    val icons = IconsApi(baseUrl, http)
    val operations = OperationsApi(baseUrl, http)
    val statistics = StatisticsApi(baseUrl, http)
    val transfers = TransfersApi(baseUrl, http)
    val users = UsersApi(baseUrl, http)
    val workspaces = WorkspacesApi(baseUrl, http)

    // The importer's endpoint, written by hand: multipart, one file and its zone.
    suspend fun import(workspaceId: String, upload: ImportUpload): ImportJob {
        val response = http.post("${baseUrl.trimEnd('/')}/api/v1/workspaces/$workspaceId/import") {
            attributes.put(ANSWER_READ_BY_CALLER, Unit)
            timeout {
                requestTimeoutMillis = IMPORT_TIMEOUT.inWholeMilliseconds
                socketTimeoutMillis = IMPORT_TIMEOUT.inWholeMilliseconds
            }
            setBody(upload)
        }
        return importJob(response)
    }

    override fun close() = http.close()
}

private fun dateOf(response: HttpResponse): Instant? = response.headers[HttpHeaders.Date]
    ?.let { DateTimeComponents.Formats.RFC_1123.parseOrNull(it) }
    ?.toInstantUsingOffset()
