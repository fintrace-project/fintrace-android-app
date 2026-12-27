package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.data.db.Workspace
import kotlinx.coroutines.CancellationException

private data class Asked(
    val workspace: String,
    val version: Long,
    val touchedAt: String?,
    val day: String,
)

// The balance query against Core's figures. A difference changes nothing on screen, Core's figure stands.
internal class BalanceCheck {
    // A difference can be a write the pair does not show, so it is pulled again. Asked once: a query that
    // differs by itself must not pull at every sync.
    private val asked = mutableSetOf<Asked>()

    // Inside the pull's transaction, so it must not throw.
    fun asksForPull(
        database: LocalDatabase,
        workspace: Workspace,
        day: String,
        figures: Map<String, Long>,
    ): Boolean {
        val differing = try {
            val estimates = database.accountRowQueries.pulledEstimates(day, workspace.id).executeAsList()
                .associate { it.id to it.estimate }
            figures.filter { (account, figure) -> estimates[account] != figure }.keys
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // SQLite refuses a sum that leaves a Long.
            logFailure("balance check", e)
            return false
        }
        if (differing.isEmpty()) return false
        differing.forEach(::logDifference)
        return asked.add(Asked(workspace.id, workspace.version, workspace.touched_at, day))
    }
}
