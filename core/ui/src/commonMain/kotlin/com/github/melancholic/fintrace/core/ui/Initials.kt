package com.github.melancholic.fintrace.core.ui

// Up to two letters: the first of each of the first two words, or the first two of a single word.
internal fun initials(name: String): String {
    val symbols = symbolsOf(name)
    val words = buildList<MutableList<String>> {
        var inWord = false
        symbols.forEach { symbol ->
            val letter = symbol.length > 1 || symbol[0].isLetterOrDigit()
            if (letter && !inWord) add(mutableListOf())
            if (letter) last() += symbol
            inWord = letter
        }
    }
    val letters = when (words.size) {
        0 -> symbols.take(1)
        1 -> words[0].take(2)
        else -> listOf(words[0][0], words[1][0])
    }
    return letters.joinToString("").uppercase()
}

// A surrogate pair is one symbol, never cut in half.
private fun symbolsOf(text: String): List<String> = buildList {
    var i = 0
    while (i < text.length) {
        val length = if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
        add(text.substring(i, i + length))
        i += length
    }
}
