package com.github.melancholic.fintrace.composeapp

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.accentOf
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun App() {
    val start by koinViewModel<StartViewModel>().start.collectAsStateWithLifecycle()
    val sync = koinViewModel<SyncRequests>()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { sync.foreground() }
    FintraceTheme(accent = start?.workspace?.let(::accentOf)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            start?.let {
                key(it) {
                    // View models live as long as this start, over a rotation too: after it nothing reads its workspace.
                    CompositionLocalProvider(LocalViewModelStoreOwner provides rememberViewModelStoreOwner()) { Shell(it) }
                }
            }
        }
    }
}
