package com.github.melancholic.fintrace.core.domain

import kotlin.time.Instant

data class Account(
    val id: AccountId,
    val name: String,
    val currency: String,
    val icon: String?,
    val archived: Boolean,
    val balance: Balance,
    val touchedAt: Instant?,
    val pending: Boolean,
)

// "≈ 480 · 1 pending" is estimated with waiting = 1. Estimated with waiting = 0 is a figure the phone worked out
// itself: a write that landed and is not pulled yet, or a new day Core has not answered for.
data class Balance(
    val amount: Amount,
    val estimated: Boolean,
    val waiting: Int
)
