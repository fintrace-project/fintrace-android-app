package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual val platformModule: Module = module {
    single<DatabaseFiles> { DatabaseFiles { userId -> NativeSqliteDriver(databaseSchema, databaseFile(userId)) } }
}
