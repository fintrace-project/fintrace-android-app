package com.github.melancholic.fintrace.core.data

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import org.koin.core.module.Module
import org.koin.dsl.module

// The application binds its Context.
internal actual val platformModule: Module = module {
    single<DatabaseFiles> {
        val context = get<Context>()
        DatabaseFiles { userId -> AndroidSqliteDriver(databaseSchema, context, databaseFile(userId)) }
    }
}
