package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Ratio
import kotlin.math.abs

// A whole percentage in the app's language, a half going away from zero.
fun formatRatio(ratio: Ratio): String = ratioText(ratio, ::formatPercent)

internal fun ratioText(ratio: Ratio, percent: (Long) -> String): String {
    val value = ratio.tenThousandths
    val magnitude = abs(value)
    // Rounded to "0%" or "1%" it would misstate a share that is there.
    val text = if (magnitude in 1..99) "<" + percent(1) else percent((magnitude + 50) / 100)
    return if (value < 0) "−$text" else text
}

// 22 as the app's language writes 22 percent.
internal expect fun formatPercent(whole: Long): String
