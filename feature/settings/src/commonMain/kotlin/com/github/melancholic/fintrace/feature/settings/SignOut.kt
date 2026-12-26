package com.github.melancholic.fintrace.feature.settings

import com.github.melancholic.fintrace.core.domain.LocalData
import com.github.melancholic.fintrace.core.domain.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch

// Signing out replaces every page and clears its view models, so it runs in none of them.
internal class SignOut(
    private val localData: LocalData,
    private val session: Session,
    private val scope: CoroutineScope,
) {
    enum class Progress { IDLE, RUNNING, FAILED }

    private val current = MutableStateFlow(Progress.IDLE)
    val progress = current.asStateFlow()

    fun start() {
        if (current.getAndUpdate { Progress.RUNNING } == Progress.RUNNING) return
        scope.launch {
            current.value =
                try {
                    // The copy first (contracts 3.7): erasing it ends the sync, and needs the user still signed in.
                    localData.erase()
                    session.forget()
                    Progress.IDLE
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Progress.FAILED
                }
        }
    }
}
