package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.IconPicker

@PreviewLightDark
@Composable
private fun Icons() = Preview(Scenario.ORDINARY, read = {}, page = {
    IconPicker("preview", "Gifts", "icon.giving.gift", onUse = {}, onClose = {})
})
