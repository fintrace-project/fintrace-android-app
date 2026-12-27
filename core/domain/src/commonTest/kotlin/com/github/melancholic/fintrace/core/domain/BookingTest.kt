package com.github.melancholic.fintrace.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val CARD = AccountRef(AccountId("card"), "Card", "EUR", icon = null)
private val PREVIOUS = OccurredAt.parse("2027-01-28T09:00:00+02:00")
private val COUNTED = OccurredAt.parse("2027-02-01T21:00:00+02:00")

class BookingTest {
    private fun account(estimated: Boolean = false, archived: Boolean = false) =
        Account(CARD.id, CARD.name, CARD.currency, null, archived, Balance(Amount(0), estimated, 0), null, false)

    private fun balance(
        at: OccurredAt,
        difference: Long?,
        pending: Boolean = false
    ) = RecordedBalance(AnchorId(at.toString()), CARD, Amount(600_000), difference?.let(::Amount), at, false, pending)

    private val counted = balance(COUNTED, difference = -100_000)
    private val previous = balance(PREVIOUS, difference = null)

    private fun booking(
        account: Account = account(),
        of: RecordedBalance = counted,
        balances: List<RecordedBalance> = listOf(of, previous),
    ) = bookingOf(account, balances, of)

    @Test
    fun `a difference is booked one microsecond before its balance, with its offset`() {
        val open = Booking.Open(OccurredAt(COUNTED.epochMicros - 1, COUNTED.offset), Kind.EXPENSE, Amount(100_000))

        assertEquals(open, booking())
        assertEquals("2027-02-01T20:59:59.999999+02:00", open.at.toString())
        assertEquals(open.at, OccurredAt.parse(open.at.toString()))
    }

    @Test
    fun `money found is income`() {
        val found = booking(of = balance(COUNTED, difference = 100_000)) as Booking.Open

        assertEquals(Kind.INCOME, found.kind)
        assertEquals(Amount(100_000), found.amount)
    }

    @Test
    fun `nothing is booked without a difference Core answered`() {
        assertEquals(Booking.Never, booking(of = balance(COUNTED, difference = null)))
        assertEquals(Booking.Never, booking(of = balance(COUNTED, difference = 0)))
        assertEquals(Booking.Never, booking(of = balance(COUNTED, difference = 5, pending = true)))
        assertEquals(Booking.Never, booking(account = account(archived = true)))
    }

    @Test
    fun `nothing is booked where no moment lies between two balances`() {
        val close = balance(OccurredAt(PREVIOUS.epochMicros + 1, PREVIOUS.offset), difference = 5)

        assertEquals(Booking.Never, booking(of = close))
    }

    @Test
    fun `while Core has not answered for every write the difference may be stale`() {
        assertEquals(Booking.Stale, booking(account(estimated = true)))
    }

    private fun refused(account: AccountId, at: OccurredAt) = RefusedWrite(
        WriteId(1),
        Workspace(WorkspaceId("w"), "Home", WorkspaceStatus.ACTIVE, "EUR", null, false, true, false),
        Write.CreateOperation(
            OperationId("o"),
            OperationContent(account, CategoryId("c"), Kind.EXPENSE, Amount(100_000), at, comment = null),
        ),
        madeAt = Instant.fromEpochSeconds(0),
        Refusal("NOT_FOUND", emptySet(), traceId = null),
        waitsFor = null,
        waiting = 0,
    )

    @Test
    fun `an entry refused at the booking's instant on its account is not booked again`() {
        val at = OccurredAt(COUNTED.epochMicros - 1, COUNTED.offset)
        fun with(refused: RefusedWrite) = bookingOf(account(), listOf(counted, previous), counted, listOf(refused))

        assertEquals(Booking.Refused, with(refused(CARD.id, at)))
        assertEquals(booking(), with(refused(AccountId("other"), at)))
        assertEquals(booking(), with(refused(CARD.id, COUNTED)))
    }
}
