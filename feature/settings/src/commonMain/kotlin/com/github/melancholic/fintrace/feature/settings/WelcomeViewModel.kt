package com.github.melancholic.fintrace.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.domain.Sync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class WelcomeState(
    val configured: Boolean = false,
    // Signed in before, and the realm no longer takes the sign-in.
    val again: Boolean = false,
    val busy: Boolean = false,
    // How the last try ended, when not in a sign-in.
    val failed: SignInResult? = null,
    val done: Boolean = false,
)

class WelcomeViewModel(
    private val session: Session,
    connection: Connection,
    private val sync: Sync,
) : ViewModel() {
    private val attempt = MutableStateFlow(WelcomeState())

    val state: StateFlow<WelcomeState> = combine(attempt, session.state, connection.settings) { now, session, settings ->
        now.copy(
            configured = settings.baseUrl.isNotBlank() && settings.issuer.isNotBlank(),
            again = (session as? SessionState.SignedIn)?.expired == true,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WelcomeState())

    fun signIn() {
        if (attempt.value.busy) return
        attempt.value = WelcomeState(busy = true)
        viewModelScope.launch {
            val before = session.state.value
            val result = session.signIn()
            // The one who watches the session asks after a change of it, and hears nothing of the same state.
            if (result == SignInResult.DONE && session.state.value == before) sync.request()
            attempt.value = WelcomeState(
                failed = result.takeIf { it == SignInResult.OFFLINE || it == SignInResult.REFUSED },
                done = result == SignInResult.DONE,
            )
        }
    }
}
