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
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.logging.SIMPLE
import io.ktor.client.request.bearerAuth
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import kotlin.time.Duration.Companion.seconds

private val CONNECT_TIMEOUT = 10.seconds
private val REQUEST_TIMEOUT = 30.seconds

// The engine stays the caller's to close.
class CoreClient(
    baseUrl: String,
    engine: HttpClientEngine,
    token: suspend () -> String?,
) : AutoCloseable {
    private val http =
        HttpClient(engine) {
            // A redirect is a sign-in page or a proxy, never Core: followed, it could read as a 200.
            followRedirects = false
            // In the client, so a call whose result nobody reads still throws.
            HttpResponseValidator { validateResponse(::requireSuccess) }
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
            install(Logging) {
                // The default one needs an SLF4J binding on Android and is silent without it.
                logger = Logger.SIMPLE
                level = LogLevel.INFO
                sanitizeHeader { it == HttpHeaders.Authorization }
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

    override fun close() = http.close()
}
