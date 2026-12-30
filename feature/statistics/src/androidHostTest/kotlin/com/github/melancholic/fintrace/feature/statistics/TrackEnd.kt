package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performScrollTo

// Where a row's bar track ends, in pixels of the row: a bar says nothing to semantics, so it is read off the picture.
@OptIn(ExperimentalTestApi::class)
internal fun trackEnd(row: SemanticsNodeInteraction, track: Color): Int {
    val pixels = row.performScrollTo().captureToImage().toPixelMap()
    return (0 until pixels.width).last { x -> (0 until pixels.height).any { y -> pixels[x, y] == track } }
}
