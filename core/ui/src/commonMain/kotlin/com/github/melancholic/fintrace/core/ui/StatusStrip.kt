package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.status_another_user
import com.github.melancholic.fintrace.core.ui.resources.status_app_outdated
import com.github.melancholic.fintrace.core.ui.resources.status_clock_ahead
import com.github.melancholic.fintrace.core.ui.resources.status_core_outdated
import com.github.melancholic.fintrace.core.ui.resources.status_failed
import com.github.melancholic.fintrace.core.ui.resources.status_no_access
import com.github.melancholic.fintrace.core.ui.resources.status_offline
import com.github.melancholic.fintrace.core.ui.resources.status_refused
import com.github.melancholic.fintrace.core.ui.resources.status_sign_in
import com.github.melancholic.fintrace.core.ui.resources.status_syncing
import com.github.melancholic.fintrace.core.ui.resources.status_syncing_bar
import com.github.melancholic.fintrace.core.ui.resources.status_unavailable
import com.github.melancholic.fintrace.core.ui.resources.status_until
import com.github.melancholic.fintrace.core.ui.resources.status_waiting
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

// Where what the strip says is fixed.
enum class StatusTarget { SIGN_IN, CONNECTION, CLOCK, REFUSED }

// Nothing at all while there is nothing to say. [progress] is of a pull that has lasted long enough to be shown.
@Composable
fun StatusStrip(
    state: SyncState,
    onOpen: (StatusTarget) -> Unit,
    modifier: Modifier = Modifier,
    progress: SyncState.Progress? = null,
) {
    if (progress == null) {
        Line(state, onOpen, modifier)
        return
    }
    Column(modifier) {
        ProgressLine(progress)
        if (saysProgress(state)) Syncing(progress) else Line(state, onOpen)
    }
}

// What does not pass by itself keeps its words, and the way to where it is fixed, under the bar.
internal fun saysProgress(state: SyncState) = !isUrgent(state)

// A share of one would sit at nothing until the end: it would look stuck.
internal fun counted(progress: SyncState.Progress) = progress.of > 1

// Said once, by its name: the figure beside it is not announced as it changes.
@Composable
private fun ProgressLine(progress: SyncState.Progress) {
    val name = stringResource(Res.string.status_syncing_bar)
    val line = Modifier.fillMaxWidth().height(4.dp).semantics { contentDescription = name }
    val track = MaterialTheme.colorScheme.outlineVariant
    if (counted(progress)) {
        LinearProgressIndicator(
            progress = { progress.done.toFloat() / progress.of },
            modifier = line,
            trackColor = track,
            strokeCap = StrokeCap.Butt,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    } else {
        LinearProgressIndicator(line, trackColor = track, strokeCap = StrokeCap.Butt, gapSize = 0.dp)
    }
}

@Composable
private fun Syncing(progress: SyncState.Progress) {
    Box(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .heightIn(min = 32.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            if (counted(progress)) {
                pluralStringResource(Res.plurals.status_syncing, progress.of, progress.done, progress.of)
            } else {
                stringResource(Res.string.status_syncing_bar)
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Line(
    state: SyncState,
    onOpen: (StatusTarget) -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.stopped == null && state.refused == 0 && state.waiting == 0) return
    val target = targetOf(state)
    val urgent = isUrgent(state)
    val parts = listOfNotNull(
        state.stopped?.let { stringResource(textOf(it)) },
        state.refused.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.status_refused, it, it) },
        state.waiting.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.status_waiting, it, it) },
    )
    Box(
        modifier
            .fillMaxWidth()
            .background(if (urgent) FintraceTheme.colors.warningSoft else MaterialTheme.colorScheme.surfaceVariant)
            .then(if (target == null) Modifier else Modifier.clickable(role = Role.Button) { onOpen(target) })
            .heightIn(min = if (target == null) 32.dp else 48.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            parts.joinToString(" · "),
            color = if (urgent) FintraceTheme.colors.onWarningSoft else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun targetOf(state: SyncState): StatusTarget? = when (state.stopped) {
    Stopped.SignInNeeded, Stopped.AnotherUser -> StatusTarget.SIGN_IN
    is Stopped.NoAccess -> StatusTarget.CONNECTION
    is Stopped.ClockAhead -> StatusTarget.CLOCK
    else -> StatusTarget.REFUSED.takeIf { state.refused > 0 }
}

// What does not pass by itself.
internal fun isUrgent(state: SyncState): Boolean = state.refused > 0 ||
    when (state.stopped) {
        null, Stopped.Offline, is Stopped.Unavailable, is Stopped.Until -> false

        Stopped.SignInNeeded, Stopped.AnotherUser, Stopped.AppOutdated, Stopped.CoreOutdated,
        is Stopped.NoAccess, is Stopped.ClockAhead, Stopped.Failed,
        -> true
    }

// The words of the status line, for a page that says the same elsewhere.
@Composable
fun stoppedText(stopped: Stopped): String = stringResource(textOf(stopped))

private fun textOf(stopped: Stopped): StringResource = when (stopped) {
    Stopped.Offline -> Res.string.status_offline
    is Stopped.Unavailable -> Res.string.status_unavailable
    Stopped.SignInNeeded -> Res.string.status_sign_in
    is Stopped.NoAccess -> Res.string.status_no_access
    is Stopped.ClockAhead -> Res.string.status_clock_ahead
    is Stopped.Until -> Res.string.status_until
    Stopped.AnotherUser -> Res.string.status_another_user
    Stopped.AppOutdated -> Res.string.status_app_outdated
    Stopped.CoreOutdated -> Res.string.status_core_outdated
    Stopped.Failed -> Res.string.status_failed
}
