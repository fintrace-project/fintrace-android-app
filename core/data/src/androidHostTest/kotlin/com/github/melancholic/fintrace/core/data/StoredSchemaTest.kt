package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Write
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

private const val PAYLOAD =
    """{"type":"operation.cancel","id":"o1"}"""

// A phone's file of every version there was, as resources `schema-N.sql`. A new version adds its own; none is edited.
class StoredSchemaTest {
    private fun JdbcSqliteDriver.texts(sql: String): List<String> = executeQuery(null, sql, { cursor ->
        val found = mutableListOf<String>()
        while (cursor.next().value) found += cursor.getString(0).orEmpty()
        QueryResult.Value(found)
    }, 0).value

    private fun JdbcSqliteDriver.shape(): Map<String, List<String>> =
        texts("SELECT type || ' ' || name FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' ORDER BY 1").associateWith {
            val name = it.substringAfter(' ')
            texts("SELECT name || ' ' || type || ' ' || \"notnull\" || ' ' || pk FROM pragma_table_info('$name')").sorted()
        }

    @Test
    fun `every stored version becomes the current one with its queue whole`() {
        val current = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { databaseSchema.create(it) }
        (1..databaseSchema.version).forEach { version ->
            val old = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            val script = assertNotNull(javaClass.getResource("/schema-$version.sql"), "schema-$version.sql").readText()
            script.split(";").filter { it.isNotBlank() }.forEach { old.execute(null, it, 0) }
            old.execute(
                null,
                "INSERT INTO queued_write (workspace_id, type, entity_id, format, payload, made_at, state) VALUES ('w1', 'operation.cancel', 'o1', 1, '$PAYLOAD', 7, 'WAITING')",
                0
            )

            databaseSchema.migrate(old, version, databaseSchema.version)

            assertEquals(current.shape(), old.shape())
            val kept: Queued_write = LocalDatabase(old).queuedWriteQueries.applicable("w1").executeAsOne()
            assertEquals(Write.CancelOperation(OperationId("o1")), readWrite(kept.format.toInt(), kept.payload))
            assertEquals(7, kept.made_at)
            old.close()
        }
        current.close()
    }
}
