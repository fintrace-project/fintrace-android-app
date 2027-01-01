package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreRefusal
import com.github.melancholic.fintrace.core.api.Decimal
import com.github.melancholic.fintrace.core.api.contract.CategorySystemCode
import com.github.melancholic.fintrace.core.api.contract.CategoryTreeNodeRequest
import com.github.melancholic.fintrace.core.api.contract.CategoryTreeTopNodeRequest
import com.github.melancholic.fintrace.core.api.contract.CreateAccountRequest
import com.github.melancholic.fintrace.core.api.contract.CreateCategoryTreeRequest
import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.CreationState
import com.github.melancholic.fintrace.core.domain.DraftAccount
import com.github.melancholic.fintrace.core.domain.DraftCategory
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.WorkspaceCreation
import com.github.melancholic.fintrace.core.domain.WorkspaceDraft
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import io.ktor.client.engine.HttpClientEngine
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

// Straight to Core, never through the queue.
internal class CoreCreation(
    private val session: Session,
    private val tokens: AccessTokens,
    private val connection: Connection,
    private val engine: HttpClientEngine,
    private val sync: Sync,
    private val zone: () -> String,
    private val scope: CoroutineScope,
    private val newWorkspaces: NewWorkspaces = NewWorkspaces(),
) : WorkspaceCreation {
    private val current = MutableStateFlow<CreationState>(CreationState.Idle)
    override val state = current.asStateFlow()

    private val kept = MutableStateFlow<Sending?>(null)
    private var running: Job? = null

    init {
        // Unconfined: a run must be cancelled before anything else happens as another user.
        scope.launch(Dispatchers.Unconfined) {
            session.state.map(::signedInUser).distinctUntilChanged().collect {
                if (kept.value?.user == it) return@collect
                running?.cancel()
                kept.value = null
                current.value = CreationState.Idle
            }
        }
    }

    override fun create(draft: WorkspaceDraft) {
        val user = signedInUser(session.state.value) ?: return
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
        // Known before it starts, so that a change of user finds it to cancel.
        val run = scope.launch(start = CoroutineStart.LAZY) { run(sending) }
        running = run
        run.start()
    }

    private suspend fun run(sending: Sending) {
        var refusal: Refusal? = null
        try {
            UserClient(sending.user, session, tokens, connection, engine).use { core -> refusal = Run(core, sending).send() }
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

    private inner class Run(
        private val core: UserClient,
        private val sending: Sending,
    ) {
        private val draft = sending.draft

        // The refusal of an account, the others still sent; anything else throws.
        suspend fun send(): Refusal? {
            val workspace = sending.workspace
                ?: newWorkspaces.create(core, sending.user, draft.name, draft.defaultCurrency).also {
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
