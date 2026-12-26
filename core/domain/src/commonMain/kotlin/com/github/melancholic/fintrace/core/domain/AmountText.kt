package com.github.melancholic.fintrace.core.domain

private const val WHOLE_DIGITS = 12
private const val FRACTION_DIGITS = 4

private val TYPED = Regex("(-?)([0-9]*)(?:[.,]([0-9]{0,$FRACTION_DIGITS}))?")

// What a field holds while it is typed; `amount` is null until it is one. Digits and one separator, '.' or ',',
// at most 12 digits before it and 4 after; a leading minus only where `signed`.
data class AmountText(
    val text: String = "",
    val signed: Boolean = false
) {
    val amount: Amount?
        get() {
            val (sign, whole, fraction) = parts(text) ?: return null
            if (whole.isEmpty() && fraction.isEmpty()) return null
            return (sign + whole + fraction.padEnd(FRACTION_DIGITS, '0')).toLongOrNull()?.let(::Amount)
        }

    fun typed(next: String): AmountText {
        val whole = parts(next)?.whole ?: return this
        // An amount Core holds may be longer already, and must stay editable.
        val limit = maxOf(WHOLE_DIGITS, parts(text)?.whole?.length ?: 0)
        return if (whole.length <= limit) copy(text = next) else this
    }

    private fun parts(text: String): Parts? {
        val (sign, whole, fraction) = TYPED.matchEntire(text)?.destructured ?: return null
        return Parts(sign, whole, fraction).takeIf { signed || sign.isEmpty() }
    }

    private data class Parts(
        val sign: String,
        val whole: String,
        val fraction: String
    )

    companion object {
        fun of(amount: Amount, signed: Boolean = false): AmountText {
            require(signed || amount.tenThousandths >= 0) { "A negative amount in a field without a sign" }
            val digits = amount.tenThousandths.toString().removePrefix("-").padStart(FRACTION_DIGITS + 1, '0')
            val sign = if (amount.tenThousandths < 0) "-" else ""
            val fraction = digits.takeLast(FRACTION_DIGITS).trimEnd('0')
            val point = if (fraction.isEmpty()) "" else "."
            return AmountText(sign + digits.dropLast(FRACTION_DIGITS) + point + fraction, signed)
        }
    }
}
