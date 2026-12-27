package com.github.melancholic.fintrace.feature.manage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val manageModule: Module = module {
    single { SyncProgress(get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    viewModelOf(::WorkspacesViewModel)
}
