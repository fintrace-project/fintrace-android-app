package com.github.melancholic.fintrace.core.auth

import kotlinx.serialization.Serializable

internal const val SESSION = "session"
internal const val CONNECTION = "connection"

@Serializable
internal data class StoredSession(
    val userId: String,
    val username: String,
    val name: String?,
    val email: String?,
    // What the tokens were given for: they are sent nowhere else.
    val issuer: String,
    val baseUrl: String,
    val tokenEndpoint: String,
    val revocationEndpoint: String,
    val refreshToken: String,
    val accessToken: String?,
    val expiresAt: Long,
    // The realm refused the refresh token.
    val dead: Boolean = false,
) {
    override fun toString() = "StoredSession"
}

@Serializable
internal data class StoredConnection(
    val baseUrl: String,
    val issuer: String,
    val accessClientId: String?,
    val accessClientSecret: String?,
) {
    override fun toString() = "StoredConnection"
}
