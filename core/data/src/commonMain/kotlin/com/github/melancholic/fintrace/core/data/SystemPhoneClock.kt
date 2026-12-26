package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.PhoneClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.offsetIn
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

// A change of zone is noticed within this.
private val ZONE_CHECK = 1.minutes

internal class SystemPhoneClock(
    scope: CoroutineScope,
    private val clock: Clock = Clock.System,
    private val zone: () -> TimeZone = { TimeZoneContext.System.currentTimeZone() },
) : PhoneClock {
    private val day = MutableStateFlow(clock.todayIn(zone()))
    override val today = day.asStateFlow()

    init {
        scope.launch {
            while (true) {
                val now = clock.now()
                val midnight = clock.todayIn(zone()).plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone())
                delay(minOf(midnight - now, ZONE_CHECK))
                day.value = clock.todayIn(zone())
            }
        }
    }

    override fun now() = occurred(Instant.fromEpochSeconds(clock.now().epochSeconds))

    override fun at(picked: LocalDateTime) = occurred(picked.toInstant(zone(), TransitionHandler.USE_OFFSET_BEFORE))

    private fun occurred(instant: Instant): OccurredAt {
        val zone = zone()
        return OccurredAt.of(instant.toLocalDateTime(zone), instant.offsetIn(zone))
    }
}
