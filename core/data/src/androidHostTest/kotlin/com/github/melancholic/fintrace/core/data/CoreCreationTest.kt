package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CreationState
import com.github.melancholic.fintrace.core.domain.DraftAccount
import com.github.melancholic.fintrace.core.domain.DraftCategory
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceDraft
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

private const val AT = "2027-02-03T07:00:00Z"

private enum class Stage { LIST, WORKSPACE, CATEGORIES, TREE, CARD, CASH }

// NOT_DONE: the request never got there. LOST: Core did it, and the answer did not arrive.
private enum class Failure { NOT_DONE, LOST, REFUSED }

// Keeps what was created, as Core does: the workspace and the tree take no id, an account does.
private class CreatingCore {
    val workspaces = mutableListOf<Pair<String, String>>() // id to name
    val categories = mutableListOf<Triple<String, String, String>>() // workspace, parent, name
    val accounts = mutableMapOf<String, String>() // id to workspace
    val requests = mutableListOf<HttpRequestData>()
    val failing = mutableMapOf<Stage, Failure>()
    var gate: Pair<Stage, CompletableDeferred<Unit>>? = null
    val reached = CompletableDeferred<Unit>()

    val engine = MockEngine { handle(it) }

    fun bodies(path: String) = requests.filter { it.method == HttpMethod.Post && it.url.encodedPath.endsWith(path) }
        .map { Json.parseToJsonElement((it.body as TextContent).text).jsonObject }

    val posts get() = requests.filter { it.method == HttpMethod.Post }.map { it.url.encodedPath.removePrefix("/api/v1/") }

    private suspend fun MockRequestHandleScope.handle(request: HttpRequestData): HttpResponseData {
        requests += request
        val path = request.url.encodedPath.removePrefix("/api/v1/").split("/")
        val post = request.method == HttpMethod.Post
        val body = (request.body as? TextContent)?.let { Json.parseToJsonElement(it.text).jsonObject }
        val stage = when {
            path.size == 1 -> if (post) Stage.WORKSPACE else Stage.LIST
            path.last() == "tree" -> Stage.TREE
            path.last() == "categories" -> Stage.CATEGORIES
            body?.text("name") == "Card" -> Stage.CARD
            else -> Stage.CASH
        }
        gate?.takeIf { it.first == stage }?.let {
            reached.complete(Unit)
            it.second.await()
        }
        val failure = failing.remove(stage)
        if (failure == Failure.NOT_DONE) throw IOException("no network")
        if (failure == Failure.REFUSED) {
            return json("""{"code":"VALIDATION_FAILED","traceId":"t1","errors":[{"field":"name","message":"m"}]}""", 400, true)
        }
        val answer = answer(stage, path, body)
        if (failure == Failure.LOST) throw IOException("cut off")
        return answer
    }

    private fun JsonObject.text(name: String) = get(name)?.takeIf { it != JsonNull }?.jsonPrimitive?.content

    private fun MockRequestHandleScope.json(
        body: String,
        status: Int = 200,
        problem: Boolean = false
    ) = respond(
        body,
        HttpStatusCode.fromValue(status),
        headersOf(HttpHeaders.ContentType, if (problem) "application/problem+json" else "application/json"),
    )

    private fun workspaceJson(id: String, name: String) =
        """{"id":"$id","name":"$name","status":"${if (categories.any { it.first == id }) "ACTIVE" else "NEW"}",
        "defaultCurrency":"EUR","version":1,"createdAt":"$AT","updatedAt":"$AT"}"""

    private fun categoryJson(
        workspace: String,
        id: String,
        parent: String?,
        name: String,
        code: String?
    ) = """{"id":"$id","workspaceId":"$workspace","name":"$name","kind":"EXPENSE","archived":false,"recordedAt":"$AT",
        "parentId":${parent?.let { "\"$it\"" }},"systemCode":${code?.let { "\"$it\"" }}}"""

    private fun MockRequestHandleScope.answer(
        stage: Stage,
        path: List<String>,
        body: JsonObject?
    ): HttpResponseData = when (stage) {
        Stage.LIST -> json("""{"items":[${workspaces.joinToString { workspaceJson(it.first, it.second) }}]}""")

        Stage.WORKSPACE -> {
            val id = "w${workspaces.size + 1}"
            workspaces += id to body!!.text("workspaceName")!!
            json(workspaceJson(id, workspaces.last().second), 201)
        }

        Stage.CATEGORIES -> {
            val workspace = path[1]
            val roots = listOf(
                categoryJson(workspace, "expense-root", null, "Expenses", "EXPENSE_ROOT"),
                categoryJson(workspace, "income-root", null, "Income", "INCOME_ROOT"),
                categoryJson(workspace, "expense-others", "expense-root", "Others", "EXPENSE_OTHERS"),
                categoryJson(workspace, "income-others", "income-root", "Others", "INCOME_OTHERS"),
            )
            val own = categories.filter { it.first == workspace }
                .mapIndexed { i, it -> categoryJson(workspace, "c$i", it.second, it.third, null) }
            json("""{"items":[${(roots + own).joinToString()}]}""")
        }

        Stage.TREE -> {
            (body!!.getValue("nodes") as JsonArray).map { it.jsonObject }.forEach {
                categories += Triple(path[1], it.text("parentId")!!, it.text("name")!!)
            }
            json("""{"items":[]}""", 201)
        }

        Stage.CARD, Stage.CASH -> {
            val id = body!!.text("id")!!
            if (accounts.put(id, path[1]) != null) {
                json("""{"code":"ID_TAKEN"}""", 409, true)
            } else {
                json(
                    """{"id":"$id","workspaceId":"${path[1]}","name":"n","currency":"EUR","archived":false,"recordedAt":"$AT"}""",
                    201,
                )
            }
        }
    }
}

