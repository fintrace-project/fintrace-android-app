package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.IMPORT_MAX_BYTES
import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.ImportFile
import com.github.melancholic.fintrace.core.domain.ImportState
import com.github.melancholic.fintrace.core.domain.ImportState.Interruption
import com.github.melancholic.fintrace.core.domain.ImportTarget
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.RefusedWrite
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val STARTED = "importStarted"
private const val WORKSPACE = "importWorkspace"

// What the history goes into.
sealed interface ImportOrigin {
    data class New(
        val name: String,
        val currency: String
    ) : ImportOrigin

    data class Existing(
        val workspace: WorkspaceId
    ) : ImportOrigin
}

enum class ImportTrouble {
    TOO_BIG,
    BAD_FILE,
    UNREADABLE,
    NOT_FINISHED,
    NEVER_ARRIVED,
    INTERRUPTED,
    CONNECTION,
    SIGN_IN,
    WRITES_WAITING,
    BUSY,
    BUSY_BEFORE,
    REFUSED_WRITES,
    RENEWED,
    EMPTY,
    UNAVAILABLE,
    DENIED,
    GONE,
    OTHER,
}

data class ImportProblem(
    val trouble: ImportTrouble,
    val reference: String? = null
)

sealed interface ImportPage {
    data object Loading : ImportPage

    data class Choosing(
        val name: String,
        val existing: Boolean,
        val fileName: String? = null,
        val fileSize: Long? = null,
        val problem: ImportProblem? = null,
        val made: WorkspaceId? = null, // created by an import that failed, still empty
        val offline: Boolean = false,
    ) : ImportPage {
        val tooBig get() = (fileSize ?: 0) > IMPORT_MAX_BYTES || problem?.trouble == ImportTrouble.TOO_BIG
        val ready get() = fileName != null && !offline && !tooBig && problem?.trouble != ImportTrouble.BUSY
    }

    data class Running(
        val name: String
    ) : ImportPage

    data class Checking(
        val name: String,
        val signInNeeded: Boolean
    ) : ImportPage

    data class Done(
        val name: String,
        val accounts: Int?,
        val categories: Int?,
        val operations: Int?,
    ) : ImportPage

    data class Opening(
        val name: String,
        val waiting: Boolean
    ) : ImportPage

    // The workspace is no longer new.
    data class Closed(
        val name: String
    ) : ImportPage
}

private data class Kept(
    val origin: ImportOrigin,
    val file: ImportFile?,
    val started: Boolean,
    val made: String?,
    val opening: Boolean,
)

