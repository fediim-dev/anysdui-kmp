package dev.fediim.anysdui.sample.quickstart

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "AnySDUI Compose Quickstart",
    ) {
        QuickstartApp()
    }
}
