package com.github.melancholic.fintrace.feature.manage

import androidx.compose.runtime.Composable
import com.github.melancholic.fintrace.core.domain.ImportFile

// Opens the phone's own file picker; null where there is none yet.
@Composable
internal expect fun rememberFilePicker(onPicked: (ImportFile) -> Unit): (() -> Unit)?
