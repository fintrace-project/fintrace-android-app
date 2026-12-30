package com.github.melancholic.fintrace.core.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

// Android reads a row through 2 MB by default, too small for the largest statistics answer kept.
private const val CURSOR_WINDOW_BYTES = 4L * 1024 * 1024

internal class AndroidDatabaseFiles(
    private val context: Context,
) : DatabaseFiles {
    override fun open(userId: String): SqlDriver = AndroidSqliteDriver(
        databaseSchema,
        context,
        databaseFile(userId),
        callback = KeepDamaged(),
        windowSizeBytes = CURSOR_WINDOW_BYTES,
    )

    override fun delete(userId: String) {
        context.deleteDatabase(databaseFile(userId))
    }
}

private class KeepDamaged : AndroidSqliteDriver.Callback(databaseSchema) {
    // Android's own deletes the file, and the writes not yet sent with it.
    override fun onCorruption(db: SupportSQLiteDatabase) = Unit
}
