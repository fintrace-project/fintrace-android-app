package com.github.melancholic.fintrace.core.domain

import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline

// Whole ten-thousandths, as Core's numeric(19,4). No plus or minus on purpose: the app adds no money up.
@JvmInline
@Serializable
value class Amount(
    val tenThousandths: Long
) : Comparable<Amount> {
    override fun compareTo(other: Amount) = tenThousandths.compareTo(other.tenThousandths)
}

data class Money(
    val amount: Amount,
    val currency: String
)
