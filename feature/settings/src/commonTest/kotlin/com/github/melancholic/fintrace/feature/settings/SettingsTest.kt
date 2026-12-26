package com.github.melancholic.fintrace.feature.settings

import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.ConnectionSettings
import com.github.melancholic.fintrace.core.domain.LocalData
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.User
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsTest {
    private val world = FakeWorld(Scenario.PENDING)
    private val events = mutableListOf<String>()
    private val erasing = CompletableDeferred<Unit>()

    private val localData = object : LocalData {
        override suspend fun unsettled() = world.localData.unsettled()

        override suspend fun erase() {
            events += "erase"
            erasing.await()
            events += "erased"
        }
    }
    private val session = object : Session by world.session {
        override suspend fun forget() {
            events += "forget"
        }
    }

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun signOut() = SignOut(localData, session, CoroutineScope(UnconfinedTestDispatcher()))

    @Test
    fun `signing out deletes the copy, and only then forgets the tokens`() = runTest {
        val signOut = signOut()

        signOut.start()
        signOut.start()
        assertEquals(listOf("erase"), events)
        assertEquals(SignOut.Progress.RUNNING, signOut.progress.value)
        erasing.complete(Unit)

        assertEquals(listOf("erase", "erased", "forget"), events)
        assertEquals(SignOut.Progress.IDLE, signOut.progress.value)
    }

    @Test
    fun `a copy that stays keeps the user signed in`() = runTest {
        val signOut = signOut()

        signOut.start()
        erasing.completeExceptionally(IllegalStateException())

        assertEquals(listOf("erase"), events)
        assertEquals(SignOut.Progress.FAILED, signOut.progress.value)
    }

    @Test
    fun `the warning counts what was not sent, and nothing happens without a yes`() = runTest {
        val model = SettingsViewModel(session, localData, signOut())

        model.askSignOut()
        assertEquals(SignOutWarning(world.localData.unsettled()), model.state.value.warning)
        model.keep()

        assertNull(model.state.value.warning)
        assertEquals(emptyList(), events)
    }

    private class Saved : Connection {
        override val settings = MutableStateFlow(
            ConnectionSettings("https://api.example", "https://sign-in.example", "the-id", "the-secret"),
        )

        override suspend fun change(settings: ConnectionSettings) {
            require(settings.accessClientSecret != null || settings.accessClientId == null) { "accessClientSecret" }
            this.settings.value = settings
        }
    }

    @Test
    fun `a stored secret is not shown, and is kept for the same server alone`() = runTest {
        val connection = Saved()
        val model = ConnectionViewModel(connection, session)
        assertEquals("", model.form.value.secret)
        assertEquals(true, model.form.value.secretStored)

        model.save()
        assertEquals("the-secret", connection.settings.value.accessClientSecret)

        model.edit { it.copy(baseUrl = "https://another.example") }
        model.save()

        assertEquals(ConnectionField.ACCESS_SECRET, model.form.value.fault)
        assertEquals("https://api.example", connection.settings.value.baseUrl)
    }

    @Test
    fun `a sign-in that fails says why, and a closed browser says nothing`() = runTest {
        var result = SignInResult.OFFLINE
        val failing = object : Session by world.session {
            override suspend fun signIn() = result
        }
        val model = WelcomeViewModel(failing, world.connection, world.sync)

        model.signIn()
        assertEquals(SignInResult.OFFLINE, model.state.value.failed)
        result = SignInResult.CANCELLED
        model.signIn()

        assertNull(model.state.value.failed)
        assertEquals(false, model.state.value.done)
    }

    @Test
    fun `a sign-in that leaves the session as it was asks for a sync itself`() = runTest {
        val user = User("u1", "user", null, null)
        val signedIn = SessionState.SignedIn(user, expired = false)
        var result = SignInResult.DONE
        var after: SessionState = signedIn
        val current = MutableStateFlow<SessionState>(signedIn)
        val changing = object : Session by world.session {
            override val state = current

            override suspend fun signIn(): SignInResult {
                current.value = after
                return result
            }
        }
        var asked = 0
        val sync = object : Sync by world.sync {
            override fun request() {
                asked++
            }
        }
        val model = WelcomeViewModel(changing, world.connection, sync)

        model.signIn()
        assertEquals(1, asked)

        // A change of the session is heard by the one that watches it.
        after = SessionState.SignedIn(user, expired = true)
        model.signIn()
        after = signedIn
        result = SignInResult.CANCELLED
        current.value = signedIn
        model.signIn()

        assertEquals(1, asked)
    }
}
