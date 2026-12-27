package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.AmountText
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.amount_change_sign
import org.jetbrains.compose.resources.stringResource

/**
 * A large typed figure. It holds what is typed from when it appears on, [onTyped] hearing of each change;
 * only what [AmountText] takes can be typed. Either separator is read, and the phone's own is shown.
 */
@Composable
fun AmountField(
    text: String,
    onTyped: (String) -> Unit,
    currency: String,
    label: String,
    modifier: Modifier = Modifier,
    sign: String = "",
    caption: String? = null,
    autoFocus: Boolean = false,
    signed: Boolean = false,
) {
    val field = rememberTextFieldState(text)
    val separator = remember { decimalSeparator() }
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { focus.requestFocus() }
    val style = MaterialTheme.typography.displayLarge.copy(color = MaterialTheme.colorScheme.onSurface)
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            caption?.let { Text(it, color = soft, style = MaterialTheme.typography.bodySmall) }
            Row(
                Modifier.heightIn(min = 56.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sign.isNotEmpty()) Text(sign, style = style)
                // A decimal keyboard has no minus on every phone.
                if (signed) {
                    val change = stringResource(Res.string.amount_change_sign)
                    TextButton(
                        onClick = {
                            field.edit { if (asCharSequence().startsWith('-')) delete(0, 1) else insert(0, "-") }
                            onTyped(field.text.toString())
                        },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = change },
                    ) {
                        Text("±", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.headlineSmall)
                    }
                }
                BasicTextField(
                    field,
                    Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = label },
                    textStyle = style,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (signed) KeyboardType.DecimalSigned else KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    inputTransformation = InputTransformation {
                        val before = originalText.toString()
                        val next = asCharSequence().toString()
                        if (next != before) {
                            if (AmountText(before, signed).typed(next).text == next) onTyped(next) else revertAllChanges()
                        }
                    },
                    outputTransformation = OutputTransformation {
                        val at = asCharSequence().indexOfAny(charArrayOf('.', ','))
                        if (at >= 0) replace(at, at + 1, separator.toString())
                    },
                    decorator = { inner ->
                        Box {
                            if (field.text.isEmpty()) Text("0${separator}00", style = style, color = soft, maxLines = 1)
                            inner()
                        }
                    },
                )
                if (currency.isNotEmpty()) Text(currencySymbol(currency), color = soft, style = MaterialTheme.typography.headlineSmall)
            }
        }
    }
}
