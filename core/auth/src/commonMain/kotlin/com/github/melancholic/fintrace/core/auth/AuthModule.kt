package com.github.melancholic.fintrace.core.auth

import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.Session
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.dsl.binds
import org.koin.dsl.module

// Binds the Vault, the Browser, and the two below.
internal expect val platformModule: Module

// Not bound as the bare types, which another module may want its own of.
internal class AuthEngine(
    val engine: HttpClientEngine,
)

// Whether cleartext to the local stack is allowed: in a debug build alone.
internal class LocalHttp(
    val allowed: Boolean,
)

val authModule: Module = module {
    includes(platformModule)
    single {
        val engine = get<AuthEngine>().engine
        val localHttp = get<LocalHttp>().allowed
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        AuthSession(get(), Realm(engine, localHttp), get(), engine, scope, localHttp)
    } binds arrayOf(Session::class, AccessTokens::class, Connection::class)
}
