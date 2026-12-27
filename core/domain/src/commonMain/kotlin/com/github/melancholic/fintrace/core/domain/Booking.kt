package com.github.melancholic.fintrace.core.domain

import kotlin.math.abs

// Whether the difference of a recorded balance may be booked as an operation (design record §4.6).
sealed interface Booking {
    data class Open(
        val at: OccurredAt,
        val kind: Kind,
        // A magnitude.
        val amount: Amount
    ) : Booking

    // Core's difference may no longer hold.
    data object Stale : Booking

    // Booked already, and refused: it is settled among the refused changes.
    data object Refused : Booking

    data object Never : Booking
}

// [balances] are the account's, newest first.
fun bookingOf(
    account: Account,
    balances: List<RecordedBalance>,
    balance: RecordedBalance,
    refused: List<RefusedWrite> = emptyList(),
): Booking {
    val difference = balance.difference?.tenThousandths ?: return Booking.Never
    if (difference == 0L || balance.pending || account.archived) return Booking.Never
    val previous = balances.getOrNull(balances.indexOfFirst { it.id == balance.id } + 1)
    // Never at the balance's own instant: it would count neither before it nor after it.
    val at = OccurredAt(balance.at.epochMicros - 1, balance.at.offset)
    if (previous != null && at.epochMicros <= previous.at.epochMicros) return Booking.Never

    val booked = refused.any {
        val write = it.write as? Write.CreateOperation
        write?.content?.accountId == account.id && write.content.at.epochMicros == at.epochMicros
    }
    if (booked) return Booking.Refused

    // Set by any write Core has not answered for, sent or not, wherever it lies.
    if (account.balance.estimated) return Booking.Stale
    return Booking.Open(at, if (difference < 0) Kind.EXPENSE else Kind.INCOME, Amount(abs(difference)))
}
