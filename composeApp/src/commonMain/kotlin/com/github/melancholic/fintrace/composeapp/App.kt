package com.github.melancholic.fintrace.composeapp

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.feature.overview.OverviewScreen

@Composable
fun App() {
    FintraceTheme {
        NavHost(navController = rememberNavController(), startDestination = startRoute) {
            composable<OverviewRoute> { OverviewScreen() }
        }
    }
}
