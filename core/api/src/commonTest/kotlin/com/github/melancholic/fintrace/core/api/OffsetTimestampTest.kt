package com.github.melancholic.fintrace.core.api

import kotlinx.datetime.LocalDate
import kotlinx.datetime.UtcOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OffsetTimestampTest {
    @Test
    fun `the offset and the local day in it are kept`() {
        val read = OffsetTimestamp.parse("2026-12-24T00:15:30+02:00")

        assertEquals(LocalDate(2026, 12, 24), read.local.date)
        assertEquals(UtcOffset(hours = 2), read.offset)
    }

    @Test
    fun `what was read is written back`() {
        listOf(
            "2026-12-24T10:15:30+02:00",
            "2026-12-24T10:15:00-03:30",
            "2026-12-24T10:15:30.000001+02:00",
            "2026-12-24T10:15:30.123456Z",
            "2026-12-24T23:59:59.999999999+14:00",
        ).forEach { text ->
            assertEquals(text, OffsetTimestamp.parse(text).toString())
        }
    }

    @Test
    fun `a time without an offset is refused`() {
        assertFailsWith<IllegalArgumentException> { OffsetTimestamp.parse("2026-12-24T10:15:30") }
    }
}
