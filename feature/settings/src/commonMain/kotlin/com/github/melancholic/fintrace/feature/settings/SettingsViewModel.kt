package com.github.melancholic.fintrace.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.LocalData
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// The warning before signing out; null: what was not sent could not be counted.
data class SignOutWarning(
    val unsent: Int?
)

data class SettingsState(
    val user: User? = null,
    val warning: SignOutWarning? = null,
    val signingOut: Boolean = false,
    val failed: Boolean = false,
)

class SettingsViewModel internal constructor(
    session: Session,
    private val localData: LocalData,
    private val signOut: SignOut,
) : ViewModel() {
    private val warning = MutableStateFlow<SignOutWarning?>(null)

    val state: StateFlow<SettingsState> = combine(session.state, warning, signOut.progress) { session, warning, progress ->
        SettingsState(
            (session as? SessionState.SignedIn)?.user,
            warning,
            signingOut = progress == SignOut.Progress.RUNNING,
            failed = progress == SignOut.Progress.FAILED,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsState())

    fun askSignOut() {
        viewModelScope.launch {
            val unsent =
                try {
                    localData.unsettled()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            warning.value = SignOutWarning(unsent)
        }
    }

    fun keep() {
        warning.value = null
    }

    fun signOut() {
        warning.value = null
        signOut.start()
    }
}
