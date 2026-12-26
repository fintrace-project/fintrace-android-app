package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.ImportFile
import com.github.melancholic.fintrace.core.domain.ImportState
import com.github.melancholic.fintrace.core.domain.ImportState.Interruption
import com.github.melancholic.fintrace.core.domain.ImportTarget
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

// Ends at once, the same way every time, and never opens the file.
internal class FakeImport(
    private val end: ImportEnd,
    private val started: MutableStateFlow<List<Pair<ImportTarget, ImportFile>>>,
    private val add: (name: String, currency: String) -> WorkspaceId,
    private val activate: (WorkspaceId) -> Unit,
) : Import {
    override val state = MutableStateFlow<ImportState>(ImportState.Idle)

    // What a retry uses again.
    private val made = mutableMapOf<ImportTarget.New, WorkspaceId>()

    override fun start(target: ImportTarget, file: ImportFile) {
        started.update { it + (target to file) }
        val known = when (target) {
            is ImportTarget.Existing -> target.workspace
            is ImportTarget.New -> made[target]
        }
        state.value = when (end) {
            ImportEnd.DONE -> {
                val workspace = known ?: create(target as ImportTarget.New)
                activate(workspace)
                made.remove(target)
                ImportState.Done(workspace, accounts = 3, categories = 20, operations = 500)
            }

            ImportEnd.REFUSED -> ImportState.Refused(
                known ?: create(target as ImportTarget.New),
                Refusal("INVALID_DUMP", emptySet(), traceId = "trace-import"),
            )

            ImportEnd.UNKNOWN -> ImportState.Stopped(known ?: create(target as ImportTarget.New), Interruption.UNKNOWN)

            // These stop before there is a workspace to create.
            ImportEnd.OFFLINE -> ImportState.Stopped(known, Interruption.OFFLINE)

            ImportEnd.SIGN_IN_NEEDED -> ImportState.Stopped(known, Interruption.SIGN_IN_NEEDED)

            ImportEnd.TOO_LARGE -> ImportState.Stopped(known, Interruption.TOO_LARGE)
        }
    }

    override fun dismiss() {
        state.value = ImportState.Idle
    }

    private fun create(target: ImportTarget.New) = add(target.name, target.defaultCurrency).also { made[target] = it }
}
