package com.github.melancholic.fintrace.feature.accounts

data class CurrencyName(
    val code: String,
    val name: String,
)

// The resource's "EUR|Euro".
internal fun currencyNames(lines: List<String>): List<CurrencyName> =
    lines.map { CurrencyName(it.substringBefore('|'), it.substringAfter('|')) }

// By code, name or sign, anywhere in them, as the web searches.
internal fun CurrencyName.matches(query: String, symbol: String): Boolean {
    val wanted = query.trim()
    return listOf(code, name, symbol).any { it.contains(wanted, ignoreCase = true) }
}

// Those used here, then all the others; one Core holds and the list does not know is named by its code.
internal fun currencyChoices(all: List<CurrencyName>, used: List<String>): Pair<List<CurrencyName>, List<CurrencyName>> {
    val here = used.distinct().sorted().map { code -> all.find { it.code == code } ?: CurrencyName(code, code) }
    return here to all.filterNot { currency -> currency.code in used }
}
