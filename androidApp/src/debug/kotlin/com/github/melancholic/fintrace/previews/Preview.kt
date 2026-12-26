package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.accentOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.PreviewContextConfigurationEffect

// A page of the scenario's open workspace, in its colour. The fakes answer at once, so reading them blocks nothing.
@OptIn(ExperimentalResourceApi::class)
@Composable
internal fun <T> Preview(
    scenario: Scenario,
    read: suspend FakeWorld.(WorkspaceId) -> T,
    page: @Composable (T) -> Unit,
) {
    PreviewContextConfigurationEffect()
    val (workspace, state) = remember(scenario) {
        runBlocking {
            val world = FakeWorld(scenario)
            val workspace = checkNotNull(world.ledger.openWorkspace().first()).id
            workspace to world.read(workspace)
        }
    }
    FintraceTheme(accentOf(workspace)) { page(state) }
}
