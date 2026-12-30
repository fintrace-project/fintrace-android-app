package com.github.melancholic.fintrace.feature.statistics

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val statisticsModule: Module = module {
    viewModelOf(::StatisticsPickViewModel)
    viewModelOf(::StatisticsViewModel)
    viewModelOf(::CategoryStatisticsViewModel)
    viewModelOf(::MonthStatisticsViewModel)
    viewModelOf(::AccountStatisticsViewModel)
    viewModelOf(::HabitsViewModel)
}
