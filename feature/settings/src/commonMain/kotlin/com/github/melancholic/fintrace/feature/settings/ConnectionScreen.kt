package com.github.melancholic.fintrace.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.feature.settings.resources.Res
import com.github.melancholic.fintrace.feature.settings.resources.connection_access
import com.github.melancholic.fintrace.feature.settings.resources.connection_access_id
import com.github.melancholic.fintrace.feature.settings.resources.connection_access_secret
import com.github.melancholic.fintrace.feature.settings.resources.connection_bad_address
import com.github.melancholic.fintrace.feature.settings.resources.connection_bad_id
import com.github.melancholic.fintrace.feature.settings.resources.connection_bad_secret
import com.github.melancholic.fintrace.feature.settings.resources.connection_issuer
import com.github.melancholic.fintrace.feature.settings.resources.connection_not_saved
import com.github.melancholic.fintrace.feature.settings.resources.connection_save
import com.github.melancholic.fintrace.feature.settings.resources.connection_secret_stored
import com.github.melancholic.fintrace.feature.settings.resources.connection_server
import com.github.melancholic.fintrace.feature.settings.resources.connection_signed_in
import com.github.melancholic.fintrace.feature.settings.resources.connection_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun ConnectionScreen(onBack: () -> Unit) {
    val model = koinViewModel<ConnectionViewModel>()
    val form by model.form.collectAsStateWithLifecycle()
    LaunchedEffect(form.saved) { if (form.saved) onBack() }
    ConnectionContent(form, model::edit, model::save, onBack)
}

@Composable
fun ConnectionContent(
    form: ConnectionForm,
    onEdit: ((ConnectionForm) -> ConnectionForm) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    @Composable
    fun Field(
        label: StringResource,
        value: String,
        field: ConnectionField,
        fault: StringResource,
        set: ConnectionForm.(String) -> ConnectionForm,
        keyboard: KeyboardType,
        note: StringResource? = null,
    ) = OutlinedTextField(
        value = value,
        onValueChange = { typed -> onEdit { it.set(typed) } },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        isError = form.fault == field,
        supportingText = (fault.takeIf { form.fault == field } ?: note)?.let { { Text(stringResource(it)) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = keyboard,
        ),
        visualTransformation =
        if (keyboard == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
    )

    PageScaffold(stringResource(Res.string.connection_title), onBack = onBack) { insets ->
        PageColumn(insets) {
            Field(
                Res.string.connection_server,
                form.baseUrl,
                ConnectionField.BASE_URL,
                Res.string.connection_bad_address,
                { copy(baseUrl = it) },
                KeyboardType.Uri,
            )
            Field(
                Res.string.connection_issuer,
                form.issuer,
                ConnectionField.ISSUER,
                Res.string.connection_bad_address,
                { copy(issuer = it) },
                KeyboardType.Uri,
            )
            Text(
                stringResource(Res.string.connection_access),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Field(
                Res.string.connection_access_id,
                form.accessClientId,
                ConnectionField.ACCESS_ID,
                Res.string.connection_bad_id,
                { copy(accessClientId = it) },
                KeyboardType.Uri,
            )
            Field(
                Res.string.connection_access_secret,
                form.secret,
                ConnectionField.ACCESS_SECRET,
                Res.string.connection_bad_secret,
                { copy(secret = it) },
                KeyboardType.Password,
                note = Res.string.connection_secret_stored.takeIf { form.secretStored },
            )
            if (form.signedIn) {
                Text(stringResource(Res.string.connection_signed_in), style = MaterialTheme.typography.bodySmall)
            }
            if (form.notSaved) {
                Text(stringResource(Res.string.connection_not_saved), color = MaterialTheme.colorScheme.error)
            }
            ActionButton(stringResource(Res.string.connection_save), onSave, Modifier.fillMaxWidth())
        }
    }
}
