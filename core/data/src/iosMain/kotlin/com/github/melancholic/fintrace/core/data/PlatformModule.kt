package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.DatabaseFileContext
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual val platformModule: Module = module {
    single<DatabaseFiles> {
        object : DatabaseFiles {
            override fun open(userId: String) = NativeSqliteDriver(databaseSchema, databaseFile(userId))

            override fun delete(userId: String) = DatabaseFileContext.deleteDatabase(databaseFile(userId))
        }
    }
}
