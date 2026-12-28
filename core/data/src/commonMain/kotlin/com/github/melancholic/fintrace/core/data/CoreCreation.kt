package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreClient
import com.github.melancholic.fintrace.core.api.CoreRefusal
import com.github.melancholic.fintrace.core.api.Decimal
import com.github.melancholic.fintrace.core.api.ListedWorkspace
import com.github.melancholic.fintrace.core.api.NoVerdict
import com.github.melancholic.fintrace.core.api.contract.CategorySystemCode
import com.github.melancholic.fintrace.core.api.contract.CategoryTreeNodeRequest
import com.github.melancholic.fintrace.core.api.contract.CategoryTreeTopNodeRequest
import com.github.melancholic.fintrace.core.api.contract.CreateAccountRequest
import com.github.melancholic.fintrace.core.api.contract.CreateCategoryTreeRequest
import com.github.melancholic.fintrace.core.api.contract.CreateWorkspaceRequest
import com.github.melancholic.fintrace.core.api.contract.WorkspaceStatus
import com.github.melancholic.fintrace.core.api.listedWorkspaces
import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.CreationState
import com.github.melancholic.fintrace.core.domain.DraftAccount
import com.github.melancholic.fintrace.core.domain.DraftCategory
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.WorkspaceCreation
import com.github.melancholic.fintrace.core.domain.WorkspaceDraft
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private fun userOf(state: SessionState) = (state as? SessionState.SignedIn)?.user?.id

// What of one draft is in Core. A run writes it, and the retry after it reads it.
private class Sending(
    val user: String,
    val draft: WorkspaceDraft,
) {
    var workspace: String? = null
    var treeSent = draft.expense.isEmpty() && draft.income.isEmpty()
    var treeAsked = false
    val accounts = mutableSetOf<String>()

    private val trees = if (treeSent) 0 else 1

    // Requests, not things: the workspace, the tree, each account.
    val total = 1 + trees + draft.accounts.size

    val sent get() = (if (workspace == null) 0 else 1) + (if (treeSent) trees else 0) + accounts.size

    val unsent: List<String>
        get() = (if (treeSent) emptyList() else names(draft.expense + draft.income)) +
            draft.accounts.filterNot { it.key in accounts }.map { it.name }
}

private fun names(tree: List<DraftCategory>): List<String> = tree.flatMap { listOf(it.name) + names(it.children) }

// Core takes no id for a workspace: what was there before is how a lost answer's one is told from the others.
private data class Lost(
    val user: String,
    val name: String,
    val currency: String,
)

