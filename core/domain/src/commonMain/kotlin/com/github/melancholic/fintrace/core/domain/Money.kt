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

// One of Core's shares and ratios, in whole ten-thousandths: 0.2150 is 2150, shown as 21.5%.
@JvmInline
value class Ratio(
    val tenThousandths: Long
) : Comparable<Ratio> {
    override fun compareTo(other: Ratio) = tenThousandths.compareTo(other.tenThousandths)
}
