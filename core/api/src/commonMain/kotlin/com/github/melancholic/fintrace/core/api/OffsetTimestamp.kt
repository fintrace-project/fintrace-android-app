package com.github.melancholic.fintrace.core.api

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.format.DateTimeComponents
import kotlinx.datetime.format.format
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// A `date-time` of the API with its offset kept: an Instant would lose the local day.
@Serializable(with = OffsetTimestampSerializer::class)
data class OffsetTimestamp(
    val local: LocalDateTime,
    val offset: UtcOffset,
) {
    override fun toString(): String = DateTimeComponents.Formats.ISO_DATE_TIME_OFFSET.format {
        setDateTime(local)
        setOffset(offset)
    }

    companion object {
        fun parse(text: String): OffsetTimestamp = try {
            val parsed = DateTimeComponents.Formats.ISO_DATE_TIME_OFFSET.parse(text)
            OffsetTimestamp(parsed.toLocalDateTime(), parsed.toUtcOffset())
        } catch (_: IllegalArgumentException) {
            // The cause quotes the text.
            throw IllegalArgumentException("Not a date-time with an offset")
        }
    }
}

internal object OffsetTimestampSerializer : KSerializer<OffsetTimestamp> {
    override val descriptor = PrimitiveSerialDescriptor("fintrace.OffsetTimestamp", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: OffsetTimestamp,) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): OffsetTimestamp = OffsetTimestamp.parse(decoder.decodeString())
}
