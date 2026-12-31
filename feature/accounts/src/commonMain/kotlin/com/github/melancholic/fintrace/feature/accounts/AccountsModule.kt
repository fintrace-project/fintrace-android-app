package com.github.melancholic.fintrace.feature.accounts

import com.github.melancholic.fintrace.core.domain.AccountId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

// Not bound as the bare type, which another module may want its own of.
internal class AccountsScope(
    val scope: CoroutineScope,
)

val accountsModule: Module = module {
    includes(accountFormModule)
    viewModelOf(::AccountsViewModel)
    // Outlives the page: leaving it must not drop a write. Not immediate: a write that closed the page inside the tap
    // would hand a second tap to what is under it.
    single { AccountsScope(CoroutineScope(SupervisorJob() + Dispatchers.Main)) }
    viewModel { params ->
        AccountViewModel(AccountId(params.get()), get(), get(), get(), get(), get(), get(), get<AccountsScope>().scope)
    }
}
