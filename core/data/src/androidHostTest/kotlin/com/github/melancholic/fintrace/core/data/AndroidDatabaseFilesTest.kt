package com.github.melancholic.fintrace.core.data

import android.database.sqlite.SQLiteException
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AndroidDatabaseFilesTest {
    private val context = RuntimeEnvironment.getApplication()
    private val files = AndroidDatabaseFiles(context)
    private val file = context.getDatabasePath(databaseFile(USER))

    private fun <T> opened(use: LocalDatabase.() -> T): T {
        val driver = files.open(USER)
        return try {
            LocalDatabase(driver).use()
        } finally {
            driver.close()
        }
    }

    private fun damage(from: Int) {
        val bytes = file.readBytes()
        bytes.fill(0x5A, from)
        file.writeBytes(bytes)
    }

    @Test
    fun `a file is opened again with what it held`() {
        opened { workspace("w1") }

        assertEquals("w1", opened { workspaceQueries.listed().executeAsOne().id })
    }

    @Test
    fun `a file damaged from its first byte is refused and kept`() = assertKept(from = 0)

    @Test
    fun `a file damaged past its header is refused and kept`() = assertKept(from = 100)

    private fun assertKept(from: Int) {
        opened { workspace("w1") }
        damage(from)
        val damaged = file.readBytes()

        assertFailsWith<SQLiteException> { opened { workspaceQueries.listed().executeAsList() } }

        assertContentEquals(damaged, file.readBytes())
    }

    @Test
    fun `signing out deletes a damaged file`() {
        opened { workspace("w1") }
        damage(from = 0)

        files.delete(USER)

        assertFalse(file.exists())
        assertEquals(emptyList(), opened { workspaceQueries.listed().executeAsList() })
    }
}
