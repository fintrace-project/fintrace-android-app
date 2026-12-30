package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreJson
import com.github.melancholic.fintrace.core.api.Decimal
import com.github.melancholic.fintrace.core.api.contract.BalancesByAccountsResponse
import com.github.melancholic.fintrace.core.api.contract.BalancesSeriesResponse
import com.github.melancholic.fintrace.core.api.contract.CashflowResponse
import com.github.melancholic.fintrace.core.api.contract.CategoryTotalsResponse
import com.github.melancholic.fintrace.core.api.contract.CurrencyAmountResponse
import com.github.melancholic.fintrace.core.api.contract.CurrencyAmountsResponse
import com.github.melancholic.fintrace.core.api.contract.CurrencyRatioResponse
import com.github.melancholic.fintrace.core.api.contract.WeekdaysResponse
import com.github.melancholic.fintrace.core.domain.AccountBalances
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.BalanceHistory
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTotals
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.DailySpending
import com.github.melancholic.fintrace.core.domain.Flows
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.WeekdayAverages
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.yearMonth
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// Core's bodies as the screens' answers. Each throws for a body this version cannot read.

internal fun Chart.reader(): (String, Asking) -> Any = when (this) {
    is Chart.CashFlow, is Chart.SixMonths -> ::readCashFlow
    is Chart.Days -> ::readDays
    is Chart.Balance -> ::readBalance
    is Chart.Categories -> ::readCategories
    is Chart.Accounts -> ::readAccounts
    is Chart.Weekdays -> ::readWeekdays
}

private val ZERO = Amount(0)

private fun Decimal.amount() = Amount(toTenThousandths())

private fun Decimal.ratio() = Ratio(toTenThousandths())

private fun CurrencyAmountResponse.hasMoney() = total.toTenThousandths() != 0L

// Takes each figure in the answer's currency, and notes the currencies with money a converted one leaves out.
private class Figures(
    private val asking: Asking
) {
    val currency = asking.request.currency
    private val missing = mutableSetOf<String>()

    // Asked last, once every figure was taken.
    val withoutRate get() = missing.sorted()

    private fun CurrencyAmountsResponse.own() = byCurrency.firstOrNull { it.currency == currency }

    // Null only for money without a rate. Core has no converted zero either where it has no rate, and that is zero.
    fun amount(figure: CurrencyAmountsResponse): Amount? {
        if (asking.own) return figure.own()?.total?.amount() ?: ZERO
        val held = figure.byCurrency.filter { it.hasMoney() }.map { it.currency }
        val covered = figure.converted?.coveredCurrencies.orEmpty()
        missing += held.filterNot { it in covered }
        return when {
            held.isEmpty() -> ZERO
            held.none { it in covered } -> null
            else -> figure.converted?.total?.amount()
        }
    }

    fun change(figure: CurrencyAmountsResponse): Amount? {
        if (asking.own) {
            val row = figure.own() ?: return ZERO
            return row.change?.amount()
        }
        val moved = figure.byCurrency.any { it.hasMoney() || (it.change?.toTenThousandths() ?: 0L) != 0L }
        if (!moved) return ZERO
        return figure.converted?.change?.amount()?.takeIf { amount(figure) != null }
    }

    fun changeRatio(figure: CurrencyAmountsResponse): Ratio? =
        (if (asking.own) figure.own()?.changeRatio else figure.converted?.changeRatio)?.ratio()

    fun ratio(figure: CurrencyAmountsResponse): Ratio? = (if (asking.own) figure.own()?.ratio else figure.converted?.ratio)?.ratio()
}

private fun JsonObject.present(name: String): JsonElement? = get(name)?.takeUnless { it is JsonNull }

// The ratios below are read by name: an older Core leaves them out, and the pinned spec does not have them all.
private fun Figures.netRatio(flows: JsonObject, own: Boolean): Ratio? = if (own) {
    flows.present("netRatio")
        ?.let { CoreJson.decodeFromJsonElement<List<CurrencyRatioResponse>>(it) }
        ?.firstOrNull { it.currency == currency }
        ?.ratio?.ratio()
} else {
    flows.present("convertedNetRatio")?.let { CoreJson.decodeFromJsonElement<Decimal>(it) }?.ratio()
}

private fun cashFlowBody(body: String): Pair<CashflowResponse, JsonObject> {
    val json = CoreJson.parseToJsonElement(body).jsonObject
    // A later spec requires a bucket's netRatio: an answer kept from an older Core must stay readable then.
    val buckets = json.getValue("buckets").jsonArray.map { JsonObject(mapOf("netRatio" to JsonArray(emptyList())) + it.jsonObject) }
    val filled = JsonObject(json + ("buckets" to JsonArray(buckets)))
    return CoreJson.decodeFromJsonElement<CashflowResponse>(filled) to filled
}

