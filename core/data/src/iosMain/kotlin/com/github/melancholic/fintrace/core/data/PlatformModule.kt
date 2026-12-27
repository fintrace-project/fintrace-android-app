package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.DatabaseFileContext
import io.ktor.client.engine.darwin.Darwin
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual val platformModule: Module = module {
    single { CoreEngine(Darwin.create()) }
    // Sent when the app comes to the foreground.
    single<BackgroundWork> { BackgroundWork {} }
    single<DatabaseFiles> {
        object : DatabaseFiles {
            override fun open(userId: String) = NativeSqliteDriver(databaseSchema, databaseFile(userId))

            override fun delete(userId: String) = DatabaseFileContext.deleteDatabase(databaseFile(userId))
        }
    }
}
