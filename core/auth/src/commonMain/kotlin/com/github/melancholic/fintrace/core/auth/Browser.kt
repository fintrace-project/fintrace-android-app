package com.github.melancholic.fintrace.core.auth

internal const val CLIENT_ID = "fintrace-mobile"
internal const val REDIRECT_URI = "https://app-callback.fintrace.app/app/signed-in"
internal const val SCOPE = "openid offline_access"

internal class AuthorizationAsk(
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
)

internal sealed interface BrowserAnswer {
    // The answer carried the state asked with; the nonce is for the ID token.
    class Code(
        val code: String,
        val verifier: String,
        val nonce: String,
    ) : BrowserAnswer

    data object Cancelled : BrowserAnswer

    data object Refused : BrowserAnswer
}

// The system browser, asked for an authorization code with PKCE S256.
internal interface Browser {
    suspend fun authorize(ask: AuthorizationAsk): BrowserAnswer
}
