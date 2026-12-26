package com.github.melancholic.fintrace.feature.overview

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val overviewModule: Module = module {
    viewModelOf(::OverviewViewModel)
}
