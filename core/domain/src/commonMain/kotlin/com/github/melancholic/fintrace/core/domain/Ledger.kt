package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

// The local copy with the queued writes on it. A Flow answers at once and again after every change.
interface Ledger {
    fun workspaces(): Flow<List<Workspace>> // the one used last first
    fun workspaceList(): Flow<List<Workspace>?> // null: never fetched, so none may not be said
    fun openWorkspace(): Flow<Workspace?>
    suspend fun open(id: WorkspaceId)

    fun accounts(workspace: WorkspaceId): Flow<List<Account>> // the archived ones too
    fun categories(workspace: WorkspaceId): Flow<CategoryTree>
    fun feed(workspace: WorkspaceId, limit: Int): Flow<FeedPage> // a longer list: a larger limit
    fun feed(account: AccountId, limit: Int): Flow<FeedPage>
    fun recordedBalances(account: AccountId): Flow<List<RecordedBalance>>

    // The days whose expenses writes made here have changed since the last pull: Core's answers may not have them.
    fun changedDays(workspace: WorkspaceId): Flow<Set<LocalDate>>

    // Read once, to fill a form: what is typed must not move under the user.
    suspend fun operation(id: OperationId): Operation?
    suspend fun transfer(id: TransferId): Transfer?
}
