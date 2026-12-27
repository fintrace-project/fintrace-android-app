package com.github.melancholic.fintrace.core.data

import io.ktor.client.engine.okhttp.OkHttp
import org.koin.core.module.Module
import org.koin.dsl.module

// The application binds its Context.
internal actual val platformModule: Module = module {
    single { CoreEngine(OkHttp.create()) }
    single<BackgroundWork> { AndroidBackgroundWork(get(), get<DataScope>().scope) }
    single<DatabaseFiles> { AndroidDatabaseFiles(get()) }
}
