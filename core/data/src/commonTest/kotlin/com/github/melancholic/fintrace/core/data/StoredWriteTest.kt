package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.CategoryContent
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.InitialBalance
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Write
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

private val AT = OccurredAt.parse("2027-02-03T12:00:30+02:00")

private const val OPERATION_JSON = """"content":{"accountId":"a1","categoryId":"c1","kind":"EXPENSE",""" +
    """"amount":125000,"at":"2027-02-03T12:00:30+02:00","comment":null}"""

private const val TRANSFER_JSON = """"content":{"source":{"accountId":"a1","amount":1000000},""" +
    """"target":{"accountId":"a2","amount":1100000},"at":"2027-02-03T12:00:30+02:00","comment":"To Cash"}"""

private const val CATEGORY_JSON = """"content":{"parentId":"c0","name":"Groceries","icon":"icon.food.groceries"}"""

private val OPERATION =
    OperationContent(AccountId("a1"), CategoryId("c1"), Kind.EXPENSE, Amount(125_000), AT, comment = null)

private val TRANSFER = TransferContent(
    source = TransferContent.Leg(AccountId("a1"), Amount(1_000_000)),
    target = TransferContent.Leg(AccountId("a2"), Amount(1_100_000)),
    at = AT,
    comment = "To Cash",
)

private const val INCOME_JSON = """"content":{"accountId":"a1","categoryId":"c2","kind":"INCOME",""" +
    """"amount":20000000,"at":"2027-02-03T12:00:30+02:00","comment":"February"}"""

private val INCOME =
    OperationContent(AccountId("a1"), CategoryId("c2"), Kind.INCOME, Amount(20_000_000), AT, comment = "February")

private val CATEGORY = CategoryContent(CategoryId("c0"), "Groceries", "icon.food.groceries")

// Never edited: these are rows of queues already on phones. A new format adds a map of its own.
private val FORMAT_1: Map<String, Write> = mapOf(
    """{"type":"operation.create","id":"o1",$OPERATION_JSON}""" to Write.CreateOperation(OperationId("o1"), OPERATION),
    """{"type":"operation.create","id":"o2",$INCOME_JSON}""" to Write.CreateOperation(OperationId("o2"), INCOME),
    """{"type":"operation.revise","id":"o1",$OPERATION_JSON}""" to Write.ReviseOperation(OperationId("o1"), OPERATION),
    """{"type":"operation.cancel","id":"o1"}""" to Write.CancelOperation(OperationId("o1")),
    """{"type":"transfer.create","id":"t1",$TRANSFER_JSON}""" to Write.CreateTransfer(TransferId("t1"), TRANSFER),
    """{"type":"transfer.revise","id":"t1",$TRANSFER_JSON}""" to Write.ReviseTransfer(TransferId("t1"), TRANSFER),
    """{"type":"transfer.cancel","id":"t1"}""" to Write.CancelTransfer(TransferId("t1")),
    """{"type":"account.create","id":"a1","name":"Card","currency":"EUR","icon":"icon.finance.card",""" +
        """"initialBalance":{"value":-5000000,"at":"2027-02-03T12:00:30+02:00"}}""" to
        Write.CreateAccount(AccountId("a1"), "Card", "EUR", "icon.finance.card", InitialBalance(Amount(-5_000_000), AT)),
    """{"type":"account.create","id":"a2","name":"Cash","currency":"EUR","icon":null,"initialBalance":null}""" to
        Write.CreateAccount(AccountId("a2"), "Cash", "EUR", icon = null, initialBalance = null),
    """{"type":"account.revise","id":"a1","name":"Card","icon":null}""" to
        Write.ReviseAccount(AccountId("a1"), "Card", icon = null),
    """{"type":"account.archive","id":"a1"}""" to Write.ArchiveAccount(AccountId("a1")),
    """{"type":"account.restore","id":"a1"}""" to Write.RestoreAccount(AccountId("a1")),
    """{"type":"category.create","id":"c1","kind":"EXPENSE",$CATEGORY_JSON}""" to
        Write.CreateCategory(CategoryId("c1"), Kind.EXPENSE, CATEGORY),
    """{"type":"category.revise","id":"c1",$CATEGORY_JSON}""" to Write.ReviseCategory(CategoryId("c1"), CATEGORY),
    """{"type":"category.archive","id":"c1"}""" to Write.ArchiveCategory(CategoryId("c1")),
    """{"type":"category.restore","id":"c1"}""" to Write.RestoreCategory(CategoryId("c1")),
    """{"type":"balance.record","id":"b1","accountId":"a1","value":-125000,"at":"2027-02-03T12:00:30+02:00"}""" to
        Write.RecordBalance(AnchorId("b1"), AccountId("a1"), Amount(-125_000), AT),
    """{"type":"balance.delete","id":"b1","accountId":"a1"}""" to Write.DeleteBalance(AnchorId("b1"), AccountId("a1")),
)

