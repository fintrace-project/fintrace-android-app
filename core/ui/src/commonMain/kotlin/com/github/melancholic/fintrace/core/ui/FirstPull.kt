package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.first_failed_text
import com.github.melancholic.fintrace.core.ui.resources.first_failed_title
import com.github.melancholic.fintrace.core.ui.resources.first_importing_text
import com.github.melancholic.fintrace.core.ui.resources.first_importing_title
import com.github.melancholic.fintrace.core.ui.resources.first_missing_title
import com.github.melancholic.fintrace.core.ui.resources.first_offline_text
import com.github.melancholic.fintrace.core.ui.resources.first_offline_title
import com.github.melancholic.fintrace.core.ui.resources.first_pull_text
import com.github.melancholic.fintrace.core.ui.resources.first_pull_title
import com.github.melancholic.fintrace.core.ui.resources.first_retry
import com.github.melancholic.fintrace.core.ui.resources.first_sign_in_text
import com.github.melancholic.fintrace.core.ui.resources.first_sign_in_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

// Why a workspace has nothing on the phone to show yet.
enum class FirstPull { PULLING, IMPORTING, CHECKING_IMPORT, OFFLINE, SIGN_IN_NEEDED, FAILED, NOT_FETCHED }

fun firstPull(status: WorkspaceStatus, sync: SyncState): FirstPull {
    val idle = sync.activity == SyncState.Activity.IDLE
    return when {
        // A pull passes an importing workspace by.
        status == WorkspaceStatus.IMPORTING -> if (idle) FirstPull.IMPORTING else FirstPull.CHECKING_IMPORT

        !idle -> FirstPull.PULLING

        sync.stopped == Stopped.Offline -> FirstPull.OFFLINE

        sync.stopped == Stopped.SignInNeeded -> FirstPull.SIGN_IN_NEEDED

        sync.stopped != null -> FirstPull.FAILED

        sync.lastPassAt == null -> FirstPull.PULLING

        else -> FirstPull.NOT_FETCHED
    }
}

@Composable
fun FirstPullPage(
    stage: FirstPull,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    @Composable
    fun stopped(title: StringResource, text: StringResource?) = EmptyState(
        if (stage == FirstPull.IMPORTING || stage == FirstPull.NOT_FETCHED) FintraceIcons.wallet else FintraceIcons.cloudOff,
        stringResource(title),
        modifier,
        text?.let { stringResource(it) },
    ) {
        ActionButton(stringResource(Res.string.first_retry), onRetry, Modifier.fillMaxWidth())
    }

    when (stage) {
        FirstPull.PULLING ->
            LoadingState(stringResource(Res.string.first_pull_title), modifier, stringResource(Res.string.first_pull_text))

        FirstPull.CHECKING_IMPORT ->
            LoadingState(stringResource(Res.string.first_importing_title), modifier, stringResource(Res.string.first_importing_text))

        FirstPull.IMPORTING -> stopped(Res.string.first_importing_title, Res.string.first_importing_text)

        FirstPull.OFFLINE -> stopped(Res.string.first_offline_title, Res.string.first_offline_text)

        FirstPull.SIGN_IN_NEEDED -> stopped(Res.string.first_sign_in_title, Res.string.first_sign_in_text)

        FirstPull.FAILED -> stopped(Res.string.first_failed_title, Res.string.first_failed_text)

        FirstPull.NOT_FETCHED -> stopped(Res.string.first_missing_title, null)
    }
}
