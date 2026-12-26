package com.github.melancholic.fintrace.core.data

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import io.ktor.client.engine.okhttp.OkHttp
import org.koin.core.module.Module
import org.koin.dsl.module

// The application binds its Context.
internal actual val platformModule: Module = module {
    single { CoreEngine(OkHttp.create()) }
    single<DatabaseFiles> {
        val context = get<Context>()
        object : DatabaseFiles {
            override fun open(userId: String) = AndroidSqliteDriver(databaseSchema, context, databaseFile(userId))

            override fun delete(userId: String) {
                context.deleteDatabase(databaseFile(userId))
            }
        }
    }
}
