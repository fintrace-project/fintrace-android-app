package com.github.melancholic.fintrace.core.auth

import io.ktor.client.engine.darwin.Darwin
import org.koin.core.module.Module
import org.koin.dsl.module

// Signed out until the iOS sign-in is built (7.11): nothing is kept, and no browser opens.
internal actual val platformModule: Module = module {
    single { AuthEngine(Darwin.create()) }
    single { LocalHttp(false) }
    single<Vault> {
        object : Vault {
            override suspend fun read(name: String): String? = null

            override suspend fun write(name: String, value: String) = Unit

            override suspend fun delete(name: String) = Unit
        }
    }
    single<Browser> {
        object : Browser {
            override suspend fun authorize(ask: AuthorizationAsk) = BrowserAnswer.Refused
        }
    }
}
