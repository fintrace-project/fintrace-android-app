package com.github.melancholic.fintrace.feature.manage

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.github.melancholic.fintrace.core.domain.IMPORT_MAX_BYTES
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FormNote
import com.github.melancholic.fintrace.core.ui.FormScaffold
import com.github.melancholic.fintrace.core.ui.FormTitle
import com.github.melancholic.fintrace.core.ui.LoadingState
import com.github.melancholic.fintrace.core.ui.NameError
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.SharedButtons
import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.import_accounts
import com.github.melancholic.fintrace.feature.manage.resources.import_bad_file
import com.github.melancholic.fintrace.feature.manage.resources.import_bad_file_existing
import com.github.melancholic.fintrace.feature.manage.resources.import_busy
import com.github.melancholic.fintrace.feature.manage.resources.import_busy_other
import com.github.melancholic.fintrace.feature.manage.resources.import_busy_text
import com.github.melancholic.fintrace.feature.manage.resources.import_categories
import com.github.melancholic.fintrace.feature.manage.resources.import_checking
import com.github.melancholic.fintrace.feature.manage.resources.import_checking_text
import com.github.melancholic.fintrace.feature.manage.resources.import_choose
import com.github.melancholic.fintrace.feature.manage.resources.import_choose_note
import com.github.melancholic.fintrace.feature.manage.resources.import_chosen_again
import com.github.melancholic.fintrace.feature.manage.resources.import_chosen_note
import com.github.melancholic.fintrace.feature.manage.resources.import_closed
import com.github.melancholic.fintrace.feature.manage.resources.import_closed_text
import com.github.melancholic.fintrace.feature.manage.resources.import_connection
import com.github.melancholic.fintrace.feature.manage.resources.import_denied
import com.github.melancholic.fintrace.feature.manage.resources.import_done
import com.github.melancholic.fintrace.feature.manage.resources.import_done_note
import com.github.melancholic.fintrace.feature.manage.resources.import_empty
import com.github.melancholic.fintrace.feature.manage.resources.import_gone
import com.github.melancholic.fintrace.feature.manage.resources.import_interrupted
import com.github.melancholic.fintrace.feature.manage.resources.import_interrupted_unknown
import com.github.melancholic.fintrace.feature.manage.resources.import_into
import com.github.melancholic.fintrace.feature.manage.resources.import_intro
import com.github.melancholic.fintrace.feature.manage.resources.import_never_arrived
import com.github.melancholic.fintrace.feature.manage.resources.import_no_picker
import com.github.melancholic.fintrace.feature.manage.resources.import_no_sign
import com.github.melancholic.fintrace.feature.manage.resources.import_no_sign_text
import com.github.melancholic.fintrace.feature.manage.resources.import_nothing
import com.github.melancholic.fintrace.feature.manage.resources.import_offline
import com.github.melancholic.fintrace.feature.manage.resources.import_open
import com.github.melancholic.fintrace.feature.manage.resources.import_operations
import com.github.melancholic.fintrace.feature.manage.resources.import_other
import com.github.melancholic.fintrace.feature.manage.resources.import_ready
import com.github.melancholic.fintrace.feature.manage.resources.import_refused_link
import com.github.melancholic.fintrace.feature.manage.resources.import_renewed
import com.github.melancholic.fintrace.feature.manage.resources.import_running
import com.github.melancholic.fintrace.feature.manage.resources.import_running_text
import com.github.melancholic.fintrace.feature.manage.resources.import_sign_in
import com.github.melancholic.fintrace.feature.manage.resources.import_sign_in_link
import com.github.melancholic.fintrace.feature.manage.resources.import_size_kb
import com.github.melancholic.fintrace.feature.manage.resources.import_size_mb
import com.github.melancholic.fintrace.feature.manage.resources.import_start
import com.github.melancholic.fintrace.feature.manage.resources.import_title
import com.github.melancholic.fintrace.feature.manage.resources.import_too_big
import com.github.melancholic.fintrace.feature.manage.resources.import_too_big_unknown
import com.github.melancholic.fintrace.feature.manage.resources.import_unavailable
import com.github.melancholic.fintrace.feature.manage.resources.import_unfinished
import com.github.melancholic.fintrace.feature.manage.resources.import_unreadable
import com.github.melancholic.fintrace.feature.manage.resources.import_writes_refused
import com.github.melancholic.fintrace.feature.manage.resources.import_writes_waiting
import com.github.melancholic.fintrace.feature.manage.resources.new_back
import com.github.melancholic.fintrace.feature.manage.resources.new_close
import com.github.melancholic.fintrace.feature.manage.resources.new_loading
import com.github.melancholic.fintrace.feature.manage.resources.new_opening
import com.github.melancholic.fintrace.feature.manage.resources.new_opening_later
import com.github.melancholic.fintrace.feature.manage.resources.new_title
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Duration.Companion.seconds

