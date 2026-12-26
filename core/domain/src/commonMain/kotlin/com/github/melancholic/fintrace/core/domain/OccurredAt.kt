package com.github.melancholic.fintrace.core.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlinx.datetime.format.DateTimeComponents
import kotlinx.datetime.format.format
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.time.Instant

private const val MICROS = 1_000_000L
private const val NANOS_IN_MICRO = 1_000

// Business time: the instant and the offset it was entered at. Written "2027-02-03T10:00:30+02:00".
@Serializable(with = OccurredAtSerializer::class)
data class OccurredAt(
    val epochMicros: Long,
    val offset: UtcOffset
) {
    val local: LocalDateTime
        get() = Instant
            .fromEpochSeconds(epochMicros.floorDiv(MICROS), epochMicros.mod(MICROS) * NANOS_IN_MICRO)
            .toLocalDateTime(offset.asTimeZone())

    // The day it counts on, wherever the reader is.
    val day: LocalDate get() = local.date

    override fun toString(): String = DateTimeComponents.Formats.ISO_DATE_TIME_OFFSET.format {
        setDateTime(local)
        setOffset(offset)
    }

    companion object {
        fun of(local: LocalDateTime, offset: UtcOffset): OccurredAt {
            val instant = local.toInstant(offset)
            return OccurredAt(instant.epochSeconds * MICROS + instant.nanosecondsOfSecond / NANOS_IN_MICRO, offset)
        }

        fun parse(text: String): OccurredAt = try {
            val parsed = DateTimeComponents.Formats.ISO_DATE_TIME_OFFSET.parse(text)
            of(parsed.toLocalDateTime(), parsed.toUtcOffset())
        } catch (_: IllegalArgumentException) {
            // The cause quotes the text.
            throw IllegalArgumentException("Not a date-time with an offset")
        }
    }
}

internal object OccurredAtSerializer : KSerializer<OccurredAt> {
    override val descriptor = PrimitiveSerialDescriptor("fintrace.OccurredAt", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: OccurredAt) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): OccurredAt = OccurredAt.parse(decoder.decodeString())
}
