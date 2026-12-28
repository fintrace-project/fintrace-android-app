package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.CreationState
import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.ImportState
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.NameProblem
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceCreation
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.nameProblem
import com.github.melancholic.fintrace.core.domain.newId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val SAVED = "wizard"

// A second tap of a double tap must not press the button the next step draws in its place.
private val DOUBLE_TAP = 300.milliseconds

// What the sync knows stood in the way, where Core's silence would be read as a lost answer.
private fun blockedBy(sync: SyncState): Stopped? =
    sync.stopped.takeIf { it == Stopped.SignInNeeded || it is Stopped.NoAccess || it is Stopped.Unavailable }

// The words the draft starts from, read by the screen.
class NewDefaults(
    val name: String,
    val numberedName: (Int) -> String,
    val expense: List<NewCategory>,
    val income: List<NewCategory>,
    val accounts: List<NewAccount>, // their currency is set here
)

// What outlives the page while a draft is on its way, so that a refusal brings it all back.
class NewDraftHolder {
    internal var sent: Wizard? = null
    internal var importing: ImportOrigin? = null
}

enum class EditorProblem { REQUIRED, TOO_LONG, CHARACTERS, DUPLICATE }

sealed interface NewWorkspaceState {
    data object Loading : NewWorkspaceState

    data class Editing(
        val content: NewContent,
        val step: NewStep,
        val editor: NewEditor?,
        val editorProblem: EditorProblem?,
        val nameProblem: NameProblem?,
        val refusal: Refusal?, // of the workspace itself
        val unknownOutcome: Boolean, // the workspace may have been made
        val blocked: Stopped?, // why nothing was answered, where the app knows
        val suggested: Boolean, // the name is still the one offered
        val offline: Boolean,
        val canCreateNow: Boolean, // there is a workspace already
        val edited: Boolean, // differs from what was suggested
        val depth: Int, // of the editor: 1 a top category's or an account's
        val history: Boolean = false,
    ) : NewWorkspaceState

    // The second page of a start from a history file.
    data class Import(
        val name: String,
        val currency: String,
    ) : NewWorkspaceState

    data class Sending(
        val name: String,
        val sent: Int,
        val total: Int,
    ) : NewWorkspaceState

    data class Failed(
        val name: String,
        val unsent: List<String>,
        val refusal: Refusal?,
        val blocked: Stopped? = null,
    ) : NewWorkspaceState

    // Made, and on its way to this phone. [waiting]: the sync stopped without it.
    data class Opening(
        val name: String,
        val waiting: Boolean,
    ) : NewWorkspaceState
}

