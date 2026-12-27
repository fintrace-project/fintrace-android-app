package com.github.melancholic.fintrace.core.domain

import com.github.melancholic.fintrace.core.domain.RefusalReason.CategoryFix
import com.github.melancholic.fintrace.core.domain.RefusalReason.Field
import com.github.melancholic.fintrace.core.domain.RefusalReason.Thing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val AT = OccurredAt.parse("2027-02-03T10:00:00+02:00")

private fun account(id: String, archived: Boolean = false) =
    Account(AccountId(id), id.replaceFirstChar { it.uppercase() }, "EUR", null, archived, Balance(Amount(0), false, 0), null, false)

private fun category(
    id: String,
    parent: String? = "root",
    archived: Boolean = false
) = Category(
    CategoryId(id),
    parent?.let(::CategoryId),
    id.replaceFirstChar { it.uppercase() },
    Kind.EXPENSE,
    null,
    archived,
    null,
    null,
    false,
)

class RefusalReasonTest {
    private val accounts = listOf(account("card"), account("old", archived = true))
    private val categories = CategoryTree(
        listOf(
            category("root", parent = null),
            category("food"),
            category("subs", archived = true),
            category("inside", parent = "subs", archived = true),
        ),
    )

    private fun content(account: String = "card", category: String = "food") =
        OperationContent(AccountId(account), CategoryId(category), Kind.EXPENSE, Amount(10), AT, null)

    private fun create(account: String = "card", category: String = "food") =
        Write.CreateOperation(OperationId("o"), content(account, category))

    private fun revise() = Write.ReviseOperation(OperationId("o"), content())

    private fun transfer(source: String, target: String) = Write.CreateTransfer(
        TransferId("t"),
        TransferContent(
            TransferContent.Leg(AccountId(source), Amount(1)),
            TransferContent.Leg(AccountId(target), Amount(1)),
            AT,
            null,
        ),
    )

    private fun categoryWrite(id: String, parent: String) =
        Write.ReviseCategory(CategoryId(id), CategoryContent(CategoryId(parent), "Name", null))

    private fun reason(
        write: Write,
        code: String,
        vararg fields: String,
        thingThere: Boolean = true,
    ) = refusalReason(write, Refusal(code, fields.toSet(), "trace-7"), RefusedContext("Holiday", accounts, categories, thingThere))

    @Test
    fun `an archived account is named, and another may be picked for an entry alone`() {
        assertEquals(RefusalReason.AccountArchived("Old", canPick = true), reason(create("old"), "ACCOUNT_ARCHIVED"))
        assertEquals(
            RefusalReason.AccountArchived("Old", canPick = false),
            reason(Write.RecordBalance(AnchorId("b"), AccountId("old"), Amount(1), AT), "ACCOUNT_ARCHIVED"),
        )
    }

    @Test
    fun `of a transfer the side archived now is named, or neither`() {
        assertEquals(RefusalReason.AccountArchived("Old", true), reason(transfer("card", "old"), "ACCOUNT_ARCHIVED"))
        assertEquals(RefusalReason.AccountArchived("Old", true), reason(transfer("old", "card"), "ACCOUNT_ARCHIVED"))
        // Restored since.
        assertEquals(RefusalReason.AccountArchived(null, true), reason(transfer("card", "card"), "ACCOUNT_ARCHIVED"))
    }

    @Test
    fun `an archived category is named, with what can be done about it`() {
        assertEquals(RefusalReason.CategoryArchived("Subs", CategoryFix.PICK), reason(create(category = "subs"), "CATEGORY_ARCHIVED"))
        assertEquals(RefusalReason.CategoryArchived(null, CategoryFix.PICK), reason(create(), "CATEGORY_ARCHIVED"))
        assertEquals(
            RefusalReason.CategoryArchived("Subs", CategoryFix.RESTORE_IT),
            reason(categoryWrite("subs", "root"), "CATEGORY_ARCHIVED"),
        )
        assertEquals(RefusalReason.CategoryArchived("Subs", CategoryFix.PICK), reason(categoryWrite("food", "subs"), "CATEGORY_ARCHIVED"))
        assertEquals(
            RefusalReason.CategoryArchived("Subs", CategoryFix.RESTORE_ABOVE),
            reason(Write.RestoreCategory(CategoryId("inside")), "CATEGORY_ARCHIVED"),
        )
    }

    @Test
    fun `not found is the thing itself, or what it names`() {
        assertEquals(RefusalReason.Deleted(Thing.ENTRY), reason(revise(), "NOT_FOUND", thingThere = false))
        assertEquals(
            RefusalReason.Deleted(Thing.ACCOUNT),
            reason(Write.ReviseAccount(AccountId("gone"), "X", null), "NOT_FOUND", thingThere = false),
        )
        assertEquals(RefusalReason.Missing(Thing.ACCOUNT), reason(create(account = "gone"), "NOT_FOUND"))
        assertEquals(RefusalReason.Missing(Thing.CATEGORY), reason(create(category = "gone"), "NOT_FOUND"))
        assertEquals(RefusalReason.Missing(null), reason(create(), "NOT_FOUND"))
        // Still shown from the last pull, and not Core's any more.
        assertEquals(RefusalReason.Deleted(Thing.ENTRY), reason(revise(), "NOT_FOUND"))
    }

