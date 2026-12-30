package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

private const val TOTALS = """{"asOf":"2027-02-03","totals":{
    "byCurrency":[{"currency":"EUR","total":600.0000},{"currency":"USD","total":-5}],
    "converted":{"currency":"EUR","total":595.5,"coveredCurrencies":["EUR","USD"],"ratesAsOf":"2027-02-02",
        "byCurrency":[]}}}"""

private const val NO_RATE = """{"asOf":"2027-02-03","totals":{"byCurrency":[],"converted":null}}"""

// Nothing of XTS is held, so it is not missed.
private const val PARTLY = """{"asOf":"2027-02-03","totals":{
    "byCurrency":[{"currency":"EUR","total":600},{"currency":"GEL","total":50},{"currency":"XTS","total":0}],
    "converted":{"currency":"EUR","total":600,"coveredCurrencies":["EUR"],"ratesAsOf":"2027-02-02","byCurrency":[]}}}"""

private const val NOTHING_COVERED = """{"asOf":"2027-02-03","totals":{"byCurrency":[{"currency":"GEL","total":50}],
    "converted":{"currency":"EUR","total":0,"coveredCurrencies":[],"ratesAsOf":"2027-02-02","byCurrency":[]}}}"""

class LocalStatisticsTest {
    private val files = TestFiles()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val store = LocalStore(files, TestSession(), scope)
    private val statistics = LocalStatistics(store, StatisticsCache(store), MutableStateFlow(LocalDate(2027, 2, 3))) { _, _, _ -> null }

    @AfterTest
    fun close() {
        scope.cancel()
        files.clear()
    }

    private fun totals() = runBlocking { statistics.totals(WorkspaceId("w1")).first() }

    private fun keep(body: String) = runBlocking { store.current()!!.write { keepTotals("w1", "asOf=x", body, 7_000_000) } }

    @Test
    fun `totals never fetched are none`() = assertNull(totals())

    @Test
    fun `totals are read from the answer as it came`() {
        keep(TOTALS)

        val fetched = totals()!!

        assertEquals(Instant.fromEpochSeconds(7), fetched.at)
        assertEquals(listOf(Money(Amount(6_000_000), "EUR"), Money(Amount(-50_000), "USD")), fetched.value.byCurrency)
        assertEquals(Money(Amount(5_955_000), "EUR"), fetched.value.converted)
        assertEquals(LocalDate(2027, 2, 2), fetched.value.ratesAsOf)
        assertEquals(emptyList(), fetched.value.withoutRate)
    }

    @Test
    fun `what the converted total leaves out is named, unless there is nothing in it`() {
        keep(PARTLY)

        assertEquals(listOf("GEL"), totals()!!.value.withoutRate)
        assertEquals(Money(Amount(6_000_000), "EUR"), totals()!!.value.converted)
    }

    @Test
    fun `a conversion that covers nothing is none`() {
        keep(NOTHING_COVERED)

        assertNull(totals()!!.value.converted)
        assertEquals(emptyList(), totals()!!.value.withoutRate)
    }

    @Test
    fun `without a rate there is no converted total, and only the last answer is kept`() {
        keep(TOTALS)
        keep(NO_RATE)

        assertNull(totals()!!.value.converted)
        assertNull(totals()!!.value.ratesAsOf)
    }
}
