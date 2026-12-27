package com.github.melancholic.fintrace.composeapp

import com.github.melancholic.fintrace.core.auth.authModule
import com.github.melancholic.fintrace.core.data.LocalCopyHealth
import com.github.melancholic.fintrace.core.data.dataModule
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.feature.accounts.accountsModule
import com.github.melancholic.fintrace.feature.feed.feedModule
import com.github.melancholic.fintrace.feature.forms.formsModule
import com.github.melancholic.fintrace.feature.manage.manageModule
import com.github.melancholic.fintrace.feature.overview.overviewModule
import com.github.melancholic.fintrace.feature.settings.settingsModule
import com.github.melancholic.fintrace.feature.statistics.statisticsModule
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

private val appModule = module {
    single { AfterSwitch() }
    viewModel {
        StartViewModel(get(), openWorkspace = { get<Ledger>().openWorkspace() }, brokenCopy = get<LocalCopyHealth>().broken)
    }
    viewModelOf(::SyncRequests)
    viewModelOf(::ShellViewModel)
}

// `platform` binds what only the platform has: on Android the Context.
fun initKoin(platform: Module? = null) {
    startKoin {
        modules(
            appModule,
            dataModule,
            authModule,
            overviewModule,
            accountsModule,
            feedModule,
            formsModule,
            manageModule,
            statisticsModule,
            settingsModule,
        )
        platform?.let { modules(it) }
    }
}
