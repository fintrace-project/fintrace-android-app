package com.github.melancholic.fintrace.feature.accounts

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val accountsModule: Module = module {
    viewModelOf(::AccountsViewModel)
}