class ImportActions(
    val close: () -> Unit = {},
    val pick: (() -> Unit)? = {}, // null: this phone has no picker
    val start: () -> Unit = {},
    val back: (() -> Unit)? = null, // the wizard's step before this one
    val open: () -> Unit = {},
    val signIn: () -> Unit = {},
    val newWorkspace: (() -> Unit)? = null,
    val refused: () -> Unit = {},
)

// Into a workspace that is already there.
@Composable
fun ImportScreen(
    workspace: WorkspaceId,
    onClose: () -> Unit,
    onSignIn: () -> Unit,
    onNewWorkspace: () -> Unit,
    onRefused: () -> Unit,
) {
    ImportFlow(ImportOrigin.Existing(workspace), onClose, onSignIn, onRefused, newWorkspace = onNewWorkspace)
}

@Composable
internal fun ImportFlow(
    origin: ImportOrigin,
    onClose: () -> Unit,
    onSignIn: () -> Unit,
    onRefused: () -> Unit,
    back: (() -> Unit)? = null,
    newWorkspace: (() -> Unit)? = null,
) {
    val model = koinViewModel<ImportViewModel>()
    LaunchedEffect(model, origin) { model.show(origin) }
    val page by model.page.collectAsStateWithLifecycle()
    val done by model.done.collectAsStateWithLifecycle()
    LaunchedEffect(done) { if (done) onClose() }
    val pick = rememberFilePicker(model::choose)
    // Nothing tells the app that the network is back, or that another device's import ended.
    val choosing = page as? ImportPage.Choosing
    val asking = page is ImportPage.Checking || choosing?.offline == true || choosing?.problem?.trouble in AWAITED
    val lifecycle = LocalLifecycleOwner.current
    if (asking) {
        LaunchedEffect(model, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(5.seconds)
                    model.checkNetwork()
                }
            }
        }
    }
    ImportContent(
        page,
        ImportActions(
            close = {
                model.close()
                onClose()
            },
            pick = pick,
            start = model::import,
            back = back,
            open = model::open,
            signIn = onSignIn,
            refused = onRefused,
            newWorkspace = newWorkspace?.let {
                {
                    model.close()
                    it()
                }
            },
        ),
    )
}

// What the workspace's status may yet answer.
private val AWAITED = setOf(ImportTrouble.INTERRUPTED, ImportTrouble.NOT_FINISHED, ImportTrouble.BUSY, ImportTrouble.BUSY_BEFORE)

@Composable
fun ImportContent(page: ImportPage, actions: ImportActions) {
    val choosing = page as? ImportPage.Choosing
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None)) {
        val back = actions.back
        if (choosing != null && choosing.made == null && back != null) back() else actions.close()
    }
    when (page) {
        ImportPage.Loading -> Bare(actions) { LoadingState(stringResource(Res.string.new_loading), it) }

        is ImportPage.Choosing -> Choosing(page, actions)

        is ImportPage.Running -> Bare(actions) {
            LoadingState(stringResource(Res.string.import_running, page.name), it, stringResource(Res.string.import_running_text))
        }

        is ImportPage.Checking -> Bare(actions) { modifier ->
            Column(modifier) {
                if (page.signInNeeded) Link(Res.string.import_sign_in_link, actions.signIn)
                LoadingState(stringResource(Res.string.import_checking), text = stringResource(Res.string.import_checking_text))
            }
        }

        is ImportPage.Opening -> Bare(actions) {
            val title = stringResource(Res.string.new_opening, page.name)
            LoadingState(title, it, stringResource(Res.string.new_opening_later, page.name).takeIf { page.waiting })
        }

        is ImportPage.Done -> Done(page, actions)

        is ImportPage.Closed -> Closed(page, actions)
    }
}

