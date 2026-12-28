package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreRefusal
import com.github.melancholic.fintrace.core.api.ListedWorkspace
import com.github.melancholic.fintrace.core.api.contract.CreateWorkspaceRequest
import com.github.melancholic.fintrace.core.api.contract.WorkspaceStatus
import com.github.melancholic.fintrace.core.api.listedWorkspaces
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal suspend fun UserClient.listed(): List<ListedWorkspace> = call {
    listedWorkspaces(workspaces.getWorkspaces(includeArchived = true).response.bodyAsText())
}

// Core takes no id for a workspace: what was there before is how a lost answer's one is told from the others.
private data class Lost(
    val user: String,
    val name: String,
    val currency: String,
)

// Creates a workspace, and after a lost answer finds it again instead of making a second.
internal class NewWorkspaces {
    private val lost = MutableStateFlow<Map<Lost, Set<String>>>(emptyMap())

    // A creation and an import asked at once must not both adopt one lost workspace.
    private val one = Mutex()

    suspend fun create(
        core: UserClient,
        user: String,
        name: String,
        currency: String
    ): String = one.withLock { find(core, user, name, currency) }

    private suspend fun find(
        core: UserClient,
        user: String,
        name: String,
        currency: String
    ): String {
        val key = Lost(user, name, currency)
        val listed = core.listed()
        lost.value[key]?.let { before ->
            listed.filterIsInstance<ListedWorkspace.Readable>().map { it.workspace }.firstOrNull {
                it.id !in before && it.name == name && it.defaultCurrency == currency && it.status == WorkspaceStatus.NEW
            }?.let {
                lost.update { all -> all - key }
                return it.id
            }
        }
        // Noted before it is sent: however the answer gets lost, the next attempt looks first.
        lost.update { all -> all + (key to listed.map { it.id }.toSet()) }
        return try {
            core.call { workspaces.createNewWorkspace(CreateWorkspaceRequest(name, currency)).body().id }
                .also { lost.update { all -> all - key } }
        } catch (e: CoreRefusal) {
            lost.update { all -> all - key }
            throw e
        }
    }
}
