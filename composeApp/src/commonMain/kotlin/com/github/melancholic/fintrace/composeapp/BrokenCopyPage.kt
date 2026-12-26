package com.github.melancholic.fintrace.composeapp

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.melancholic.fintrace.composeapp.resources.Res
import com.github.melancholic.fintrace.composeapp.resources.broken_retry
import com.github.melancholic.fintrace.composeapp.resources.broken_text
import com.github.melancholic.fintrace.composeapp.resources.broken_title
import com.github.melancholic.fintrace.composeapp.resources.page_settings
import com.github.melancholic.fintrace.core.data.LocalCopyHealth
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.EmptyState
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.PageScaffold
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
internal fun BrokenCopyPage(onSettings: () -> Unit) {
    val health = koinInject<LocalCopyHealth>()
    PageScaffold("") { insets ->
        EmptyState(
            FintraceIcons.cloudOff,
            stringResource(Res.string.broken_title),
            Modifier.padding(insets),
            stringResource(Res.string.broken_text),
        ) {
            ActionButton(stringResource(Res.string.broken_retry), health::retry, Modifier.fillMaxWidth())
            // Signing out, which deletes the copy, is there.
            ActionButton(stringResource(Res.string.page_settings), onSettings, Modifier.fillMaxWidth(), main = false)
        }
    }
}
