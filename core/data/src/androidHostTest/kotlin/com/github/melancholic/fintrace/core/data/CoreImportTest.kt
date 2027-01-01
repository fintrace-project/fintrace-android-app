package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.ImportFile
import com.github.melancholic.fintrace.core.domain.ImportState
import com.github.melancholic.fintrace.core.domain.ImportState.Interruption
import com.github.melancholic.fintrace.core.domain.ImportTarget
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.domain.Write
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.toByteArray
import io.ktor.utils.io.writer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.RawSource
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private const val AT = "2027-02-03T07:00:00Z"
private const val JOB = """{"status":"SUCCEEDED","accounts":3,"categories":24,"operations":1250}"""
private const val PROBLEM = "application/problem+json"

private class Upload(
    val workspace: String,
    val body: String,
    val token: String?
)

private fun MockRequestHandleScope.json(
    body: String,
    status: Int = 200,
    type: String = "application/json"
) = respond(body, HttpStatusCode.fromValue(status), headersOf(HttpHeaders.ContentType, type))

private fun MockRequestHandleScope.problem(status: Int, code: String) = json("""{"code":"$code","traceId":"t1"}""", status, PROBLEM)

private typealias Answer = suspend MockRequestHandleScope.(workspace: String) -> HttpResponseData

private fun answer(block: Answer): Answer = block

// Keeps the workspaces and their statuses; the importer answers what the test says.
private class ImportingCore {
    val workspaces = LinkedHashMap<String, String>() // id to status
    val names = mutableMapOf<String, String>()
    val requests = CopyOnWriteArrayList<HttpRequestData>()
    val uploads = CopyOnWriteArrayList<Upload>()

    // In place of the importer's success, the body read.
    var onImport: (suspend MockRequestHandleScope.(workspace: String) -> HttpResponseData)? = null

    // In place of it with the body left unread, as when no connection was made.
    var unread: (suspend MockRequestHandleScope.() -> HttpResponseData)? = null

    // Statuses the next reads find, before what `workspaces` holds.
    val reads = ArrayDeque<String>()
    var listFails = false
    var loseCreate = false
    var listDelay = 0L

    val engine = MockEngine { handle(it) }

    val created get() = requests.count { it.method == HttpMethod.Post && it.url.encodedPath.endsWith("/workspaces") }

    @OptIn(DelicateCoroutinesApi::class)
    private suspend fun MockRequestHandleScope.handle(request: HttpRequestData): HttpResponseData {
        requests += request
        val path = request.url.encodedPath.removePrefix("/api/v1/").split("/")
        if (path.last() == "import") {
            val workspace = path[1]
            unread?.let { return it() }
            val body = request.body as OutgoingContent.WriteChannelContent
            // As a real engine reads it, a failing body closing the channel with its cause.
            val bytes = GlobalScope.writer { body.writeTo(channel) }.channel.toByteArray()
            uploads += Upload(workspace, bytes.decodeToString(), request.headers[HttpHeaders.Authorization])
            onImport?.let { return it(workspace) }
            workspaces[workspace] = "ACTIVE"
            return json(JOB)
        }
        if (request.method == HttpMethod.Post) {
            val id = "w${workspaces.size + 1}"
            workspaces[id] = "NEW"
            names[id] = "Trips"
            if (loseCreate) {
                loseCreate = false
                throw IOException("cut off")
            }
            return json(workspace(id, "NEW"), 201)
        }
        if (listFails) throw IOException("no network")
        delay(listDelay)
        val next = reads.removeFirstOrNull()
        return json("""{"items":[${workspaces.entries.joinToString { workspace(it.key, next ?: it.value) }}]}""")
    }

    private fun workspace(id: String, status: String) = """{"id":"$id","name":"${names[id] ?: "Holiday"}","status":"$status",
        "defaultCurrency":"EUR","version":1,"createdAt":"$AT","updatedAt":"$AT"}"""
}

private class Syncs : Sync {
    override val state = MutableStateFlow(SyncState())
    val requested = MutableStateFlow(0)

    override fun request() {
        requested.update { it + 1 }
    }

    override suspend fun run() = state.value
}

private class Picked(
    private val content: ByteArray = "SQLite".encodeToByteArray(),
    override val size: Long? = content.size.toLong(),
    private val readable: Boolean = true,
) : ImportFile {
    override val name = "history.mok"
    var opened = 0

    override fun open(): RawSource {
        check(readable) { "no permission" }
        opened++
        return Buffer().apply { write(content) }
    }
}

