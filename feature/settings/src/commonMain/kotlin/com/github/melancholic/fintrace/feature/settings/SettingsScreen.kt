package com.github.melancholic.fintrace.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.englishPluralStringResource
import com.github.melancholic.fintrace.feature.settings.resources.Res
import com.github.melancholic.fintrace.feature.settings.resources.settings_cancel
import com.github.melancholic.fintrace.feature.settings.resources.settings_connection
import com.github.melancholic.fintrace.feature.settings.resources.settings_sign_out
import com.github.melancholic.fintrace.feature.settings.resources.settings_sign_out_failed
import com.github.melancholic.fintrace.feature.settings.resources.settings_signed_in
import com.github.melancholic.fintrace.feature.settings.resources.settings_signing_out
import com.github.melancholic.fintrace.feature.settings.resources.settings_title
import com.github.melancholic.fintrace.feature.settings.resources.settings_warning_text
import com.github.melancholic.fintrace.feature.settings.resources.settings_warning_title
import com.github.melancholic.fintrace.feature.settings.resources.settings_warning_unknown
import com.github.melancholic.fintrace.feature.settings.resources.settings_warning_unsent
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun SettingsScreen(onConnection: () -> Unit, onBack: () -> Unit) {
    val model = koinViewModel<SettingsViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    SettingsContent(state, onConnection, model::askSignOut, model::keep, model::signOut, onBack)
}

@Composable
fun SettingsContent(
    state: SettingsState,
    onConnection: () -> Unit,
    onAskSignOut: () -> Unit,
    onKeep: () -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit,
) {
    PageScaffold(stringResource(Res.string.settings_title), onBack = onBack) { insets ->
        PageColumn(insets) {
            state.user?.let { Text(stringResource(Res.string.settings_signed_in, it.name ?: it.username)) }
            ActionButton(stringResource(Res.string.settings_connection), onConnection, Modifier.fillMaxWidth(), main = false)
            if (state.failed) {
                Text(stringResource(Res.string.settings_sign_out_failed), color = MaterialTheme.colorScheme.error)
            }
            val label = if (state.signingOut) Res.string.settings_signing_out else Res.string.settings_sign_out
            ActionButton(stringResource(label), onAskSignOut, Modifier.fillMaxWidth(), main = false)
        }
    }
    state.warning?.let { warning ->
        val unsent = when (val count = warning.unsent) {
            null -> stringResource(Res.string.settings_warning_unknown)
            0 -> null
            else -> englishPluralStringResource(Res.plurals.settings_warning_unsent, count, count)
        }
        AlertDialog(
            onDismissRequest = onKeep,
            title = { Text(stringResource(Res.string.settings_warning_title)) },
            text = { Text(listOfNotNull(unsent, stringResource(Res.string.settings_warning_text)).joinToString(" ")) },
            confirmButton = { TextButton(onSignOut) { Text(stringResource(Res.string.settings_sign_out)) } },
            dismissButton = { TextButton(onKeep) { Text(stringResource(Res.string.settings_cancel)) } },
        )
    }
}