@Composable
private fun Bare(actions: ImportActions, content: @Composable (Modifier) -> Unit) {
    PageScaffold("", actions = { CloseButton(actions.close) }) { insets -> content(Modifier.fillMaxSize().padding(insets)) }
}

@Composable
private fun CloseButton(onClose: () -> Unit) {
    IconButton(onClose) {
        Icon(painterResource(FintraceIcons.x), stringResource(Res.string.new_close))
    }
}

@Composable
private fun Choosing(page: ImportPage.Choosing, actions: ImportActions) {
    FormScaffold(
        actions.close,
        header = {
            if (page.existing) {
                FormTitle(stringResource(Res.string.import_title))
            } else {
                StepHeader(stringResource(Res.string.import_title), at = 2, of = 2)
            }
        },
        footer = { Footer(page, actions) },
    ) {
        page.problem?.let { Said(it, page) }
        if (page.problem?.trouble == ImportTrouble.SIGN_IN) Link(Res.string.import_sign_in_link, actions.signIn)
        if (page.problem?.trouble == ImportTrouble.REFUSED_WRITES) Link(Res.string.import_refused_link, actions.refused)
        if (page.existing) {
            Text(stringResource(Res.string.import_into, page.name), Modifier.padding(horizontal = 4.dp))
        }
        Text(
            stringResource(Res.string.import_intro),
            Modifier.padding(horizontal = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val pick = actions.pick
        if (pick == null) FormNote(stringResource(Res.string.import_no_picker)) else FileCard(page, pick)
        if (page.tooBig) {
            val size = page.fileSize?.takeIf { it > IMPORT_MAX_BYTES }
            NameError(
                if (size == null) {
                    stringResource(Res.string.import_too_big_unknown)
                } else {
                    stringResource(Res.string.import_too_big, sizeText(size))
                },
            )
        }
        if (page.offline) FormNote(stringResource(Res.string.import_offline))
    }
}

@Composable
private fun Footer(page: ImportPage.Choosing, actions: ImportActions) {
    val start: @Composable (Modifier) -> Unit = {
        ActionButton(stringResource(Res.string.import_start), actions.start, it, enabled = page.ready)
    }
    val back = actions.back
    if (page.made != null) {
        // "Open the workspace" does not fit beside Import: each has a line of its own.
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ActionButton(stringResource(Res.string.import_open), actions.open, Modifier.fillMaxWidth(), main = false)
            start(Modifier.fillMaxWidth())
        }
    } else {
        SharedButtons { share ->
            if (back != null) ActionButton(stringResource(Res.string.new_back), back, share(1f), main = false)
            start(share(1.6f))
        }
    }
}

@Composable
private fun FileCard(page: ImportPage.Choosing, onClick: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.error).takeIf { page.tooBig },
    ) {
        Row(
            Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 72.dp).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(FintraceIcons.fileUp), null, tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(page.fileName ?: stringResource(Res.string.import_choose), style = MaterialTheme.typography.labelLarge)
                Text(
                    when {
                        page.fileName == null -> stringResource(Res.string.import_choose_note)
                        page.fileSize == null -> stringResource(Res.string.import_chosen_again)
                        else -> stringResource(Res.string.import_chosen_note, sizeText(page.fileSize))
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(painterResource(FintraceIcons.chevronRight), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// Rounded up, so that a file just over the limit never reads as the limit itself.
@Composable
private fun sizeText(bytes: Long): String {
    val kilo = 1024L
    return if (bytes < kilo * kilo) {
        stringResource(Res.string.import_size_kb, ((bytes + kilo - 1) / kilo).toString())
    } else {
        val tenths = (bytes * 10 + kilo * kilo - 1) / (kilo * kilo)
        val text = if (tenths % 10 == 0L || tenths >= 1000) "${(tenths + 9) / 10}" else "${tenths / 10}.${tenths % 10}"
        stringResource(Res.string.import_size_mb, text)
    }
}

@Composable
private fun Said(problem: ImportProblem, page: ImportPage.Choosing) {
    val reference = problem.reference.orEmpty()
    val (title, text) = when (problem.trouble) {
        // Said under the file.
        ImportTrouble.TOO_BIG -> return

        ImportTrouble.BAD_FILE -> Res.string.import_nothing to stringResource(
            if (page.existing) Res.string.import_bad_file_existing else Res.string.import_bad_file,
            page.name,
        )

        ImportTrouble.UNREADABLE -> Res.string.import_nothing to stringResource(Res.string.import_unreadable)

        ImportTrouble.NOT_FINISHED ->
            Res.string.import_no_sign to stringResource(Res.string.import_no_sign_text)

        ImportTrouble.NEVER_ARRIVED -> Res.string.import_nothing to stringResource(Res.string.import_never_arrived)

        ImportTrouble.INTERRUPTED -> Res.string.import_unfinished to stringResource(
            if (page.existing || page.made != null) {
                Res.string.import_interrupted
            } else {
                Res.string.import_interrupted_unknown
            },
        )

        ImportTrouble.CONNECTION -> Res.string.import_nothing to stringResource(Res.string.import_connection)

        ImportTrouble.SIGN_IN -> Res.string.import_nothing to stringResource(Res.string.import_sign_in)

        ImportTrouble.WRITES_WAITING ->
            Res.string.import_nothing to stringResource(Res.string.import_writes_waiting, page.name)

        ImportTrouble.BUSY, ImportTrouble.BUSY_BEFORE ->
            Res.string.import_busy to
                stringResource(if (page.existing) Res.string.import_busy_text else Res.string.import_busy_other)

        ImportTrouble.REFUSED_WRITES ->
            Res.string.import_nothing to stringResource(Res.string.import_writes_refused, page.name)

        ImportTrouble.RENEWED -> Res.string.import_nothing to stringResource(Res.string.import_renewed)

        ImportTrouble.EMPTY -> Res.string.import_nothing to stringResource(Res.string.import_empty)

        ImportTrouble.UNAVAILABLE ->
            Res.string.import_nothing to stringResource(Res.string.import_unavailable, reference)

        ImportTrouble.DENIED -> Res.string.import_nothing to stringResource(Res.string.import_denied, reference)

        ImportTrouble.GONE -> Res.string.import_nothing to stringResource(Res.string.import_gone)

        ImportTrouble.OTHER -> Res.string.import_nothing to stringResource(Res.string.import_other, reference)
    }
    Surface(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(title),
                // No sign yet is not a failure.
                color = if (problem.trouble == ImportTrouble.NOT_FINISHED) Color.Unspecified else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(text)
        }
    }
}

@Composable
private fun Link(text: StringResource, onClick: () -> Unit) {
    Text(
        stringResource(text),
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
            .wrapContentHeight().padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.labelLarge,
        textDecoration = TextDecoration.Underline,
    )
}

@Composable
private fun Result(
    title: String,
    actions: ImportActions,
    button: String?,
    onButton: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    PageScaffold(title, actions = { CloseButton(actions.close) }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
            if (button != null) ActionButton(button, onButton, Modifier.fillMaxWidth().padding(16.dp))
        }
    }
}

@Composable
private fun Done(page: ImportPage.Done, actions: ImportActions) {
    Result(page.name, actions, stringResource(Res.string.import_open), actions.open) {
        // Read from the workspace's status alone, the app cannot say the history is this file's.
        val counted = page.accounts != null || page.operations != null
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
            Text(
                stringResource(if (counted) Res.string.import_done else Res.string.import_ready),
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        val counts = listOf(
            Res.string.import_accounts to page.accounts,
            Res.string.import_categories to page.categories,
            Res.string.import_operations to page.operations,
        ).mapNotNull { (label, count) -> count?.let { label to it } }
        if (counts.isNotEmpty()) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                Column {
                    counts.forEachIndexed { index, (label, count) ->
                        if (index > 0) HorizontalDivider()
                        Row(Modifier.semantics(mergeDescendants = true) {}.heightIn(min = 48.dp).padding(16.dp)) {
                            Text(stringResource(label), Modifier.weight(1f))
                            Text(grouped(count), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        FormNote(stringResource(Res.string.import_done_note))
    }
}

private fun grouped(count: Int) = count.toString().reversed().chunked(3).joinToString(",").reversed()

@Composable
private fun Closed(page: ImportPage.Closed, actions: ImportActions) {
    val create = actions.newWorkspace
    val button = create?.let { stringResource(Res.string.new_title) }
    Result(stringResource(Res.string.import_closed), actions, button, create ?: {}) {
        Text(stringResource(Res.string.import_closed_text, page.name))
    }
}