internal fun readCashFlow(body: String, asking: Asking): CashFlow {
    val (response, json) = cashFlowBody(body)
    val figures = Figures(asking)
    val buckets = json.getValue("buckets").jsonArray
    val months = response.buckets.zip(buckets) { bucket, raw ->
        CashFlow.Month(
            bucket.start.yearMonth,
            Flows(
                income = figures.amount(bucket.income),
                expenses = figures.amount(bucket.expense),
                net = figures.amount(bucket.net),
                netRatio = figures.netRatio(raw.jsonObject, asking.own),
            ),
        )
    }
    val totals = response.totals
    val total = Flows(
        income = figures.amount(totals.income),
        expenses = figures.amount(totals.expense),
        net = figures.amount(totals.net),
        netRatio = figures.netRatio(json.getValue("totals").jsonObject, asking.own),
    )
    val empty = totals.count.all { it.count == 0L }
    return CashFlow(figures.currency, figures.withoutRate, empty, response.from, total, months)
}

internal fun readDays(body: String, asking: Asking): DailySpending {
    val (response, _) = cashFlowBody(body)
    val figures = Figures(asking)
    val days = response.buckets.map { DailySpending.Day(it.start, figures.amount(it.expense)) }
    return DailySpending(figures.currency, figures.withoutRate, days)
}

internal fun readBalance(body: String, asking: Asking): BalanceHistory {
    val response = CoreJson.decodeFromString<BalancesSeriesResponse>(body)
    val figures = Figures(asking)
    val points = response.buckets.map { BalanceHistory.Point(it.start, figures.amount(it.balance)) }
    val totals = response.totals
    val closing = figures.amount(totals)
    val converted = totals.converted?.byCurrency.orEmpty()
    // As the web: against a net of debts and savings a share says nothing.
    val mixed = converted.any { it.total.toTenThousandths() > 0 } && converted.any { it.total.toTenThousandths() < 0 }
    val shares = converted.associate { it.currency to it.share }
    return BalanceHistory(
        currency = figures.currency,
        change = figures.change(totals),
        changeRatio = figures.changeRatio(totals),
        closing = closing,
        points = points,
        from = response.from,
        byCurrency = totals.byCurrency.map {
            BalanceHistory.Share(Money(it.total.amount(), it.currency), shares[it.currency]?.takeUnless { _ -> mixed }?.ratio())
        },
        withoutRate = figures.withoutRate,
    )
}

internal fun readCategories(body: String, asking: Asking): CategoryTotals {
    val response = CoreJson.decodeFromString<CategoryTotalsResponse>(body)
    val figures = Figures(asking)
    fun part(figure: CurrencyAmountsResponse) = CategoryTotals.Part(figures.amount(figure), figures.ratio(figure))
    val rows = response.rows.map { row ->
        CategoryTotals.Row(
            id = CategoryId(row.categoryId),
            parentId = row.parentId?.let(::CategoryId),
            total = part(row.total),
            self = row.selfTotal.takeIf { it.byCurrency.isNotEmpty() }?.let(::part),
        )
    }
    return CategoryTotals(figures.currency, figures.withoutRate, rows)
}

internal fun readAccounts(body: String, asking: Asking): AccountBalances {
    val json = CoreJson.parseToJsonElement(body).jsonObject
    val response = CoreJson.decodeFromJsonElement<BalancesByAccountsResponse>(json)
    val rows = response.balances.zip(json.getValue("balances").jsonArray) { row, raw ->
        AccountBalances.Row(
            id = AccountId(row.accountId),
            balance = Money(row.balance.amount(), row.currency),
            // Not in the pinned spec.
            change = raw.jsonObject.present("change")?.let { CoreJson.decodeFromJsonElement<Decimal>(it) }?.amount(),
        )
    }
    return AccountBalances(response.asOf, rows.filter { asking.picked.isEmpty() || it.id in asking.picked })
}

internal fun readWeekdays(body: String, asking: Asking): WeekdayAverages {
    val response = CoreJson.decodeFromString<WeekdaysResponse>(body)
    val figures = Figures(asking)
    val weekdays = response.weekdays
        .map {
            WeekdayAverages.Weekday(
                weekday = DayOfWeek.valueOf(it.weekday.value),
                days = it.days,
                average = if (it.days == 0) null else figures.amount(it.average),
            )
        }.sortedBy { it.weekday.ordinal }
    val perDay = figures.amount(response.perDay)
    return WeekdayAverages(figures.currency, figures.withoutRate, perDay, weekdays)
}