private class CountingSync : Sync {
    override val state = MutableStateFlow(SyncState())
    val requested = MutableStateFlow(0)

    override fun request() {
        requested.update { it + 1 }
    }

    override suspend fun run() = state.value
}

private val DRAFT = WorkspaceDraft(
    "Home",
    "EUR",
    expense = listOf(DraftCategory("e1", "Food", "icon.food.restaurant", listOf(DraftCategory("e2", "Cafes", null, emptyList())))),
    income = listOf(DraftCategory("i1", "Salary", "icon.work.salary", emptyList())),
    accounts = listOf(
        DraftAccount("a1", "Card", "icon.finance.card", "EUR", Amount(1_000_000)),
        DraftAccount("a2", "Cash", null, "USD", null),
    ),
)

private val ALL = listOf("Food", "Cafes", "Salary", "Card", "Cash")

class CoreCreationTest {
    private val core = CreatingCore()
    private val session = TestSession()
    private val tokens = TestTokens()
    private val sync = CountingSync()
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var accessTokens: AccessTokens = tokens
    private val creation by lazy {
        CoreCreation(session, accessTokens, TestConnection(), core.engine, sync, { "Europe/Helsinki" }, scope)
    }

    @AfterTest
    fun close() = scope.cancel()

    private fun ended() = runBlocking { withTimeout(10_000) { creation.state.first { it !is CreationState.Sending } } }

    private fun send(draft: WorkspaceDraft = DRAFT): CreationState {
        creation.create(draft)
        return ended()
    }

    private fun retry(): CreationState {
        creation.retry()
        return ended()
    }

    // The sync is asked for just after the end is told.
    private fun awaitSyncs(count: Int) {
        runBlocking { withTimeout(10_000) { sync.requested.first { it >= count } } }
        assertEquals(count, sync.requested.value)
    }

    // Every run over, cancelled or not. The scope's first child follows the session and never ends.
    private fun awaitRuns() = runBlocking {
        withTimeout(10_000) { scope.coroutineContext.job.children.drop(1).forEach { it.join() } }
    }

    private fun assertWhole() {
        assertEquals(1, core.workspaces.size)
        assertEquals(listOf("Food", "Salary"), core.categories.map { it.third })
        assertEquals(setOf("a1", "a2"), core.accounts.keys)
    }

    @Test
    fun `the workspace, the tree in one request, then each account with its balance and zone`() {
        assertEquals(CreationState.Done(WorkspaceId("w1")), send())

        assertEquals(
            listOf("workspaces", "workspaces/w1/categories/tree", "workspaces/w1/accounts", "workspaces/w1/accounts"),
            core.posts,
        )
        assertEquals(
            """{"nodes":[{"parentId":"expense-root","name":"Food","icon":"icon.food.restaurant",""" +
                """"children":[{"name":"Cafes","children":[]}]},""" +
                """{"parentId":"income-root","name":"Salary","icon":"icon.work.salary","children":[]}]}""",
            core.bodies("/tree").single().toString(),
        )
        val accounts = core.bodies("/accounts")
        assertEquals(
            """{"name":"Card","currency":"EUR","id":"a1","icon":"icon.finance.card","initialBalance":100}""",
            accounts[0].toString(),
        )
        assertEquals("""{"name":"Cash","currency":"USD","id":"a2"}""", accounts[1].toString())
        assertEquals("Europe/Helsinki", core.requests.last().url.parameters["timeZone"])
        awaitSyncs(1)
    }

    @Test
    fun `an empty draft is the workspace alone`() {
        assertIs<CreationState.Done>(send(DRAFT.copy(expense = emptyList(), income = emptyList(), accounts = emptyList())))

        assertEquals(listOf("workspaces"), core.posts)
    }

    @Test
    fun `a failure at any stage leaves a retry that completes it once`() {
        for (stage in Stage.entries) {
            for (failure in listOf(Failure.NOT_DONE, Failure.LOST)) {
                val test = CoreCreationTest()
                test.core.failing[stage] = failure

                val failed = assertIs<CreationState.Failed>(test.send(), "$stage $failure")
                assertNull(failed.refusal)

                assertIs<CreationState.Done>(test.retry(), "$stage $failure")
                test.assertWhole()
                test.awaitSyncs(2)
                test.close()
            }
        }
    }

