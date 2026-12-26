package com.github.melancholic.fintrace.core.auth

import android.content.Context
import android.content.pm.ApplicationInfo
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import org.koin.core.module.Module
import org.koin.dsl.module

// OkHttp would send a request again after a cut connection, and a refresh token works once.
internal fun authEngine(): HttpClientEngine = OkHttp.create { config { retryOnConnectionFailure(false) } }

// The application binds its Context.
internal actual val platformModule: Module = module {
    single { AuthEngine(authEngine()) }
    single { LocalHttp(get<Context>().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) }
    single<Vault> { KeystoreVault(get()) }
    single<Browser> { AppAuthBrowser(get()) }
}
