package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.Query
import app.cash.sqldelight.db.SqlDriver
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TABLES = arrayOf(
    "workspace",
    "account_row",
    "category_row",
    "anchor_row",
    "entry_row",
    "queued_write",
    "balance_effect",
    "cached_answer",
    "owner",
)

// The file was closed under a caller: its user signed out.
internal class Erased : Exception("The local copy is gone")

private fun userOf(state: SessionState) = (state as? SessionState.SignedIn)?.user?.id

// The signed-in user's file. Every access runs on one thread, so none meets a close half way.
@OptIn(ExperimentalCoroutinesApi::class)
internal class LocalStore(
    private val files: DatabaseFiles,
    private val session: Session,
    scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
    private val health: LocalCopyHealth = LocalCopyHealth(),
) {
    private var opened: LocalFile? = null

    // Erased and not to be made again while its user is still signed in.
    private val erased = MutableStateFlow<String?>(null)

    private val userFile = combine(session.state.map(::userOf), erased) { user, gone -> user.takeIf { it != gone } }
        .distinctUntilChanged()
        .map(::file)

    init {
        // Unconfined: a sign-out followed at once by a sign-in must not be conflated away.
        scope.launch(Dispatchers.Unconfined) {
            session.state.collect { if (userOf(it) == null) erased.value = null }
        }
    }

    // Who is signed in; null when nobody is.
    val users = session.state.map(::userOf)

    // The same, once the secure storage was read.
    suspend fun user(): String? = userOf(session.state.first { it != SessionState.Starting })

    fun userNow(): String? = userOf(session.state.value)

    suspend fun current(): LocalFile? = file(userNow())

    suspend fun file(user: String?): LocalFile? = withContext(dispatcher) {
        // The caller read the user before getting this thread: they may have signed out since.
        if (user == null || user == erased.value || user != userOf(session.state.value)) return@withContext null
        opened?.takeIf { it.userId == user } ?: run {
            opened?.close()
            opened = null
            LocalFile(user, driver(user), dispatcher).also { opened = it }
        }
    }

    private fun driver(user: String): SqlDriver {
        val driver = files.open(user)
        try {
            LocalDatabase(driver).run { transaction { rebuildAll() } }
        } catch (e: Exception) {
            // A full disk, for one. The layer stored last is whole; a damaged file fails again on the first read.
            logFailure("rebuild", e)
        }
        return driver
    }

    // Answers at once and again after every change; `empty` while there is no file.
    fun <T> watch(empty: T, read: LocalDatabase.() -> T): Flow<T> = userFile
        .flatMapLatest { it?.watch(read) ?: flowOf(empty) }
        // The flow ends here: who watches again after a retry opens the file again.
        .catch {
            logFailure("read", it)
            health.fail()
        }.distinctUntilChanged()

    suspend fun erase() {
        val user = userOf(session.state.value) ?: return
        erased.value = user
        // Once marked, the file must go: nothing would try again.
        withContext(NonCancellable + dispatcher) {
            opened?.close()
            opened = null
            files.delete(user)
            // What could not be read is gone.
            health.retry()
        }
    }
}

internal class LocalFile(
    val userId: String,
    private val driver: SqlDriver,
    private val dispatcher: CoroutineDispatcher,
) {
    private val database = LocalDatabase(driver)
    private var closed = false

    suspend fun <T> read(block: LocalDatabase.() -> T): T = withContext(dispatcher) {
        if (closed) throw Erased()
        database.block()
    }

    suspend fun <T> write(block: LocalDatabase.() -> T): T = read { transactionWithResult { block() } }

    private class Answer<T>(
        val value: T
    )

    fun <T> watch(block: LocalDatabase.() -> T): Flow<T> = callbackFlow {
        val listener = Query.Listener { trySend(Unit) }
        driver.addListener(queryKeys = TABLES, listener = listener)
        trySend(Unit)
        awaitClose { driver.removeListener(queryKeys = TABLES, listener = listener) }
    }
        .conflate()
        .transform {
            val answer = withContext(dispatcher) { if (closed) null else Answer(database.block()) }
            if (answer != null) emit(answer.value)
        }

    // On the store's thread alone.
    fun close() {
        closed = true
        driver.close()
    }
}
