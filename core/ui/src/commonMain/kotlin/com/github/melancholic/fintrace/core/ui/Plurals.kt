package com.github.melancholic.fintrace.core.ui

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.pluralStringResource

// The resources choose a form by the phone's language: 21 is "one" in Russian. No language calls 4 one, and a form
// that English does not write falls back to "other".
@Composable
fun englishPluralStringResource(
    resource: PluralStringResource,
    count: Int,
    vararg formatArgs: Any
): String = pluralStringResource(resource, if (count == 1) 1 else 4, *formatArgs)
