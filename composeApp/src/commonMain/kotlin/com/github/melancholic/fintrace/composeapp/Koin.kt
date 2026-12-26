package com.github.melancholic.fintrace.composeapp

import com.github.melancholic.fintrace.core.auth.authModule
import com.github.melancholic.fintrace.core.data.dataModule
import com.github.melancholic.fintrace.feature.accounts.accountsModule
import com.github.melancholic.fintrace.feature.feed.feedModule
import com.github.melancholic.fintrace.feature.forms.formsModule
import com.github.melancholic.fintrace.feature.manage.manageModule
import com.github.melancholic.fintrace.feature.overview.overviewModule
import com.github.melancholic.fintrace.feature.settings.settingsModule
import com.github.melancholic.fintrace.feature.statistics.statisticsModule
import org.koin.core.context.startKoin
import org.koin.core.module.Module

// `platform` binds what only the platform has: on Android the Context.
fun initKoin(platform: Module? = null) {
    startKoin {
        modules(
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
