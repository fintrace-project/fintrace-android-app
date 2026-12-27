package com.github.melancholic.fintrace.core.auth

import android.content.Context
import android.content.pm.ApplicationInfo
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.ConnectionPool
import org.koin.core.module.Module
import org.koin.dsl.module
import java.util.concurrent.TimeUnit

// OkHttp would send a request again after a cut connection, and a refresh token works once. Without that second try a
// kept connection the server has closed would fail the request, so none is kept, nor shared with the sync's.
internal fun authEngine(): HttpClientEngine = OkHttp.create {
    config {
        retryOnConnectionFailure(false)
        connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
    }
}

// The application binds its Context.
internal actual val platformModule: Module = module {
    single { AuthEngine(authEngine()) }
    single { LocalHttp(get<Context>().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) }
    single<Vault> { KeystoreVault(get()) }
    single<Browser> { AppAuthBrowser(get()) }
}
