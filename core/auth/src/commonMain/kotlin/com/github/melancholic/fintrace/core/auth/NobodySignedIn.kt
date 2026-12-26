package com.github.melancholic.fintrace.core.auth

import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import kotlinx.coroutines.flow.MutableStateFlow

// Holds the place of the sign-in (7.4): the app then starts at its welcome page.
internal class NobodySignedIn : Session {
    override val state = MutableStateFlow(SessionState.SignedOut)

    override suspend fun signIn() = SignInResult.CANCELLED

    override suspend fun forget() = Unit
}
