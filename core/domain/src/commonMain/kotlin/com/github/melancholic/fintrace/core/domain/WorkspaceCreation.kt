package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.StateFlow

// Straight to the servers, never through the queue.
interface WorkspaceCreation {
    val state: StateFlow<CreationState> // outlives the screen
    fun create(draft: WorkspaceDraft)
    fun retry() // sends only what is not in Core yet
    fun dismiss()
}

// A skipped step is an empty list. All three empty: the workspace stays NEW and can still be imported into.
data class WorkspaceDraft(
    val name: String,
    val defaultCurrency: String,
    val expense: List<DraftCategory>,
    val income: List<DraftCategory>,
    val accounts: List<DraftAccount>,
)

data class DraftCategory(
    val key: String,
    val name: String,
    val icon: String?,
    val children: List<DraftCategory>
)

data class DraftAccount(
    val key: String,
    val name: String,
    val icon: String?,
    val currency: String,
    val initialBalance: Amount?
)

sealed interface CreationState {
    data object Idle : CreationState

    data class Sending(
        val sent: Int,
        val total: Int
    ) : CreationState

    data class Done(
        val workspace: WorkspaceId
    ) : CreationState

    // workspace is null when Core refused the workspace itself; unsent holds the names not created.
    data class Failed(
        val workspace: WorkspaceId?,
        val unsent: List<String>,
        // Null: no answer came.
        val refusal: Refusal?
    ) : CreationState
}