class ImportViewModel(
    private val ledger: Ledger,
    private val sync: Sync,
    private val imports: Import,
    private val outbox: Outbox,
    private val holder: NewDraftHolder,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val origin = MutableStateFlow<ImportOrigin?>(null)

    // Not saved: after the process died the file is asked for again.
    private val file = MutableStateFlow<ImportFile?>(null)
    private val opening = MutableStateFlow(false)

    private val mutablePage = MutableStateFlow<ImportPage>(ImportPage.Loading)
    val page: StateFlow<ImportPage> = mutablePage

    // Set once: the page is left.
    private val mutableDone = MutableStateFlow(false)
    val done: StateFlow<Boolean> = mutableDone

    fun show(origin: ImportOrigin) {
        val first = this.origin.value == null
        this.origin.value = origin
        if (!first) return
        sync.request()
        viewModelScope.launch { imports.state.collect(::remember) }
        viewModelScope.launch {
            val kept = combine(
                this@ImportViewModel.origin.filterNotNull(),
                file,
                saved.getStateFlow(STARTED, false),
                saved.getStateFlow<String?>(WORKSPACE, null),
                opening,
                ::Kept,
            )
            combine(kept, imports.state, sync.state, ledger.workspaceList(), outbox.refused(), ::pageOf)
                .collect { mutablePage.value = it }
        }
    }

    private val started get() = saved.get<Boolean>(STARTED) == true
    private val made get() = saved.get<String>(WORKSPACE)

    // Whether the import that runs or ran is this page's.
    private fun mine(
        state: ImportState,
        origin: ImportOrigin,
        started: Boolean,
        made: String?,
    ): Boolean {
        val into = state.workspace?.value
        val ours = started || holder.importing == origin
        return when {
            state == ImportState.Idle -> false
            origin is ImportOrigin.Existing -> into == origin.workspace.value
            made != null -> into == made || (into == null && ours)
            else -> ours
        }
    }

    private fun remember(state: ImportState) {
        val origin = origin.value ?: return
        if (!mine(state, origin, started, made)) return
        saved[STARTED] = true
        val gone = state is ImportState.Refused && state.refusal.code == "WORKSPACE_NOT_FOUND"
        if (gone) saved[WORKSPACE] = null else state.workspace?.let { saved[WORKSPACE] = it.value }
    }

    private fun pageOf(
        kept: Kept,
        state: ImportState,
        sync: SyncState,
        list: List<Workspace>?,
        refused: List<RefusedWrite>,
    ): ImportPage {
        val origin = kept.origin
        val existing = origin is ImportOrigin.Existing
        val mine = state.takeIf { mine(it, origin, kept.started, kept.made) }
        val target = mine?.workspace?.value ?: kept.made ?: (origin as? ImportOrigin.Existing)?.workspace?.value
        val workspace = list?.find { it.id.value == target }
        val name = (origin as? ImportOrigin.New)?.name ?: workspace?.name.orEmpty()
        // The phone's own block on a workspace reads here as what Core still says: new.
        val status = workspace?.status?.let {
            if (it == WorkspaceStatus.IMPORTING && workspace.firstWriteClosesImport) WorkspaceStatus.NEW else it
        }
        val over = status == WorkspaceStatus.ACTIVE || status == WorkspaceStatus.ARCHIVED
        if (kept.opening) {
            return ImportPage.Opening(name, sync.activity == SyncState.Activity.IDLE && sync.stopped != null)
        }

        fun choosing(problem: ImportProblem?) = ImportPage.Choosing(
            name,
            existing,
            kept.file?.name,
            kept.file?.size,
            problem,
            made = target?.takeIf { !existing }?.let(::WorkspaceId),
            offline = sync.stopped == Stopped.Offline,
        )
        fun choosing(trouble: ImportTrouble) = choosing(ImportProblem(trouble))

        val checking = ImportPage.Checking(name, sync.stopped == Stopped.SignInNeeded)
        return when (mine) {
            is ImportState.Running -> ImportPage.Running(name)

            is ImportState.Done -> ImportPage.Done(name, mine.accounts, mine.categories, mine.operations)

            is ImportState.Stopped -> when {
                mine.why == Interruption.UNKNOWN -> checking

                // What was said of a try does not outlive the workspace's being new.
                over -> ImportPage.Closed(name)

                mine.why == Interruption.OFFLINE -> choosing(ImportTrouble.CONNECTION)

                mine.why == Interruption.SIGN_IN_NEEDED -> choosing(ImportTrouble.SIGN_IN)

                else -> choosing(ImportTrouble.TOO_BIG)
            }

            is ImportState.Refused -> {
                val code = mine.refusal.code
                when {
                    code == "IMPORT_NOT_FINISHED" -> when {
                        over -> ImportPage.Done(name, null, null, null)
                        status == WorkspaceStatus.IMPORTING -> checking
                        else -> choosing(ImportTrouble.NOT_FINISHED)
                    }

                    code == "IMPORT_BUSY" ->
                        if (over) {
                            ImportPage.Closed(name)
                        } else {
                            // Another device's: asked again by pressing Import, once it is not seen running.
                            val running = status == WorkspaceStatus.IMPORTING
                            choosing(if (running) ImportTrouble.BUSY else ImportTrouble.BUSY_BEFORE)
                        }

                    code == "WORKSPACE_NOT_IMPORTABLE" ->
                        if (status == WorkspaceStatus.IMPORTING) choosing(ImportTrouble.BUSY) else ImportPage.Closed(name)

                    over -> ImportPage.Closed(name)

                    else -> choosing(problemOf(mine))
                }
            }

            ImportState.Idle, null -> {
                val other = state is ImportState.Running ||
                    (state is ImportState.Stopped && state.why == Interruption.UNKNOWN)
                val unsent = refused.any { it.workspace.id.value == target }
                when {
                    other && mine == null -> choosing(ImportTrouble.BUSY)

                    // Nothing runs here and one was started: the workspace says what became of it.
                    kept.started && target != null -> when (status) {
                        WorkspaceStatus.NEW -> choosing(ImportTrouble.INTERRUPTED)
                        WorkspaceStatus.ACTIVE, WorkspaceStatus.ARCHIVED -> ImportPage.Done(name, null, null, null)
                        WorkspaceStatus.IMPORTING, null -> checking
                    }

                    over -> ImportPage.Closed(name)

                    status == WorkspaceStatus.IMPORTING -> choosing(ImportTrouble.BUSY)

                    unsent -> choosing(ImportTrouble.REFUSED_WRITES)

                    // Not the phone's own block, which leaves this set.
                    workspace?.status == WorkspaceStatus.NEW && !workspace.firstWriteClosesImport ->
                        choosing(ImportTrouble.WRITES_WAITING)

                    kept.started -> choosing(ImportTrouble.INTERRUPTED)

                    else -> choosing(null as ImportProblem?)
                }
            }
        }
    }

    fun choose(picked: ImportFile) {
        // Not asked of the page: a rebuilt one may get the file before it has drawn itself.
        if (page.value is ImportPage.Running || page.value is ImportPage.Checking) return
        // A send not yet seen in Core stays watched until another is made.
        if (!unfinished()) forget()
        file.value = picked
    }

    private fun unfinished() = (imports.state.value as? ImportState.Refused)?.refusal?.code == "IMPORT_NOT_FINISHED"

    // The end of the last try is read: its words and its state go.
    private fun forget() {
        val origin = origin.value ?: return
        if (mine(imports.state.value, origin, started, made)) imports.dismiss()
        holder.importing = null
        saved[STARTED] = false
    }

    fun import() {
        val picked = file.value ?: return
        val origin = origin.value ?: return
        if ((page.value as? ImportPage.Choosing)?.ready != true) return
        val into = made
        forget()
        imports.dismiss()
        saved[STARTED] = true
        holder.importing = origin
        val target = when {
            into != null -> ImportTarget.Existing(WorkspaceId(into))
            origin is ImportOrigin.Existing -> ImportTarget.Existing(origin.workspace)
            else -> (origin as ImportOrigin.New).let { ImportTarget.New(it.name, it.currency) }
        }
        imports.start(target, picked)
    }

    // Waits for the sync to list it; the page can be closed meanwhile.
    fun open() {
        val id = made ?: (origin.value as? ImportOrigin.Existing)?.workspace?.value ?: return
        if (opening.value) return
        opening.value = true
        forget()
        val workspace = WorkspaceId(id)
        viewModelScope.launch {
            sync.request()
            ledger.workspaces().first { list -> list.any { it.id == workspace } }
            try {
                ledger.open(workspace)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The list has it: the page is left all the same.
            }
            mutableDone.value = true
        }
    }

    // The page is left for good. One still running or being checked is told of on the workspaces page.
    fun close() {
        val state = imports.state.value
        val running = state is ImportState.Running ||
            (state is ImportState.Stopped && state.why == Interruption.UNKNOWN) ||
            unfinished()
        if (!running) forget()
    }

    fun checkNetwork() = sync.request()

    private fun problemOf(state: ImportState.Refused): ImportProblem {
        val code = state.refusal.code
        val trouble = when (code) {
            "INVALID_DUMP", "IMPORT_FAILED" -> ImportTrouble.BAD_FILE

            "DUMP_TOO_LARGE", "UPLOAD_TOO_LARGE" -> ImportTrouble.TOO_BIG

            "FILE_UNREADABLE" -> ImportTrouble.UNREADABLE

            "IMPORT_NOT_FINISHED" -> ImportTrouble.NOT_FINISHED

            "IMPORT_NEVER_ARRIVED" -> ImportTrouble.NEVER_ARRIVED

            "WRITES_WAITING" -> ImportTrouble.WRITES_WAITING

            "WRITES_REFUSED" -> ImportTrouble.REFUSED_WRITES

            "TOKEN_RENEWED" -> ImportTrouble.RENEWED

            "FILE_EMPTY" -> ImportTrouble.EMPTY

            "WORKSPACE_NOT_FOUND" -> ImportTrouble.GONE

            "ACCESS_DENIED", "CORE_ACCESS_DENIED" -> ImportTrouble.DENIED

            "CORE_UNAVAILABLE", "REALM_UNREACHABLE", "EXCHANGE_MISCONFIGURED", "CORE_TOKEN_REJECTED", "CONTRACT_VIOLATION",
            -> ImportTrouble.UNAVAILABLE

            else -> ImportTrouble.OTHER
        }
        return ImportProblem(trouble, state.refusal.traceId ?: code)
    }
}

internal val ImportState.workspace: WorkspaceId?
    get() = when (this) {
        ImportState.Idle -> null
        is ImportState.Running -> workspace
        is ImportState.Done -> workspace
        is ImportState.Refused -> workspace
        is ImportState.Stopped -> workspace
    }
