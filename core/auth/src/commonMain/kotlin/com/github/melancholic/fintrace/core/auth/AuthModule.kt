package com.github.melancholic.fintrace.core.auth

import com.github.melancholic.fintrace.core.domain.Session
import org.koin.core.module.Module
import org.koin.dsl.module

val authModule: Module = module {
    single<Session> { NobodySignedIn() }
}
