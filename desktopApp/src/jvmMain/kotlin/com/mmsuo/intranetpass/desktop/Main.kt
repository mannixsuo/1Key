package com.mmsuo.intranetpass.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.mmsuo.intranetpass.App

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "内网密码填充",
        state = rememberWindowState(width = 1100.dp, height = 740.dp),
    ) {
        App()
    }
}
