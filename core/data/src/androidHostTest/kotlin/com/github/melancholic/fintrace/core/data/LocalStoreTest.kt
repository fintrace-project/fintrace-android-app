package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.domain.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalStoreTest {
    private val files = TestFiles()
    private val session = TestSession()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val store = LocalStore(files, session, scope)
    private val data = DeviceData(store)

    @AfterTest
    fun close() {
        scope.cancel()
        files.clear()
    }

    private suspend fun queue(state: String) = store.current()!!.write {
        val seq = queuedWriteQueries.unsettled().executeAsOne() + 1
        queuedWriteQueries.insertRow(Queued_write(seq, "w1", "operation.create", "o$seq", 1, "{}", 0, state, null))
    }

    @Test
    fun `waiting and refused writes are unsettled, landed ones are not`() = runBlocking {
        listOf("WAITING", "ATTEMPTED", "REFUSED").forEach { queue(it) }
        store.current()!!.write {
            queuedWriteQueries.insertRow(Queued_write(9, "w1", "operation.create", "o9", 1, "{}", 0, "LANDED", null))
        }

        assertEquals(3, data.unsettled())
    }

    @Test
    fun `a file that cannot be opened ends the watch and is told, and opens after a retry`() = runBlocking {
        val health = LocalCopyHealth()
        val store = LocalStore(files, session, scope, health = health)
        val count = store.watch(-1) { queuedWriteQueries.unsettled().executeAsOne().toInt() }
        files.broken = true

        assertEquals(emptyList(), count.toList())
        assertTrue(health.broken.value)

        files.broken = false
        health.retry()
        assertEquals(0, count.first())
    }

    @Test
    fun `erasing deletes the signed-in user's file and nothing opens it again`() = runBlocking {
        queue("WAITING")

        data.erase()

        assertFalse(files.file(USER).exists())
        assertNull(store.current())
        assertEquals(-1, store.watch(-1) { queuedWriteQueries.unsettled().executeAsOne().toInt() }.first())
        assertFalse(files.file(USER).exists())
    }

    @Test
    fun `signing in again after an erase starts an empty file`() = runBlocking {
        // The store's own coroutines are held back: the sign-out must be seen all the same.
        val store = LocalStore(files, session, CoroutineScope(StandardTestDispatcher()))
        queue("WAITING")
        store.erase()

        session.forget()
        session.state.value = signedIn()

        assertEquals(0, DeviceData(store).unsettled())
        assertTrue(files.file(USER).exists())
    }

    @Test
    fun `a late request for a user signed out since makes no file`() = runBlocking {
        queue("WAITING")
        data.erase()
        session.forget()

        assertNull(store.file(USER))

        assertFalse(files.file(USER).exists())
    }

    @Test
    fun `a late request for the previous user leaves the next one's file open`() = runBlocking {
        session.state.value = signedIn("u2")
        queue("WAITING")
        val second = store.current()!!

        assertNull(store.file(USER))

        assertEquals(1, second.read { queuedWriteQueries.unsettled().executeAsOne() })
    }

    @Test
    fun `a cancelled erase still deletes the file`() = runBlocking {
        files.open(USER).close()
        // Runs nothing until told to: the erase waits for the store's thread.
        val own = StandardTestDispatcher()
        val store = LocalStore(files, session, scope, own)
        val erase = launch(Dispatchers.Unconfined) { store.erase() }

        erase.cancel()
        own.scheduler.advanceUntilIdle()
        erase.join()

        assertFalse(files.file(USER).exists())
    }

    @Test
    fun `each user has their own file, and a signed out phone opens none`() = runBlocking {
        queue("WAITING")

        session.state.value = signedIn("u2")
        assertEquals(0, data.unsettled())
        session.state.value = SessionState.SignedOut
        assertNull(store.current())
        session.state.value = signedIn()
        assertEquals(1, data.unsettled())
    }
}
