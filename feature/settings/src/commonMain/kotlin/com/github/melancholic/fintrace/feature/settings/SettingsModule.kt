package com.github.melancholic.fintrace.feature.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val settingsModule: Module = module {
    // One, with a scope of its own: it outlives the page that asked.
    single { SignOut(get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    viewModelOf(::WelcomeViewModel)
    viewModelOf(::ConnectionViewModel)
    viewModel { SettingsViewModel(get(), get(), get()) }
}
