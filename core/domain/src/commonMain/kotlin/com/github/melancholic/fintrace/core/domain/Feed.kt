package com.github.melancholic.fintrace.core.domain

// What a row needs to name the thing without a second read.
data class AccountRef(
    val id: AccountId,
    val name: String,
    val currency: String,
    val icon: String?
)
data class CategoryRef(
    val id: CategoryId,
    val name: String,
    val icon: String?
)

sealed interface FeedItem {
    val at: OccurredAt
    val pending: Boolean
}

data class Operation(
    val id: OperationId,
    val account: AccountRef,
    val category: CategoryRef,
    val kind: Kind,
    val amount: Amount, // a magnitude, as on the wire; the sign is the kind's
    override val at: OccurredAt,
    val comment: String?,
    val planned: Boolean, // its day is after the phone's today
    override val pending: Boolean,
) : FeedItem

// In an account's feed the screen knows its side by comparing the leg's account with its own.
data class Transfer(
    val id: TransferId,
    val source: Leg,
    val target: Leg,
    val rate: String?, // Core's digits; null while pending
    override val at: OccurredAt,
    val comment: String?,
    val planned: Boolean,
    override val pending: Boolean,
) : FeedItem {
    data class Leg(
        val account: AccountRef,
        val amount: Amount
    )
}

data class RecordedBalance(
    val id: AnchorId,
    val account: AccountRef,
    val value: Amount, // signed
    val difference: Amount?, // Core's last answer, never estimated; its own row under this one
    override val at: OccurredAt,
    val deletable: Boolean, // the account's newest, and not a pending opening balance
    override val pending: Boolean,
) : FeedItem

data class FeedPage(
    val items: List<FeedItem>,
    val hasOlder: Boolean
)
