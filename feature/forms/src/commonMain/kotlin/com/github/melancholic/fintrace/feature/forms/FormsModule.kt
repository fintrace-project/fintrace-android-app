package com.github.melancholic.fintrace.feature.forms

import com.github.melancholic.fintrace.core.domain.AccountId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

// Not bound as the bare type, which another module may want its own of.
private class FormsScope(
    val scope: CoroutineScope,
)

val formsModule: Module = module {
    // Not immediate: a write that closed the page inside the tap would hand a second tap to what is under it.
    single { FormsScope(CoroutineScope(SupervisorJob() + Dispatchers.Main)) }
    viewModel { params ->
        EntryViewModel(params.get(), get(), get(), get(), get(), get<FormsScope>().scope)
    }
    viewModel { params ->
        BalanceViewModel(AccountId(params.get()), get(), get(), get(), get(), get<FormsScope>().scope)
    }
    viewModel { params ->
        BookViewModel(params.get(), get(), get(), get(), get(), get<FormsScope>().scope)
    }
}
