package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.feature.manage.ImportActions
import com.github.melancholic.fintrace.feature.manage.ImportContent
import com.github.melancholic.fintrace.feature.manage.ImportPage
import com.github.melancholic.fintrace.feature.manage.ImportProblem
import com.github.melancholic.fintrace.feature.manage.ImportTrouble
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.PreviewContextConfigurationEffect

private val CHOSEN = ImportPage.Choosing("My finances", existing = false, fileName = "history.mok", fileSize = 1_887_437)

@OptIn(ExperimentalResourceApi::class)
@Composable
private fun Shown(page: ImportPage) {
    PreviewContextConfigurationEffect()
    FintraceTheme { ImportContent(page, ImportActions(back = {}, newWorkspace = {})) }
}

@PreviewLightDark
@PreviewFontScale
@Composable
private fun Chosen() = Shown(CHOSEN)

@PreviewLightDark
@Composable
private fun TooBig() = Shown(CHOSEN.copy(fileSize = 67_108_864))

@PreviewLightDark
@Composable
private fun Refused() = Shown(CHOSEN.copy(problem = ImportProblem(ImportTrouble.BAD_FILE)))

@PreviewLightDark
@Composable
private fun Offline() = Shown(CHOSEN.copy(offline = true))

@PreviewLightDark
@Composable
private fun Running() = Shown(ImportPage.Running("My finances"))

@PreviewLightDark
@PreviewFontScale
@Composable
private fun Done() = Shown(ImportPage.Done("My finances", 3, 24, 1250))

@PreviewLightDark
@Composable
private fun Checking() = Shown(ImportPage.Checking("My finances", signInNeeded = false))

@PreviewLightDark
@Composable
private fun Closed() = Shown(ImportPage.Closed("Holiday"))
