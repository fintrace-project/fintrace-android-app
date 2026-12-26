package com.github.melancholic.fintrace.composeapp

import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SyncRequestsTest {
    private val session = object : Session {
        override val state = MutableStateFlow<SessionState>(SessionState.Starting)

        override suspend fun signIn() = SignInResult.DONE

        override suspend fun forget() = Unit
    }
    private var asked = 0
    private val sync = object : Sync {
        override val state = MutableStateFlow(SyncState())

        override fun request() {
            asked++
        }

        override suspend fun run() = state.value
    }

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun signedIn(expired: Boolean) = SessionState.SignedIn(User("u1", "user", null, null), expired)

    @Test
    fun `a pass is asked for once signed in, and on each return to the foreground`() {
        val requests = SyncRequests(session, sync)
        requests.foreground()
        assertEquals(0, asked)

        session.state.value = signedIn(expired = false)
        assertEquals(1, asked)
        requests.foreground()
        assertEquals(2, asked)

        // Expired and signed in again.
        session.state.value = signedIn(expired = true)
        session.state.value = signedIn(expired = false)
        assertEquals(4, asked)

        session.state.value = SessionState.SignedOut
        requests.foreground()
        assertEquals(4, asked)
    }
}