private val NEW = ImportTarget.New("Trips", "EUR")
private val EXISTING = ImportTarget.Existing(WorkspaceId("w1"))

class CoreImportTest {
    private val core = ImportingCore()
    private val session = TestSession()
    private val tokens = TestTokens()
    private val sync = Syncs()
    private val uncaught = CopyOnWriteArrayList<Throwable>()
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> uncaught += e },
    )
    private val files = TestFiles()
    private val store = LocalStore(files, session, scope)
    private var now = Instant.parse("2027-02-03T07:00:00Z")
    private val time = object : Clock {
        override fun now() = this@CoreImportTest.now
    }
    private var accessTokens: AccessTokens = tokens
    private var runs = scope
    private val import by lazy {
        CoreImport(
            session, accessTokens, TestConnection(), core.engine, sync, NewWorkspaces(), store,
            { "Europe/Helsinki" }, runs, 5.milliseconds, time,
        )
    }

    @AfterTest
    fun close() {
        scope.cancel()
        files.clear()
    }

    private fun marked(workspace: String = "w1") = runBlocking { store.current()!!.read { markedSince(workspace, time.now()) != null } }

    private fun queue(refused: Boolean = false) = runBlocking {
        store.current()!!.write {
            queuedWriteQueries.append("w1", "operation.create", "o1", 1, "{}", 0)
            if (refused) queuedWriteQueries.setRefused("{}", queuedWriteQueries.ofEntity("o1").executeAsList().single().seq)
        }
    }

    // Whatever the run was still going to do, it has done.
    private fun finish() = runBlocking { withTimeout(10_000) { import.running!!.join() } }

    // As a full disk does.
    private fun failDeletes() = sql("CREATE TRIGGER full BEFORE DELETE ON cached_answer BEGIN SELECT RAISE(ABORT, 'full'); END")

    private fun sql(statement: String) = JdbcSqliteDriver("jdbc:sqlite:${files.file(checkNotNull(store.userNow())).path}").use {
        it.execute(null, statement, 0)
    }

    private fun existing(status: String = "NEW") {
        core.workspaces["w1"] = status
    }

    private fun await(condition: (ImportState) -> Boolean) = runBlocking { withTimeout(10_000) { import.state.first(condition) } }

    private fun ended() = await {
        it !is ImportState.Running && !(it is ImportState.Stopped && it.why == Interruption.UNKNOWN)
    }

    private fun send(target: ImportTarget = EXISTING, file: ImportFile = Picked()): ImportState {
        import.start(target, file)
        return ended()
    }

    // The sync is asked for just after the end is told.
    private fun awaitSync() = runBlocking { withTimeout(10_000) { sync.requested.first { it >= 1 } } }

    private fun refused(
        code: String,
        workspace: String? = "w1",
        traceId: String? = null
    ) = ImportState.Refused(workspace?.let(::WorkspaceId), Refusal(code, emptySet(), traceId))

    private fun stopped(why: Interruption, workspace: String? = "w1") = ImportState.Stopped(workspace?.let(::WorkspaceId), why)

    private val done = ImportState.Done(WorkspaceId("w1"), 3, 24, 1250)
    private val landed = ImportState.Done(WorkspaceId("w1"), null, null, null)

    @Test
    fun `an existing workspace gets the file and the zone once, and a sync is asked for`() {
        existing()

        assertEquals(done, send())

        val upload = core.uploads.single()
        assertEquals("w1", upload.workspace)
        assertTrue("Europe/Helsinki" in upload.body)
        assertTrue("SQLite" in upload.body)
        assertEquals(0, core.created)
        awaitSync()
        assertFalse(marked())
    }

    @Test
    fun `a new target creates the workspace first`() {
        assertEquals(done, send(NEW))

        assertEquals(1, core.created)
        assertEquals("w1", core.uploads.single().workspace)
    }

    @Test
    fun `a file over the limit is refused before anything is asked`() {
        assertEquals(stopped(Interruption.TOO_LARGE, null), send(NEW, Picked(size = 50L * 1024 * 1024 + 1)))

        assertEquals(0, core.requests.size)
    }

    @Test
    fun `a file of unknown size is counted while it is sent`() {
        existing()

        assertEquals(stopped(Interruption.TOO_LARGE), send(file = Picked(ByteArray(50 * 1024 * 1024 + 1), size = null)))

        assertEquals(0, core.uploads.size)
    }

    @Test
    fun `a file that cannot be read creates nothing`() {
        assertEquals(refused("FILE_UNREADABLE", null), send(NEW, Picked(readable = false)))

        assertEquals(0, core.requests.size)
    }

    @Test
    fun `a retry uses the workspace already created`() {
        core.onImport = { problem(422, "INVALID_DUMP") }
        assertEquals(refused("INVALID_DUMP", traceId = "t1"), send(NEW))

        core.onImport = null
        assertEquals(done, send(NEW))

        assertEquals(1, core.created)
    }

    @Test
    fun `a lost answer to the create makes no second workspace`() {
        core.loseCreate = true
        assertEquals(stopped(Interruption.OFFLINE, null), send(NEW))

        assertEquals(done, send(NEW))

        assertEquals(1, core.created)
    }

    @Test
    fun `a failed job, and each refusal of the importer, is told with nothing repeated`() {
        existing()
        val answers = listOf(
            answer { json("""{"status":"FAILED","problems":[{}]}""", 422) } to refused("IMPORT_FAILED"),
            answer { problem(409, "WORKSPACE_STATUS_X") } to refused("WORKSPACE_STATUS_X", traceId = "t1"),
            answer { problem(503, "CORE_UNAVAILABLE") } to refused("CORE_UNAVAILABLE", traceId = "t1"),
            answer { problem(429, "SLOW_DOWN") } to refused("SLOW_DOWN", traceId = "t1"),
            answer { problem(404, "ROUTE_NOT_FOUND") } to refused("ROUTE_NOT_FOUND", traceId = "t1"),
            answer { json("<html>", 403, "text/html") } to refused("ACCESS_DENIED"),
            answer { problem(413, "UPLOAD_TOO_LARGE") } to stopped(Interruption.TOO_LARGE),
            answer { json("", 413, "text/html") } to stopped(Interruption.TOO_LARGE),
        )
        for ((answer, expected) in answers) {
            core.uploads.clear()
            core.onImport = answer

            assertEquals(expected, send())
            assertEquals(1, core.uploads.size)
        }
    }

    @Test
    fun `a 401 is not answered with a second upload, and a renewed token asks for Import again`() {
        existing()
        core.onImport = { problem(401, "CALLER_TOKEN_REJECTED") }

        assertEquals(refused("TOKEN_RENEWED"), send())
        assertEquals(1, core.uploads.size)
        assertEquals(listOf("token-1"), tokens.refused)
        assertFalse(marked())

        core.onImport = null
        send()
        assertEquals("Bearer token-2", core.uploads.last().token)
    }

    @Test
    fun `a 401 whose token cannot be renewed asks to sign in`() {
        existing()
        core.onImport = {
            tokens.token = null
            problem(401, "CALLER_TOKEN_REJECTED")
        }
        accessTokens = object : AccessTokens by tokens {
            override suspend fun refused(token: String) = Unit
        }

        assertEquals(stopped(Interruption.SIGN_IN_NEEDED), send())
    }

    @Test
    fun `a gateway's answer is settled by the status, the upload not repeated`() {
        for (status in listOf(500, 502, 504, 520, 524)) {
            val test = CoreImportTest()
            test.existing()
            test.core.onImport = {
                // Core finishes after the gateway has given up.
                test.core.reads += listOf("IMPORTING", "IMPORTING")
                test.core.workspaces["w1"] = "ACTIVE"
                problem(status, "UPSTREAM_TIMEOUT")
            }

            assertEquals(test.landed, test.send(), "$status")
            assertEquals(1, test.core.uploads.size, "$status")
            test.close()
        }
    }

    @Test
    fun `no answer and a workspace that stays new is no sign yet, the block staying`() {
        existing()
        core.onImport = { throw IOException("cut off") }

        import.start(EXISTING, Picked())
        await { it == refused("IMPORT_NOT_FINISHED") }

        assertTrue(marked())
        assertEquals(1, core.uploads.size)

        now += 8.minutes
        finish()
        assertEquals(refused("IMPORT_NEVER_ARRIVED"), import.state.value)
        assertFalse(marked())
    }

    @Test
    fun `a database that fails at the end still has the end told`() {
        existing()
        core.onImport = {
            failDeletes()
            json(JOB)
        }

        assertEquals(done, send())
        finish()

        assertEquals(emptyList(), uncaught)
    }

    @Test
    fun `a database that fails as a block runs out is tried again`() {
        existing()
        runBlocking { store.current()!!.write { mark("w1", now.toEpochMilliseconds()) } }
        failDeletes()
        ImportBlocks(store, time, scope, 5.milliseconds)

        now += 8.minutes
        runBlocking { delay(200) }
        assertEquals(emptyList(), uncaught)
        sql("DROP TRIGGER full")

        runBlocking {
            withTimeout(10_000) {
                while (store.current()!!.read { cachedAnswerQueries.ofRequest("import-block").executeAsList() }.isNotEmpty()) delay(5)
            }
        }
    }

    @Test
    fun `a new run waits for the one before it to be over, so that its mark stays`() {
        existing()
        val hold = AtomicBoolean()
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        accessTokens = object : AccessTokens by tokens {
            override suspend fun current(): String? {
                if (hold.compareAndSet(true, false)) {
                    withContext(NonCancellable) {
                        held.complete(Unit)
                        release.await()
                    }
                }
                return tokens.current()
            }
        }
        core.onImport = { throw IOException("cut off") }
        import.start(EXISTING, Picked())
        await { it == refused("IMPORT_NOT_FINISHED") }
        hold.set(true)
        runBlocking { withTimeout(10_000) { held.await() } }

        core.onImport = null
        import.start(EXISTING, Picked())
        runBlocking { delay(200) }

        assertEquals(1, core.uploads.size)
        release.complete(Unit)
        assertEquals(done, ended())
        assertEquals(2, core.uploads.size)
    }

    @Test
    fun `an importer still parsing is followed into Core's IMPORTING and to the end`() {
        existing()
        core.onImport = { throw IOException("cut off") }
        import.start(EXISTING, Picked())
        await { it == refused("IMPORT_NOT_FINISHED") }

        core.workspaces["w1"] = "IMPORTING"
        await { it == stopped(Interruption.UNKNOWN) }
        core.workspaces["w1"] = "ACTIVE"
        finish()

        assertEquals(landed, import.state.value)
        assertFalse(marked())
    }

    @Test
    fun `another press while there is no sign yet takes a 409 for its own import`() {
        existing()
        core.onImport = { throw IOException("cut off") }
        import.start(EXISTING, Picked())
        await { it == refused("IMPORT_NOT_FINISHED") }

        core.onImport = {
            core.workspaces["w1"] = "ACTIVE"
            problem(409, "WORKSPACE_NOT_IMPORTABLE")
        }

        assertEquals(landed, send())
        assertEquals(2, core.uploads.size)
    }

    @Test
    fun `the first upload's 409 is a refusal, somebody else having used the workspace`() {
        existing()
        core.onImport = {
            core.workspaces["w1"] = "ACTIVE"
            problem(409, "WORKSPACE_NOT_IMPORTABLE")
        }

        assertEquals(refused("WORKSPACE_NOT_IMPORTABLE", traceId = "t1"), send())
    }

    @Test
    fun `after a definite refusal a workspace found in use is not taken for this import`() {
        existing()
        core.onImport = { problem(422, "INVALID_DUMP") }
        send()
        core.workspaces["w1"] = "ACTIVE"

        assertEquals(refused("WORKSPACE_NOT_IMPORTABLE"), send())
    }

    @Test
    fun `a status this version does not know is waited out, not told as gone`() {
        existing()
        core.onImport = {
            core.workspaces["w1"] = "PAUSED"
            throw IOException("cut off")
        }
        import.start(EXISTING, Picked())
        await { it == stopped(Interruption.UNKNOWN) }
        val reads = core.requests.size
        runBlocking { withTimeout(10_000) { while (core.requests.size < reads + 6) delay(5) } }
        assertEquals(stopped(Interruption.UNKNOWN), import.state.value)

        core.workspaces["w1"] = "ACTIVE"

        assertEquals(landed, ended())
    }

    @Test
    fun `an empty file is refused before a workspace is made`() {
        assertEquals(refused("FILE_EMPTY", null), send(NEW, Picked(ByteArray(0))))
        assertEquals(refused("FILE_EMPTY", null), send(NEW, Picked(ByteArray(0), size = null)))

        assertEquals(0, core.requests.size)
    }

    @Test
    fun `the limit leaves room for the framing of the request`() {
        assertEquals(stopped(Interruption.TOO_LARGE, null), send(NEW, Picked(size = 50L * 1024 * 1024)))
    }

    @Test
    fun `the file is opened once, for the check and the upload`() {
        val file = Picked()

        send(NEW, file)

        assertEquals(1, file.opened)
    }

    @Test
    fun `refused writes are told apart from waiting ones`() {
        existing()
        queue(refused = true)

        assertEquals(refused("WRITES_REFUSED"), send())

        assertEquals(0, core.uploads.size)
    }

    @Test
    fun `while one workspace is imported into, another's entries go out and its own are refused`() {
        Phone().use { phone ->
            phone.core.workspaces.clear()
            phone.core.workspaces += FakeWorkspace("w1", status = "NEW")
            phone.core.workspaces += FakeWorkspace("w2")
            phone.pass()
            phone.core.requests.clear()
            val outbox = LocalOutbox(phone.store, phone.time)
            val content = OperationContent(
                AccountId("w2-card"),
                CategoryId("w2-groceries"),
                Kind.EXPENSE,
                Amount(10_000),
                OccurredAt.parse(MOMENT),
                null,
            )
            val arrived = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            existing()
            core.onImport = {
                arrived.complete(Unit)
                release.await()
                json(JOB)
            }
            val running = CoreImport(
                phone.session, phone.tokens, phone.connection, core.engine, sync, NewWorkspaces(), phone.store,
                { "Europe/Helsinki" }, scope, 5.milliseconds, phone.time,
            )
            running.start(EXISTING, Picked())
            runBlocking { arrived.await() }

            val shown = phone.workspaces().first { it.id.value == "w1" }
            assertEquals(WorkspaceStatus.IMPORTING, shown.status)
            assertFalse(shown.writable)
            assertFailsWith<Importing> {
                runBlocking { outbox.submit(WorkspaceId("w1"), Write.CreateOperation(OperationId("o8"), content)) }
            }
            runBlocking { outbox.submit(WorkspaceId("w2"), Write.CreateOperation(OperationId("o9"), content)) }
            phone.pass()
            assertEquals(1, phone.core.sent.size)

            release.complete(Unit)
            runBlocking { withTimeout(10_000) { running.running!!.join() } }
            assertTrue(phone.workspaces().first { it.id.value == "w1" }.writable)
        }
    }

    @Test
    fun `the block outlives the process, and lasts no longer than 7 minutes either way of the clock`() {
        Phone().use { phone ->
            phone.core.workspaces.single().status = "NEW"
            phone.pass()
            val sent = phone.now
            phone.database { mark("w1", sent.toEpochMilliseconds()) }
            // Another process over the same files.
            val store = LocalStore(phone.files, phone.session, scope)
            var at = sent + 6.minutes
            val clock = object : Clock {
                override fun now() = at
            }
            val ledger = LocalLedger(store, phone.clock, clock)
            fun writable() = runBlocking { ledger.workspaces().first().single().writable }

            assertFalse(writable())
            at = sent + 8.minutes
            assertTrue(writable())
            at = sent - 6.minutes
            assertFalse(writable())
            at = sent - 1.days
            assertTrue(writable())
        }
    }

    @Test
    fun `a block whose time is over is taken away, which tells the screens`() {
        existing()
        runBlocking { store.current()!!.write { mark("w1", now.toEpochMilliseconds()) } }
        ImportBlocks(store, time, scope, 5.milliseconds)

        now += 8.minutes

        runBlocking {
            withTimeout(10_000) {
                while (store.current()!!.read { cachedAnswerQueries.ofRequest("import-block").executeAsList() }.isNotEmpty()) delay(5)
            }
        }
    }

    @Test
    fun `a creation and an import asked at once do not adopt one lost workspace`() {
        val shared = NewWorkspaces()
        core.loseCreate = true
        // So that both ask for the list before either has its answer.
        core.listDelay = 50
        UserClient("u1", session, tokens, TestConnection(), core.engine).use { client ->
            runBlocking {
                assertFailsWith<IOException> { shared.create(client, "u1", "Trips", "EUR") }
                val both = List(2) { async(Dispatchers.Default) { shared.create(client, "u1", "Trips", "EUR") } }.awaitAll()
                assertEquals(2, both.toSet().size)
            }
        }
    }

    @Test
    fun `while it is checked nothing else starts, and reads that fail are asked again`() {
        existing()
        val release = CompletableDeferred<Unit>()
        core.onImport = {
            core.listFails = true
            release.complete(Unit)
            throw IOException("cut off")
        }
        import.start(EXISTING, Picked())
        runBlocking { release.await() }
        await { it == stopped(Interruption.UNKNOWN) }

        import.start(EXISTING, Picked())
        import.dismiss()
        assertEquals(stopped(Interruption.UNKNOWN), import.state.value)
        assertTrue(marked())

        core.workspaces["w1"] = "ACTIVE"
        core.listFails = false

        assertEquals(landed, ended())
        assertEquals(1, core.uploads.size)
        assertFalse(marked())
    }

    @Test
    fun `a retry that finds the history there after an unaccounted send is done, not refused`() {
        existing()
        core.onImport = { throw IOException("cut off") }
        import.start(EXISTING, Picked())
        await { it == refused("IMPORT_NOT_FINISHED") }
        import.dismiss()
        core.workspaces["w1"] = "ACTIVE"

        assertEquals(landed, send())

        assertEquals(1, core.uploads.size)
    }

    @Test
    fun `a connection that was never made is offline, with nothing to check`() {
        existing()
        core.unread = { throw IOException("no network") }

        assertEquals(stopped(Interruption.OFFLINE), send())

        assertEquals(1, core.requests.count { it.method == HttpMethod.Get })
    }

    @Test
    fun `a workspace no longer new is not sent to`() {
        existing("ACTIVE")

        assertEquals(refused("WORKSPACE_NOT_IMPORTABLE"), send())

        assertEquals(0, core.uploads.size)
    }

    @Test
    fun `an import another device runs into it is refused as busy, its end not told as this one's`() {
        existing("IMPORTING")

        assertEquals(refused("IMPORT_BUSY"), send())

        assertEquals(0, core.uploads.size)
        assertFalse(marked())
    }

    @Test
    fun `writes waiting for the workspace keep the file from going`() {
        existing()
        queue()

        assertEquals(refused("WRITES_WAITING"), send())

        assertEquals(0, core.uploads.size)
        assertFalse(marked())
    }

    @Test
    fun `a second start during a run sends nothing, and the queue is held for its workspace`() {
        existing()
        val arrived = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        core.onImport = {
            arrived.complete(Unit)
            release.await()
            json(JOB)
        }
        import.start(EXISTING, Picked())
        runBlocking { arrived.await() }

        val second = Picked()
        import.start(NEW, second)
        import.dismiss()

        assertEquals(ImportState.Running(WorkspaceId("w1")), import.state.value)
        assertTrue(marked())
        assertEquals(0, second.opened)
        release.complete(Unit)
        ended()
        assertEquals(1, core.uploads.size)

        import.dismiss()
        assertEquals(ImportState.Idle, import.state.value)
    }

    @Test
    fun `a sign-out in the middle ends it, and another user finds nothing`() {
        existing()
        val arrived = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        core.onImport = {
            arrived.complete(Unit)
            release.await()
            json(JOB)
        }
        import.start(EXISTING, Picked())
        runBlocking { arrived.await() }

        session.state.value = SessionState.SignedOut
        session.state.value = signedIn("u2")
        release.complete(Unit)
        finish()

        assertEquals(ImportState.Idle, import.state.value)
        assertFalse(marked())
        assertEquals(0, sync.requested.value)
    }

    private fun anotherUserAtToken(number: Int) = object : AccessTokens by tokens {
        var asked = 0

        override suspend fun current(): String {
            if (++asked == number) session.state.value = signedIn("u2")
            return "token"
        }
    }

    @Test
    fun `a token of another user never carries the file`() {
        existing()
        accessTokens = anotherUserAtToken(2)

        import.start(EXISTING, Picked())
        finish()

        assertEquals(0, core.uploads.size)
        assertEquals(ImportState.Idle, import.state.value)
    }

    @Test
    fun `another user signed in as an import starts ends it`() {
        accessTokens = anotherUserAtToken(1)
        runs = CoroutineScope(scope.coroutineContext + InPlace)

        import.start(NEW, Picked())
        finish()

        assertEquals(ImportState.Idle, import.state.value)
        assertEquals(0, sync.requested.value)
    }

    @Test
    fun `a sign-in that is needed is said before anything is made`() {
        tokens.token = null

        assertEquals(stopped(Interruption.SIGN_IN_NEEDED, null), send(NEW))

        assertEquals(0, core.created)
    }
}
