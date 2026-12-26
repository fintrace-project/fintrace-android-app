package com.github.melancholic.fintrace.feature.feed

import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val feedModule: Module = module {
    viewModelOf(::FeedViewModel)
}
