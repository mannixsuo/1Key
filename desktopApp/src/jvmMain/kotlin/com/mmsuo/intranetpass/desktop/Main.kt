package com.mmsuo.intranetpass.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.mmsuo.intranetpass.App
import com.mmsuo.intranetpass.desktop.ipc.LoopbackBridge
import com.mmsuo.intranetpass.ipc.BridgeStatus
import com.mmsuo.intranetpass.ui.defaultVaultStore
import com.mmsuo.intranetpass.vault.VaultSession

fun main() {
    val session = VaultSession(defaultVaultStore())
    val loopback = runCatching { LoopbackBridge.start(session) }
    val bridgeStatus = loopback.fold(
        onSuccess = { it.status() },
        onFailure = { LoopbackBridge.unavailable("回环桥接未能启动：${it.message}") },
    )
    Runtime.getRuntime().addShutdownHook(
        Thread {
            loopback.getOrNull()?.stop()
        },
    )
    try {
        application {
            Window(
                onCloseRequest = ::exitApplication,
                title = "内网密码填充",
                state = rememberWindowState(width = 1100.dp, height = 740.dp),
            ) {
                App(session = session, bridgeStatus = bridgeStatus)
            }
        }
    } finally {
        loopback.getOrNull()?.stop()
    }
}
