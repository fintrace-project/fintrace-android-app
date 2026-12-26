package com.github.melancholic.fintrace.core.data

import org.koin.core.module.Module
import org.koin.dsl.module

internal expect val platformModule: Module

val dataModule: Module = module {
    includes(platformModule)
}