    @Test
    fun `an anchor's order is said for a new one and for a deleted one`() {
        val record = Write.RecordBalance(AnchorId("b"), AccountId("card"), Amount(1), AT)

        assertEquals(RefusalReason.NewerBalance, reason(record, "ANCHOR_ORDER"))
        assertEquals(RefusalReason.NotNewestBalance, reason(Write.DeleteBalance(AnchorId("b"), AccountId("card")), "ANCHOR_ORDER"))
    }

    @Test
    fun `the codes with one meaning`() {
        listOf("CATEGORY_KIND_MISMATCH", "CATEGORY_PARENT_REFUSED", "OPERATION_CATEGORY_REFUSED").forEach {
            assertEquals(RefusalReason.CategoryUnusable, reason(create(), it), it)
        }
        assertEquals(RefusalReason.SystemCategory, reason(categoryWrite("food", "root"), "SYSTEM_CATEGORY"))
        assertEquals(RefusalReason.TransferLeg, reason(revise(), "TRANSFER_VIA_OPERATIONS"))
        assertEquals(RefusalReason.ReadOnly("Holiday"), reason(create(), "WORKSPACE_READ_ONLY"))
    }

    @Test
    fun `a validation error is said by its field`() {
        mapOf(
            "name" to Field.NAME,
            "amount" to Field.AMOUNT,
            "source.amount" to Field.AMOUNT,
            "initialBalance" to Field.AMOUNT,
            "occurredAt" to Field.DATE,
            "initialBalanceAt" to Field.DATE,
            "icon" to Field.ICON,
            "currency" to Field.CURRENCY,
            "target.accountId" to Field.ACCOUNT,
        ).forEach { (field, expected) ->
            assertEquals(RefusalReason.WrongField(expected), reason(create(), "VALIDATION_FAILED", field), field)
        }
        assertEquals(RefusalReason.CategoryUnusable, reason(create(), "VALIDATION_FAILED", "parentId"))
        assertEquals(RefusalReason.Unknown("trace-7"), reason(create(), "VALIDATION_FAILED", "timeZone"))
    }

    @Test
    fun `anything else keeps only the reference`() {
        listOf("INTERNAL", "MALFORMED_REQUEST", "VERSION_CONFLICT", "A_LATER_CODE", "").forEach {
            assertEquals(RefusalReason.Unknown("trace-7"), reason(create(), it), it)
        }
    }

    @Test
    fun `sending again is offered only where it can help`() {
        assertTrue(reason(create("old"), "ACCOUNT_ARCHIVED").resendHelps)
        assertTrue(reason(create(), "NOT_FOUND").resendHelps)
        assertTrue(reason(create(), "INTERNAL").resendHelps)
        assertFalse(reason(revise(), "NOT_FOUND", thingThere = false).resendHelps)
        assertFalse(reason(create(account = "gone"), "NOT_FOUND").resendHelps)
        assertFalse(reason(create(), "CATEGORY_KIND_MISMATCH").resendHelps)
        assertFalse(reason(revise(), "TRANSFER_VIA_OPERATIONS").resendHelps)
        assertFalse(reason(create(), "SYSTEM_CATEGORY").resendHelps)
    }

    // Core lets an entry stay on what it is on already, so that side is not the cause.
    @Test
    fun `an entry's own account and category are not named for a change of it`() {
        val card = AccountRef(AccountId("card"), "Card", "EUR", null)
        val old = AccountRef(AccountId("old"), "Old", "EUR", null)
        fun leg(of: AccountRef) = Transfer.Leg(of, Amount(1))
        val transfer = Transfer(TransferId("t"), leg(old), leg(card), null, AT, null, false, false)
        val change = Write.ReviseTransfer(
            transfer.id,
            TransferContent(
                TransferContent.Leg(AccountId("old"), Amount(1)),
                TransferContent.Leg(AccountId("shut"), Amount(1)),
                AT,
                null,
            ),
        )
        val both = accounts + account("shut", archived = true)

        assertEquals(
            RefusalReason.AccountArchived("Shut", true),
            refusalReason(change, Refusal("ACCOUNT_ARCHIVED", emptySet(), null), RefusedContext("H", both, categories, true, transfer)),
        )

        val entry = Operation(
            OperationId("o"),
            old,
            CategoryRef(CategoryId("subs"), "Subs", null),
            Kind.EXPENSE,
            Amount(10),
            AT,
            null,
            false,
            false,
        )
        val revise = Write.ReviseOperation(entry.id, content(account = "old", category = "subs"))
        val context = RefusedContext("H", accounts, categories, true, entry)

        assertEquals(
            RefusalReason.AccountArchived(null, true),
            refusalReason(revise, Refusal("ACCOUNT_ARCHIVED", emptySet(), null), context),
        )
        assertEquals(
            RefusalReason.CategoryArchived(null, CategoryFix.PICK),
            refusalReason(revise, Refusal("CATEGORY_ARCHIVED", emptySet(), null), context),
        )
    }
}
