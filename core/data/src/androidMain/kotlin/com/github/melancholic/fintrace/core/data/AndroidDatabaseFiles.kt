package com.github.melancholic.fintrace.core.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

internal class AndroidDatabaseFiles(
    private val context: Context,
) : DatabaseFiles {
    override fun open(userId: String): SqlDriver =
        AndroidSqliteDriver(databaseSchema, context, databaseFile(userId), callback = KeepDamaged())

    override fun delete(userId: String) {
        context.deleteDatabase(databaseFile(userId))
    }
}

private class KeepDamaged : AndroidSqliteDriver.Callback(databaseSchema) {
    // Android's own deletes the file, and the writes not yet sent with it.
    override fun onCorruption(db: SupportSQLiteDatabase) = Unit
}
