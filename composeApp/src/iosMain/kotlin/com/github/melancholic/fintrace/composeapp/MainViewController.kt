package com.github.melancholic.fintrace.composeapp

import androidx.compose.ui.window.ComposeUIViewController

// Named as Swift expects a view controller factory.
@Suppress("ktlint:standard:function-naming")
fun MainViewController() = ComposeUIViewController { App() }
