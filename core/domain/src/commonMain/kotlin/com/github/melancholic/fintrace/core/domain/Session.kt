package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.StateFlow

interface Session {
    val state: StateFlow<SessionState>
    suspend fun signIn(): SignInResult // opens the system browser
    suspend fun forget() // the tokens, and the realm's session when online
}

sealed interface SessionState {
    data object Starting : SessionState // the secure storage is still being read
    data object SignedOut : SessionState

    // Expired: the app still opens.
    data class SignedIn(
        val user: User,
        val expired: Boolean
    ) : SessionState
}

data class User(
    val id: String,
    val username: String,
    val name: String?,
    val email: String?
)

enum class SignInResult { DONE, CANCELLED, OFFLINE, REFUSED }

// For core:data alone. Throws when the token cannot be renewed for want of a network.
interface AccessTokens {
    suspend fun current(): String? // null: a sign-in is needed
    suspend fun refused(token: String) // Core answered 401 to it: renew before the next
}

interface Connection {
    val settings: StateFlow<ConnectionSettings>
    suspend fun change(settings: ConnectionSettings)
}

data class ConnectionSettings(
    val baseUrl: String,
    val issuer: String,
    val accessClientId: String?, // Cloudflare Access's service token, for the NAS
    val accessClientSecret: String?,
) {
    override fun toString() = "ConnectionSettings($baseUrl)"
}
