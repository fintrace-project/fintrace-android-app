package com.github.melancholic.fintrace.feature.accounts

import com.github.melancholic.fintrace.core.domain.WriteId
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val accountFormModule: Module = module {
    viewModel { params ->
        val (account, refused) = params.values.map { (it as String).ifEmpty { null } }
        val correcting = refused?.let { WriteId(it.toLong()) }
        AccountFormViewModel(account, get(), get(), get(), get(), get<AccountsScope>().scope, correcting)
    }
}