class NewWorkspaceViewModel(
    private val ledger: Ledger,
    private val sync: Sync,
    private val creation: WorkspaceCreation,
    private val holder: NewDraftHolder,
    private val saved: SavedStateHandle,
    private val imports: Import,
    private val time: TimeSource = TimeSource.Monotonic,
) : ViewModel() {
    private val wizard = MutableStateFlow<Wizard?>(null)
    private val mutableState = MutableStateFlow<NewWorkspaceState>(NewWorkspaceState.Loading)
    val state: StateFlow<NewWorkspaceState> = mutableState

    // Set once: the page is left.
    private val mutableDone = MutableStateFlow(false)
    val done: StateFlow<Boolean> = mutableDone

    private val tried = MutableStateFlow(false)
    private var started = false
    private var arrived: TimeMark? = null

    fun start(defaults: NewDefaults) {
        if (started) return
        started = true
        viewModelScope.launch { fill(defaults) }
    }

    private suspend fun fill(defaults: NewDefaults) {
        val restored = restore()
        val now = creation.state.value
        // Ended while nobody watched: the workspace is in the list.
        if (now is CreationState.Done && restored?.sent != true) creation.dismiss()
        val inFlight = creation.state.value.let {
            it is CreationState.Sending || it is CreationState.Failed
        }
        if (imports.state.value is ImportState.Done && restored == null) {
            imports.dismiss()
            holder.importing = null
        }
        val importing = imports.state.value != ImportState.Idle
        var filled = restored
            ?: holder.sent?.takeIf { if (it.onImport) importing else inFlight }
            ?: suggested(defaults)
        // The process was killed during a send: nothing says what became of it, and it is not sent again unasked.
        if (restored?.sent == true && restored.opening == null && creation.state.value == CreationState.Idle) {
            filled = filled.withNewAccountKeys()
                .copy(sent = false, unknown = true, step = NewStep.NAME, editors = emptyList())
        }
        keep(filled)
        sync.request()
        viewModelScope.launch { creation.state.collect(::follow) }
        filled.opening?.let { open(WorkspaceId(it)) }
        combine(
            wizard.filterNotNull(),
            creation.state,
            sync.state,
            ledger.workspaces().map { it.isNotEmpty() },
            tried,
            ::stateOf,
        ).collect { mutableState.value = it }
    }

    // A draft another version saved, and this one cannot read, is started afresh.
    private fun restore(): Wizard? = try {
        saved.get<String>(SAVED)?.let { Json.decodeFromString<Wizard>(it) }
    } catch (_: SerializationException) {
        null
    }

    private suspend fun suggested(defaults: NewDefaults): Wizard {
        val known = ledger.workspaces().first()
        // Ids are time ordered: the largest is the latest made.
        val currency = known.maxByOrNull { it.id.value }?.defaultCurrency ?: "EUR"
        val taken = known.map { it.name.trim().lowercase() }.toSet()
        val name = sequenceOf(defaults.name).plus(generateSequence(2) { it + 1 }.map(defaults.numberedName))
            .first { it.lowercase() !in taken }
        val content = NewContent(
            name,
            currency,
            defaults.expense,
            defaults.income,
            defaults.accounts.map { it.copy(currency = currency) },
        )
        return Wizard(content, content)
    }

    private fun follow(state: CreationState) {
        val current = wizard.value ?: return
        when (state) {
            is CreationState.Done -> {
                if (current.opening != null) return
                holder.sent = null
                keep(current.copy(opening = state.workspace.value, sent = false))
                creation.dismiss()
                open(state.workspace)
            }

            is CreationState.Failed -> {
                // A rebuilt page finds the failure it has already acted on.
                if (!current.sent) return
                // A half made workspace stays sent: killed here, the draft must not pass for an unsent one.
                val made = state.workspace != null
                var next = current.copy(sent = made, unknown = !made && state.refusal == null)
                if (!made) next = next.copy(step = NewStep.NAME, editors = emptyList())
                if (next != current) keep(next)
            }

            else -> Unit
        }
    }

    private var opening = false

    // Waits for the sync to list it; the page can be closed meanwhile.
    private fun open(workspace: WorkspaceId) {
        if (opening) return
        opening = true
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

    private fun stateOf(
        wizard: Wizard,
        creation: CreationState,
        sync: SyncState,
        hasWorkspaces: Boolean,
        tried: Boolean,
    ): NewWorkspaceState {
        val name = wizard.content.name.trim()
        if (wizard.onImport) return NewWorkspaceState.Import(name, wizard.content.currency)
        if (wizard.opening != null) {
            return NewWorkspaceState.Opening(name, sync.activity == SyncState.Activity.IDLE && sync.stopped != null)
        }
        if (creation is CreationState.Done) return NewWorkspaceState.Opening(name, waiting = false)
        return when {
            creation is CreationState.Sending -> NewWorkspaceState.Sending(name, creation.sent, creation.total)

            creation is CreationState.Failed && creation.workspace != null ->
                NewWorkspaceState.Failed(
                    name,
                    creation.unsent,
                    creation.refusal,
                    blockedBy(sync).takeIf { creation.refusal == null },
                )

            else -> {
                val failed = creation as? CreationState.Failed
                val editor = wizard.editors.lastOrNull()
                NewWorkspaceState.Editing(
                    content = wizard.content,
                    step = wizard.step,
                    editor = editor,
                    editorProblem = editor?.let { problemOf(wizard, it) }
                        ?.takeIf { tried || it != EditorProblem.REQUIRED },
                    nameProblem = nameProblem(name)?.takeIf { tried || it != NameProblem.REQUIRED },
                    refusal = failed?.refusal,
                    unknownOutcome = wizard.unknown,
                    blocked = blockedBy(sync).takeIf { failed != null && failed.refusal == null },
                    suggested = wizard.content.name == wizard.start.name,
                    offline = sync.stopped == Stopped.Offline,
                    canCreateNow = hasWorkspaces,
                    edited = wizard.content != wizard.start,
                    depth = wizard.editors.size,
                    history = wizard.history,
                )
            }
        }
    }

    private fun problemOf(wizard: Wizard, editor: NewEditor): EditorProblem? {
        val name = editor.name.trim()
        return when (nameProblem(name)) {
            NameProblem.REQUIRED -> EditorProblem.REQUIRED

            NameProblem.TOO_LONG -> EditorProblem.TOO_LONG

            NameProblem.CHARACTERS -> EditorProblem.CHARACTERS

            null -> EditorProblem.DUPLICATE.takeIf {
                editor.step != NewStep.ACCOUNTS &&
                    siblings(wizard, editor).any { it.key != editor.key && it.name.trim().equals(name, ignoreCase = true) }
            }
        }
    }

    // Of the category being edited: those inside the one under it, or the branch's top level.
    private fun siblings(wizard: Wizard, editor: NewEditor): List<NewCategory> {
        val under = wizard.editors.getOrNull(wizard.editors.indexOfLast { it.key == editor.key } - 1)
        return under?.children ?: wizard.content.tree(editor.step)
    }

    private fun keep(next: Wizard) {
        saved[SAVED] = Json.encodeToString(next)
        wizard.value = next
    }

    private fun change(edit: (Wizard) -> Wizard) {
        keep(edit(wizard.value ?: return))
    }

    private fun content(edit: (NewContent) -> NewContent) = change { it.copy(content = edit(it.content)) }

    // A refusal of the workspace is said until what it was about is changed.
    private fun answered() {
        if (creation.state.value is CreationState.Failed) creation.dismiss()
    }

    fun name(text: String) {
        if (text == wizard.value?.content?.name) return
        answered()
        content { it.copy(name = text) }
    }

    fun currency(code: String) {
        answered()
        content { it.withCurrency(code) }
    }

    fun history(chosen: Boolean) = change { it.copy(history = chosen) }

    private fun nameAccepted(): Boolean {
        val fine = nameProblem(wizard.value?.content?.name.orEmpty().trim()) == null
        if (!fine) tried.value = true
        return fine
    }

    // [from]: the step whose button was tapped.
    fun next(from: NewStep) {
        val current = wizard.value ?: return
        if (current.step != from || justArrived()) return
        if (from == NewStep.NAME && !nameAccepted()) return
        when {
            from == NewStep.NAME && current.history -> toImport()
            from == NewStep.ACCOUNTS -> create()
            else -> go(NewStep.entries[from.ordinal + 1])
        }
    }

    private fun toImport() {
        answered()
        change { it.copy(onImport = true) }
        holder.sent = wizard.value
    }

    fun skip(from: NewStep) {
        val current = wizard.value ?: return
        if (current.step != from || justArrived()) return
        if (from == NewStep.ACCOUNTS) return send(skipping = from)
        content { it.copy(skipped = it.skipped + from) }
        go(NewStep.entries[from.ordinal + 1])
    }

    private fun justArrived() = arrived?.let { it.elapsedNow() < DOUBLE_TAP } == true

    // False on the first step: there is nothing before it.
    fun back(): Boolean {
        val current = wizard.value ?: return false
        if (current.editors.isNotEmpty()) {
            closeEditor()
            return true
        }
        if (current.onImport) {
            arrived = time.markNow()
            change { it.copy(onImport = false) }
            return true
        }
        if (current.step == NewStep.NAME) return false
        go(NewStep.entries[current.step.ordinal - 1])
        return true
    }

    // Arriving on a step takes its part back, should it have been skipped before.
    private fun go(step: NewStep) {
        tried.value = false
        arrived = time.markNow()
        change { it.copy(step = step, content = it.content.copy(skipped = it.content.skipped - step)) }
    }

    fun create() = send(skipping = null)

    private fun send(skipping: NewStep?) {
        val current = wizard.value ?: return
        if (sync.state.value.stopped == Stopped.Offline || !nameAccepted()) return
        answered()
        // A skip is remembered only for what is really sent, which never comes back to the step skipped.
        val content = current.content.copy(skipped = current.content.skipped + listOfNotNull(skipping))
        val sent = current.copy(content = content, sent = true)
        keep(sent)
        holder.sent = sent
        creation.create(content.toDraft())
        // A failure equal to the one before is not told to a collector a second time.
        viewModelScope.launch { follow(creation.state.first { it !is CreationState.Sending }) }
    }

    fun retry() = creation.retry()

    fun openFailed() {
        val workspace = (creation.state.value as? CreationState.Failed)?.workspace ?: return
        holder.sent = null
        change { it.copy(opening = workspace.value, sent = false) }
        creation.dismiss()
        open(workspace)
    }

    // The page is left for good.
    fun leave() {
        // Gone back from the import page and closed: its failure was read there.
        if (wizard.value?.onImport == false && holder.importing is ImportOrigin.New) imports.dismiss()
        val importKept = wizard.value?.onImport == true && imports.state.value != ImportState.Idle
        if (creation.state.value !is CreationState.Sending && !importKept) {
            holder.sent = null
            creation.dismiss()
        }
        mutableDone.value = true
    }

    fun checkNetwork() = sync.request()

    fun add(step: NewStep) {
        tried.value = false
        change { it.copy(editors = it.editors + NewEditor(step, newId(), adding = true, currency = it.content.currency)) }
    }

    fun edit(step: NewStep, key: String) {
        tried.value = false
        change { wizard ->
            val editor = if (step == NewStep.ACCOUNTS) {
                wizard.content.accounts.find { it.key == key }?.let {
                    NewEditor(step, key, false, it.name, it.icon, currency = it.currency, balance = it.balance)
                }
            } else {
                val from = wizard.editors.lastOrNull()?.children ?: wizard.content.tree(step)
                from.find { it.key == key }?.let { NewEditor(step, key, false, it.name, it.icon, it.children) }
            }
            if (editor == null) wizard else wizard.copy(editors = wizard.editors + editor)
        }
    }

    private fun editor(edit: (NewEditor) -> NewEditor) = change {
        val top = it.editors.lastOrNull() ?: return@change it
        it.copy(editors = it.editors.dropLast(1) + edit(top))
    }

    fun editorName(text: String) = editor { it.copy(name = text) }

    fun editorIcon(icon: String?) = editor { it.copy(icon = icon) }

    fun editorCurrency(code: String) = editor { it.copy(currency = code) }

    fun editorBalance(text: String) = editor { it.copy(balance = text) }

    fun closeEditor() {
        tried.value = false
        change { it.copy(editors = it.editors.dropLast(1)) }
    }

    fun saveEditor() {
        val current = wizard.value ?: return
        val editor = current.editors.lastOrNull() ?: return
        if (problemOf(current, editor) != null) {
            tried.value = true
            return
        }
        val name = editor.name.trim()
        val under = current.editors.dropLast(1)
        if (editor.step == NewStep.ACCOUNTS) {
            val old = current.content.accounts.find { it.key == editor.key }
            val account = NewAccount(editor.key, name, editor.icon, editor.currency, editor.balance, follows = false)
            // Saved as it was, a seeded account still follows.
            val next = if (old != null && account == old.copy(follows = false)) old else account
            keep(
                current.copy(
                    editors = under,
                    content = current.content.copy(accounts = current.content.accounts.replacedOrAdded(next) { it.key }),
                ),
            )
        } else {
            val category = NewCategory(editor.key, name, editor.icon, editor.children)
            keep(into(current.copy(editors = under), editor.step) { it.replacedOrAdded(category) { each -> each.key } })
        }
        tried.value = false
    }

    // Into the category being edited under this one, or the branch itself.
    private fun into(
        wizard: Wizard,
        step: NewStep,
        edit: (List<NewCategory>) -> List<NewCategory>,
    ): Wizard {
        val under = wizard.editors.lastOrNull()
        return if (under == null) {
            wizard.copy(content = wizard.content.withTree(step, edit(wizard.content.tree(step))))
        } else {
            wizard.copy(editors = wizard.editors.dropLast(1) + under.copy(children = edit(under.children)))
        }
    }

    // Nothing has been sent, so nothing is asked.
    fun remove(step: NewStep, key: String) = change { wizard ->
        if (step == NewStep.ACCOUNTS) {
            wizard.copy(content = wizard.content.copy(accounts = wizard.content.accounts.filterNot { it.key == key }))
        } else {
            into(wizard, step) { list -> list.filterNot { it.key == key } }
        }
    }

    fun removeEdited() {
        val editor = wizard.value?.editors?.lastOrNull() ?: return
        closeEditor()
        remove(editor.step, editor.key)
    }
}
