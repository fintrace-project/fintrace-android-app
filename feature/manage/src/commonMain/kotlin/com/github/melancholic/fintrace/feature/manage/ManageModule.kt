package com.github.melancholic.fintrace.feature.manage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

// Not bound as the bare type, which another module may want its own of.
private class ManageScope(
    val scope: CoroutineScope,
)

val manageModule: Module = module {
    single { SyncProgress(get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    viewModelOf(::WorkspacesViewModel)
    single { NewDraftHolder() }
    viewModel { NewWorkspaceViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { ImportViewModel(get(), get(), get(), get(), get(), get()) }
    // Not immediate: a write that closed the page inside the tap would hand a second tap to what is under it.
    single { ManageScope(CoroutineScope(SupervisorJob() + Dispatchers.Main)) }
    viewModel { RefusedViewModel(get(), get(), get(), get<ManageScope>().scope) }
    viewModel { CategoriesViewModel(get(), get(), get(), get(), get<ManageScope>().scope) }
    viewModel { params -> CategoryFormViewModel(params.get(), get(), get(), get(), get<ManageScope>().scope) }
}
