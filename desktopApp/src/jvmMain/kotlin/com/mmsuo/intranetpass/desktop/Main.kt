package com.mmsuo.intranetpass.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.mmsuo.intranetpass.App
import com.mmsuo.intranetpass.desktop.ipc.LoopbackBridge
import com.mmsuo.intranetpass.desktop.ipc.NativeHostRegistrar
import com.mmsuo.intranetpass.ipc.BridgeStatus
import com.mmsuo.intranetpass.ui.defaultVaultStore
import com.mmsuo.intranetpass.vault.VaultSession
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.contains("--register-native-host")) {
        val result = NativeHostRegistrar.register()
        if (result.ok) {
            println(result.message)
            result.hostPath?.let { println("host=$it") }
            exitProcess(0)
        }
        System.err.println(result.message)
        exitProcess(1)
    }
    if (args.contains("--unregister-native-host")) {
        val result = NativeHostRegistrar.unregister()
        if (result.ok) {
            println(result.message)
            exitProcess(0)
        }
        System.err.println(result.message)
        exitProcess(1)
    }

    val session = VaultSession(defaultVaultStore())
    val loopback = runCatching { LoopbackBridge.start(session) }
    val hostStatus = NativeHostRegistrar.status()
    val bridgeStatus = loopback.fold(
        onSuccess = { server ->
            val base = server.status()
            base.copy(
                nativeMessagingReady = hostStatus.registered,
                detail = "${base.detail} · ${hostStatus.detail}",
            )
        },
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
                App(
                    session = session,
                    bridgeStatus = bridgeStatus,
                    nativeHostDetail = hostStatus.detail,
                    nativeHostPath = hostStatus.hostPath,
                    onRegisterNativeHost = {
                        val result = NativeHostRegistrar.register()
                        if (result.ok) Result.success(result.message) else Result.failure(IllegalStateException(result.message))
                    },
                    onUnregisterNativeHost = {
                        val result = NativeHostRegistrar.unregister()
                        if (result.ok) Result.success(result.message) else Result.failure(IllegalStateException(result.message))
                    },
                )
            }
        }
    } finally {
        loopback.getOrNull()?.stop()
    }
}
