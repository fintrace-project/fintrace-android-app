package com.github.melancholic.fintrace.feature.accounts

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val accountFormModule: Module = module {
    viewModel { params ->
        AccountFormViewModel(params.values.firstOrNull() as String?, get(), get(), get(), get(), get<AccountsScope>().scope)
    }
}