class StoredWriteTest {
    @Test
    fun `every write is read from its stored form`() {
        FORMAT_1.forEach { (payload, write) -> assertEquals(write, readWrite(1, payload)) }
    }

    @Test
    fun `every write is stored in the present format`() {
        FORMAT_1.forEach { (payload, write) ->
            val json = QueueJson.parseToJsonElement(payload).jsonObject
            val type = json.getValue("type").jsonPrimitive.content
            val id = json.getValue("id").jsonPrimitive.content

            assertEquals(StoredWrite(type, id, WRITE_FORMAT, payload), write.stored())
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun `no write is without a fixture`() {
        val types = Write.serializer().descriptor.getElementDescriptor(1).elementNames.toSet()

        assertEquals(types, FORMAT_1.values.map { it.stored().type }.toSet())
    }

    @Test
    fun `an older format goes through each step in turn`() {
        val steps: Map<Int, (JsonObject) -> JsonObject> = mapOf(
            1 to { old -> JsonObject(old - "account" + ("id" to old.getValue("account"))) },
            2 to { old -> JsonObject(old + ("icon" to JsonPrimitive("icon.finance.card"))) },
        )
        val first = """{"type":"account.revise","account":"a1","name":"Card"}"""
        val second = """{"type":"account.revise","id":"a1","name":"Card"}"""
        val expected = Write.ReviseAccount(AccountId("a1"), "Card", "icon.finance.card")

        assertEquals(expected, readWrite(1, first, current = 3, steps = steps))
        assertEquals(expected, readWrite(2, second, current = 3, steps = steps))
    }

    @Test
    fun `whatever cannot be read fails in one way and quotes nothing`() {
        val broken: Map<Int, (JsonObject) -> JsonObject> = mapOf(
            1 to { old -> JsonObject(mapOf("id" to old.getValue("secret"))) },
        )
        val attempts: Map<String, () -> Write> = mapOf(
            "unknown type" to { readWrite(1, """{"type":"secret.create","id":"secret"}""") },
            "not JSON" to { readWrite(1, "secret") },
            "not an object" to { readWrite(1, """["secret"]""") },
            "cut short" to { readWrite(1, """{"type":"operation.cancel","id":"secret""") },
            "a field missing" to { readWrite(1, """{"type":"account.revise","id":"secret"}""") },
            "a field unknown" to { readWrite(1, """{"type":"operation.cancel","id":"o1","secret":1}""") },
            "bad date" to {
                readWrite(1, """{"type":"balance.record","id":"b1","accountId":"a1","value":1,"at":"secret"}""")
            },
            "impossible date" to {
                readWrite(1, """{"type":"balance.record","id":"b1","accountId":"a1","value":1,"at":"2027-02-31T10:00:00+02:00"}""")
            },
            "a later format" to { readWrite(WRITE_FORMAT + 1, """{"type":"operation.cancel","id":"secret"}""") },
            "no step" to { readWrite(1, """{"type":"operation.cancel","id":"secret"}""", current = 2, steps = emptyMap()) },
            "a step that fails" to { readWrite(1, """{"type":"operation.cancel"}""", current = 2, steps = broken) },
        )

        attempts.forEach { (case, read) ->
            val failure = assertFailsWith<UnreadableWrite>(case) { read() }
            assertFalse("secret" in failure.stackTraceToString(), case)
        }
    }
}
