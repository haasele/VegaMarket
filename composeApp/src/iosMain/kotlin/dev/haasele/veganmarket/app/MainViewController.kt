package dev.haasele.veganmarket.app

import androidx.compose.ui.window.ComposeUIViewController

/** Einstiegspunkt für iOS: wird von SwiftUI (iosApp/VeganMarket/ContentView.swift) aufgerufen. */
fun MainViewController() = ComposeUIViewController { App() }
