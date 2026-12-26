package com.github.melancholic.fintrace.feature.accounts

import com.github.melancholic.fintrace.core.domain.AccountId
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val accountsModule: Module = module {
    viewModelOf(::AccountsViewModel)
    viewModel { params -> AccountViewModel(AccountId(params.get()), get(), get(), get()) }
}
