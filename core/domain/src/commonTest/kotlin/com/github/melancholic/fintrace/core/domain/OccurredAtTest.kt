package com.github.melancholic.fintrace.core.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.UtcOffset
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class OccurredAtTest {
    @Test
    fun `the day is the one at its own offset`() {
        val east = OccurredAt.parse("2027-02-04T01:30:00+05:00")
        val utc = OccurredAt(east.epochMicros, UtcOffset.ZERO)

        assertEquals(LocalDate(2027, 2, 4), east.day)
        assertEquals(LocalDate(2027, 2, 3), utc.day)
    }

    @Test
    fun `seconds and the offset are kept`() {
        val at = OccurredAt.parse("2027-02-03T10:00:30-03:30")

        assertEquals(LocalDateTime(2027, 2, 3, 10, 0, 30), at.local)
        assertEquals(UtcOffset(hours = -3, minutes = -30), at.offset)
        assertEquals(1_801_661_430_000_000, at.epochMicros)
        assertEquals(at, OccurredAt.of(at.local, at.offset))
    }

    @Test
    fun `the text form survives reading and writing`() {
        listOf(
            "2027-02-03T10:00:30+02:00",
            "2027-02-03T10:00:00-03:30",
            "2027-02-03T10:00:30.000001+02:00",
            "1969-12-31T23:59:59.999999Z",
        ).forEach { text ->
            assertEquals(text, OccurredAt.parse(text).toString())
            assertEquals("\"$text\"", Json.encodeToString(OccurredAt.parse(text)))
            assertEquals(OccurredAt.parse(text), Json.decodeFromString("\"$text\""))
        }
    }

    @Test
    fun `a time without an offset is refused without quoting it`() {
        val failure = assertFailsWith<IllegalArgumentException> { OccurredAt.parse("2027-02-03T10:00:30") }

        generateSequence<Throwable>(failure) { it.cause }.forEach { assertFalse("2027" in it.toString()) }
    }
}
