package com.github.melancholic.fintrace.composeapp

import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.domain.User
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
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
class StartViewModelTest {
    private val session = object : Session {
        override val state = MutableStateFlow<SessionState>(SessionState.Starting)

        override suspend fun signIn() = SignInResult.DONE

        override suspend fun forget() = Unit
    }
    private val open = MutableStateFlow<Workspace?>(null)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun signedIn(expired: Boolean) = SessionState.SignedIn(User("u1", "user", name = null, email = null), expired)

    private fun workspace(id: String) = Workspace(
        WorkspaceId(id),
        "Personal",
        WorkspaceStatus.ACTIVE,
        defaultCurrency = "EUR",
        pulledAt = null,
        gone = false,
        writable = true,
        firstWriteClosesImport = false,
    )

    @Test
    fun `signed out the app opens at the welcome page and asks for no ledger`() {
        val model = StartViewModel(session, openWorkspace = { error("No file to read") })
        assertEquals(null, model.start.value)

        session.state.value = SessionState.SignedOut

        assertEquals(Start(WelcomeRoute), model.start.value)
    }

    @Test
    fun `signed in, expired or not, it opens the workspace or the list of them`() {
        val model = StartViewModel(session, openWorkspace = { open })

        listOf(false, true).forEach { expired ->
            session.state.value = signedIn(expired)
            open.value = null
            assertEquals(Start(WorkspacesRoute), model.start.value)
            open.value = workspace("w1")
            assertEquals(Start(OverviewTab, WorkspaceId("w1")), model.start.value)
        }
    }
}
