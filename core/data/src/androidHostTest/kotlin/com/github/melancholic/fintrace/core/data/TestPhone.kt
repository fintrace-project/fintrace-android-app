package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.domain.User
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.nio.file.Files

internal const val USER = "u1"

// Files on disk, as on a phone: closing and opening again finds the rows.
internal class TestFiles : DatabaseFiles {
    private val directory = Files.createTempDirectory("fintrace").toFile()

    var broken = false

    fun file(userId: String) = File(directory, databaseFile(userId))

    override fun open(userId: String): SqlDriver {
        check(!broken) { "cannot open" }
        val new = !file(userId).exists()
        val driver = JdbcSqliteDriver("jdbc:sqlite:${file(userId).path}")
        if (new) databaseSchema.create(driver)
        return driver
    }

    override fun delete(userId: String) {
        file(userId).delete()
    }

    fun clear() {
        directory.deleteRecursively()
    }
}

internal fun signedIn(userId: String = USER, expired: Boolean = false) = SessionState.SignedIn(User(userId, "someone", null, null), expired)

internal class TestSession(
    initial: SessionState = signedIn()
) : Session {
    override val state = MutableStateFlow(initial)

    override suspend fun signIn() = SignInResult.DONE

    override suspend fun forget() {
        state.value = SessionState.SignedOut
    }
}
