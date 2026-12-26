package com.github.melancholic.fintrace.core.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

// Set when the local copy cannot be opened or read: a page then says so, where a view model would crash the app.
class LocalCopyHealth {
    private val failed = MutableStateFlow(false)
    val broken = failed.asStateFlow()

    internal fun fail() {
        failed.value = true
    }

    fun retry() {
        failed.value = false
    }
}
