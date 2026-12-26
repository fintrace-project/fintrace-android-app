package com.github.melancholic.fintrace.core.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.jsonPrimitive
import kotlin.jvm.JvmInline

private val JSON_NUMBER = Regex("""(-?)(0|[1-9][0-9]*)(?:\.([0-9]+))?(?:[eE]([+-]?[0-9]+))?""")

private const val AMOUNT_SCALE = 4
private const val LONG_DIGITS = 19

// A `number` of the API as the digits it came in: amounts, rates and shares alike, never through a binary float.
// Equality is of the digits, so 1.5 differs from 1.50.
@JvmInline
@Serializable(with = DecimalSerializer::class)
value class Decimal(
    private val literal: String,
) {
    init {
        // No value in any of these messages: they end up in logs.
        require(JSON_NUMBER.matches(literal)) { "Not a JSON number" }
    }

    fun toTenThousandths(): Long {
        val (sign, whole, fraction, exponent) = JSON_NUMBER.matchEntire(literal)!!.destructured
        val digits = (whole + fraction).trimStart('0')
        if (digits.isEmpty()) return 0
        val significant = digits.trimEnd('0')
        val power = exponent.ifEmpty { "0" }.toIntOrNull() ?: outOfRange()
        // In Long: an exponent near Int's edges must not wrap the sum.
        val zeros = power.toLong() + AMOUNT_SCALE - fraction.length + (digits.length - significant.length)
        if (zeros < 0 || significant.length + zeros > LONG_DIGITS) outOfRange()
        return (sign + significant + "0".repeat(zeros.toInt())).toLongOrNull() ?: outOfRange()
    }

    override fun toString(): String = literal

    private fun outOfRange(): Nothing = throw ArithmeticException("Not a whole number of ten-thousandths within Long")

    companion object {
        fun ofTenThousandths(value: Long): Decimal {
            val digits = value.toString().removePrefix("-").padStart(AMOUNT_SCALE + 1, '0')
            val fraction = digits.takeLast(AMOUNT_SCALE).trimEnd('0')
            val sign = if (value < 0) "-" else ""
            val point = if (fraction.isEmpty()) "" else "."
            return Decimal(sign + digits.dropLast(AMOUNT_SCALE) + point + fraction)
        }
    }
}

@OptIn(ExperimentalSerializationApi::class)
internal object DecimalSerializer : KSerializer<Decimal> {
    override val descriptor = PrimitiveSerialDescriptor("fintrace.Decimal", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Decimal,) =
        (encoder as JsonEncoder).encodeJsonElement(JsonUnquotedLiteral(value.toString()))

    override fun deserialize(decoder: Decoder): Decimal {
        val primitive = (decoder as JsonDecoder).decodeJsonElement().jsonPrimitive
        if (primitive.isString) throw SerializationException("A number came as a string")
        return Decimal(primitive.content)
    }
}