    @Test
    fun `what is missing is named`() {
        core.failing[Stage.TREE] = Failure.NOT_DONE

        assertEquals(CreationState.Failed(WorkspaceId("w1"), ALL, null), send())
    }

    @Test
    fun `a lost workspace is found again by create too, and no other of its name is taken for it`() {
        core.workspaces += "old" to "Home"
        core.failing[Stage.WORKSPACE] = Failure.LOST
        assertEquals(CreationState.Failed(null, ALL, null), send())

        assertEquals(CreationState.Done(WorkspaceId("w2")), send())

        assertEquals(2, core.workspaces.size)
    }

    @Test
    fun `a refused workspace says why and nothing else is sent`() {
        core.failing[Stage.WORKSPACE] = Failure.REFUSED

        assertEquals(CreationState.Failed(null, ALL, Refusal("VALIDATION_FAILED", setOf("name"), "t1")), send())
        assertEquals(listOf("workspaces"), core.posts)
    }

    @Test
    fun `a refused account does not keep the others back`() {
        core.failing[Stage.CARD] = Failure.REFUSED

        val failed = assertIs<CreationState.Failed>(send())

        assertEquals(listOf("Card"), failed.unsent)
        assertEquals("VALIDATION_FAILED", failed.refusal?.code)
        assertEquals(setOf("a2"), core.accounts.keys)
    }

    @Test
    fun `a retry sends only the account that is missing`() {
        core.failing[Stage.CASH] = Failure.NOT_DONE
        assertEquals(CreationState.Failed(WorkspaceId("w1"), listOf("Cash"), null), send())
        core.requests.clear()

        retry()

        assertEquals(listOf("workspaces/w1/accounts"), core.posts)
        assertEquals(1, core.requests.size)
    }

    @Test
    fun `a second create or retry during a run sends nothing`() {
        val release = CompletableDeferred<Unit>()
        core.gate = Stage.TREE to release
        creation.create(DRAFT)
        runBlocking { core.reached.await() }

        creation.create(DRAFT.copy(name = "Other"))
        creation.retry()
        creation.dismiss()
        assertEquals(CreationState.Sending(1, 4), creation.state.value)
        release.complete(Unit)
        ended()

        assertWhole()
    }

    @Test
    fun `a half made workspace takes no second create`() {
        core.failing[Stage.TREE] = Failure.NOT_DONE
        send()

        creation.create(DRAFT)

        assertIs<CreationState.Failed>(creation.state.value)
        assertEquals(1, core.workspaces.size)
    }

    @Test
    fun `a 401 renews the token and goes on`() {
        var refused = false
        val inner = core.engine.config.requestHandlers.single()
        core.engine.config.requestHandlers.clear()
        core.engine.config.addHandler {
            if (!refused && it.method == HttpMethod.Post) {
                refused = true
                respond("", HttpStatusCode.Unauthorized)
            } else {
                inner(it)
            }
        }

        assertIs<CreationState.Done>(send())

        assertEquals(listOf("token-1"), tokens.refused)
        assertWhole()
    }

    @Test
    fun `a sign-out during a run ends it, and another user finds nothing`() {
        val release = CompletableDeferred<Unit>()
        core.gate = Stage.TREE to release
        creation.create(DRAFT)
        runBlocking { core.reached.await() }

        session.state.value = SessionState.SignedOut
        session.state.value = signedIn("u2")
        release.complete(Unit)
        awaitRuns()

        assertEquals(CreationState.Idle, creation.state.value)
        assertEquals(emptySet(), core.accounts.keys)
        creation.retry()
        assertEquals(CreationState.Idle, creation.state.value)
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
    fun `a token of another user is not used for this draft`() {
        accessTokens = anotherUserAtToken(2)

        creation.create(DRAFT)
        awaitRuns()

        assertEquals(emptyList(), core.posts)
        assertEquals(CreationState.Idle, creation.state.value)
    }

    @Test
    fun `another user signed in as a run starts ends it`() {
        accessTokens = anotherUserAtToken(1)
        scope = CoroutineScope(SupervisorJob() + InPlace)

        creation.create(DRAFT)
        awaitRuns()

        assertEquals(emptyList(), core.requests)
        assertEquals(CreationState.Idle, creation.state.value)
    }

    @Test
    fun `a top category renamed elsewhere after a lost answer does not get the tree sent again`() {
        core.failing[Stage.TREE] = Failure.LOST
        send()
        val sent = core.categories.size
        core.categories[0] = core.categories[0].copy(third = "Meals")

        retry()

        assertEquals(sent, core.categories.size)
    }

    @Test
    fun `a category called as Core's own Others does not stand for the tree`() {
        core.failing[Stage.TREE] = Failure.NOT_DONE
        send(DRAFT.copy(expense = DRAFT.expense + DraftCategory("e9", "Others", null, emptyList())))

        retry()

        assertEquals(listOf("Food", "Others", "Salary"), core.categories.map { it.third })
    }
}
