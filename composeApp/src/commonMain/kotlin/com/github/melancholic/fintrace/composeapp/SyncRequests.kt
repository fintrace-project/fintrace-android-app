package com.github.melancholic.fintrace.composeapp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Sync
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

// Asks for a pass on a start, on a return to the foreground and after a sign-in.
internal class SyncRequests(
    private val session: Session,
    private val sync: Sync,
) : ViewModel() {
    init {
        viewModelScope.launch {
            session.state.filterIsInstance<SessionState.SignedIn>().collect { sync.request() }
        }
    }

    // Before the secure storage was read there is nobody to sync for: the collector above covers that.
    fun foreground() {
        if (session.state.value is SessionState.SignedIn) sync.request()
    }
}
