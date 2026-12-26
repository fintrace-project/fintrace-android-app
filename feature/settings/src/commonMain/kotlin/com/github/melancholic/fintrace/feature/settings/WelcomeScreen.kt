package com.github.melancholic.fintrace.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.feature.settings.resources.Res
import com.github.melancholic.fintrace.feature.settings.resources.settings_connection
import com.github.melancholic.fintrace.feature.settings.resources.welcome_again
import com.github.melancholic.fintrace.feature.settings.resources.welcome_offline
import com.github.melancholic.fintrace.feature.settings.resources.welcome_refused
import com.github.melancholic.fintrace.feature.settings.resources.welcome_sign_in
import com.github.melancholic.fintrace.feature.settings.resources.welcome_signing_in
import com.github.melancholic.fintrace.feature.settings.resources.welcome_text
import com.github.melancholic.fintrace.feature.settings.resources.welcome_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun WelcomeScreen(
    signInAtOnce: Boolean,
    onConnection: () -> Unit,
    onDone: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val model = koinViewModel<WelcomeViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (signInAtOnce && !asked) model.signIn()
        asked = true
    }
    LaunchedEffect(state.done) { if (state.done) onDone() }
    WelcomeContent(state, onSignIn = model::signIn, onConnection = onConnection, onBack = onBack)
}

@Composable
fun WelcomeContent(
    state: WelcomeState,
    onSignIn: () -> Unit,
    onConnection: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    PageScaffold(stringResource(Res.string.welcome_title), onBack = onBack) { insets ->
        PageColumn(insets) {
            Text(stringResource(if (state.again) Res.string.welcome_again else Res.string.welcome_text))
            state.failed?.let {
                val text = if (it == SignInResult.OFFLINE) Res.string.welcome_offline else Res.string.welcome_refused
                Text(stringResource(text), color = MaterialTheme.colorScheme.error)
            }
            ActionButton(
                stringResource(if (state.busy) Res.string.welcome_signing_in else Res.string.welcome_sign_in),
                onClick = { if (state.configured && !state.busy) onSignIn() },
                Modifier.fillMaxWidth().padding(top = SPACE),
                main = state.configured,
            )
            ActionButton(
                stringResource(Res.string.settings_connection),
                onConnection,
                Modifier.fillMaxWidth(),
                main = !state.configured,
            )
        }
    }
}
