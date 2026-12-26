package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.db.SqlDriver
import com.github.melancholic.fintrace.core.data.db.LocalDatabase

internal val databaseSchema = LocalDatabase.Schema

// One file per user, named by Core's id for them.
internal fun databaseFile(userId: String) = "fintrace-$userId.db"

internal interface DatabaseFiles {
    // Creates the file when there is none, migrates an older one.
    fun open(userId: String): SqlDriver

    fun delete(userId: String)
}