// Straight to Core, never through the queue.
internal class CoreCreation(
    private val session: Session,
    private val tokens: AccessTokens,
    private val connection: Connection,
    private val engine: HttpClientEngine,
    private val sync: Sync,
    private val zone: () -> String,
    private val scope: CoroutineScope,
) : WorkspaceCreation {
    private val current = MutableStateFlow<CreationState>(CreationState.Idle)
    override val state = current.asStateFlow()

    private val kept = MutableStateFlow<Sending?>(null)
    private val lost = MutableStateFlow<Map<Lost, Set<String>>>(emptyMap())
    private var running: Job? = null

    init {
        // Unconfined: a run must be cancelled before anything else happens as another user.
        scope.launch(Dispatchers.Unconfined) {
            session.state.map(::userOf).distinctUntilChanged().collect {
                if (kept.value?.user == it) return@collect
                running?.cancel()
                kept.value = null
                current.value = CreationState.Idle
            }
        }
    }

    override fun create(draft: WorkspaceDraft) {
        val user = userOf(session.state.value) ?: return
        val sending = Sending(user, draft)
        val before = current.getAndUpdate { if (it.takesAnother) CreationState.Sending(0, sending.total) else it }
        if (before.takesAnother) start(sending)
    }

    override fun retry() {
        val sending = kept.value ?: return
        val before = current.getAndUpdate {
            if (it is CreationState.Failed) CreationState.Sending(sending.sent, sending.total) else it
        }
        if (before is CreationState.Failed) start(sending)
    }

    override fun dismiss() {
        current.update { if (it is CreationState.Sending) it else CreationState.Idle }
    }

    private val CreationState.takesAnother
        get() = this is CreationState.Idle || this is CreationState.Done || (this is CreationState.Failed && workspace == null)

    private fun start(sending: Sending) {
        kept.value = sending
        running = scope.launch(start = CoroutineStart.LAZY) { run(sending) }.also { it.start() }
    }

    private suspend fun run(sending: Sending) {
        var refusal: Refusal? = null
        try {
            client(sending.user).use { core -> refusal = Run(core, sending).send() }
        } catch (e: CoreRefusal) {
            refusal = e.refusal()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            logFailure("creating a workspace", e)
        }
        currentCoroutineContext().ensureActive()
        val workspace = sending.workspace?.let(::WorkspaceId)
        val unsent = sending.unsent
        publish(
            if (workspace != null && unsent.isEmpty()) {
                CreationState.Done(workspace)
            } else {
                CreationState.Failed(workspace, unsent, refusal)
            },
        )
        sync.request()
    }

    // A run cancelled by a sign-out writes nothing over what the sign-out left.
    private suspend fun publish(next: CreationState) {
        val job = currentCoroutineContext()
        current.update { if (job.isActive) next else it }
    }

    private fun client(user: String): Client {
        val settings = connection.settings.value
        val access = listOfNotNull(
            settings.accessClientId?.let { "CF-Access-Client-Id" to it },
            settings.accessClientSecret?.let { "CF-Access-Client-Secret" to it },
        ).toMap()
        return Client(user, settings.baseUrl, access)
    }

    private inner class Client(
        private val user: String,
        baseUrl: String,
        headers: Map<String, String>,
    ) : AutoCloseable {
        private var sent: String? = null
        private val core = CoreClient(baseUrl, engine, headers, token = ::token)

        private suspend fun token(): String {
            val token = tokens.current()
            // Another user's token must not carry this user's draft.
            if (userOf(session.state.value) != user) throw CancellationException("Another user")
            return checkNotNull(token) { "A sign-in is needed" }.also { sent = it }
        }

        suspend fun <T> call(request: suspend CoreClient.() -> T): T = try {
            core.request()
        } catch (e: NoVerdict) {
            val used = sent
            if (e.status != 401 || used == null) throw e
            tokens.refused(used)
            core.request()
        }

        override fun close() = core.close()
    }

    private inner class Run(
        private val core: Client,
        private val sending: Sending,
    ) {
        private val draft = sending.draft

        // The refusal of an account, the others still sent; anything else throws.
        suspend fun send(): Refusal? {
            val workspace = sending.workspace ?: workspace().also {
                sending.workspace = it
                progress()
            }
            if (!sending.treeSent) {
                tree(workspace)
                sending.treeSent = true
                progress()
            }
            var refusal: Refusal? = null
            draft.accounts.filterNot { it.key in sending.accounts }.forEach {
                try {
                    account(workspace, it)
                    sending.accounts += it.key
                    progress()
                } catch (e: CoreRefusal) {
                    if (e.problem.code == "ID_TAKEN") {
                        sending.accounts += it.key
                        progress()
                    } else if (refusal == null) {
                        refusal = e.refusal()
                    }
                }
            }
            return refusal
        }

        private suspend fun progress() = publish(CreationState.Sending(sending.sent, sending.total))

        private suspend fun workspace(): String {
            val key = Lost(sending.user, draft.name, draft.defaultCurrency)
            val listed = core.call {
                listedWorkspaces(workspaces.getWorkspaces(includeArchived = true).response.bodyAsText())
            }
            lost.value[key]?.let { before ->
                listed.filterIsInstance<ListedWorkspace.Readable>().map { it.workspace }.firstOrNull {
                    it.id !in before && it.name == draft.name && it.defaultCurrency == draft.defaultCurrency &&
                        it.status == WorkspaceStatus.NEW
                }?.let {
                    lost.update { all -> all - key }
                    return it.id
                }
            }
            // Noted before it is sent: however the answer gets lost, the next attempt looks first.
            lost.update { all -> all + (key to listed.map { it.id }.toSet()) }
            return try {
                core.call {
                    workspaces.createNewWorkspace(CreateWorkspaceRequest(draft.name, draft.defaultCurrency)).body().id
                }.also { lost.update { all -> all - key } }
            } catch (e: CoreRefusal) {
                lost.update { all -> all - key }
                throw e
            }
        }

        // All or nothing in Core, so after a lost answer the workspace says whether it is there.
        private suspend fun tree(workspace: String) {
            val present = core.call { categories.getAllCategories(workspace).body().items }
            val expense = present.first { it.systemCode == CategorySystemCode.EXPENSE_ROOT }.id
            val income = present.first { it.systemCode == CategorySystemCode.INCOME_ROOT }.id
            val top = draft.expense.map { expense to it } + draft.income.map { income to it }
            // Core's own "Others" is not one of the draft's, whatever it is called.
            val there = present.filter { it.systemCode == null }.map { it.parentId to it.name }.toSet()
            // One name is enough: the others may have been renamed since.
            if (sending.treeAsked && top.any { (root, category) -> root to category.name in there }) return
            sending.treeAsked = true
            val nodes = top.map { (root, it) -> CategoryTreeTopNodeRequest(root, it.name, it.icon, it.children.nodes()) }
            core.call { categories.createCategoryTree(workspace, CreateCategoryTreeRequest(nodes)) }
        }

        private suspend fun account(workspace: String, account: DraftAccount) {
            val request = CreateAccountRequest(
                account.name,
                account.currency,
                account.key,
                account.icon,
                account.initialBalance?.let { Decimal.ofTenThousandths(it.tenThousandths) },
            )
            core.call { accounts.createNewAccount(workspace, request, zone()) }
        }
    }
}

private fun List<DraftCategory>.nodes(): List<CategoryTreeNodeRequest> =
    map { CategoryTreeNodeRequest(it.name, it.icon, it.children.nodes()) }

private fun CoreRefusal.refusal() = Refusal(problem.code, problem.errors.map { it.field }.toSet(), problem.traceId)
