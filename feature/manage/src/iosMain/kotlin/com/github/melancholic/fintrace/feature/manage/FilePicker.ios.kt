package com.github.melancholic.fintrace.feature.manage

import androidx.compose.runtime.Composable
import com.github.melancholic.fintrace.core.domain.ImportFile

@Composable
internal actual fun rememberFilePicker(onPicked: (ImportFile) -> Unit): (() -> Unit)? = null
