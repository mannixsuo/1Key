package com.mmsuo.intranetpass.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberWindowState
import com.mmsuo.intranetpass.App
import com.mmsuo.intranetpass.desktop.ipc.LoopbackBridge
import com.mmsuo.intranetpass.desktop.ipc.NativeHostRegistrar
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
    // Idempotent current-user registration on every successful launch (not install-only).
    val autoRegister = runCatching { NativeHostRegistrar.register() }
        .getOrElse { failure ->
            NativeHostRegistrar.Result(false, "自动注册异常：${failure.message}")
        }
    if (!autoRegister.ok) {
        System.err.println("Native Messaging 自动注册失败：${autoRegister.message}")
    }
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
            val windowIcon = remember {
                BitmapPainter(useResource("intranetpass-icon.png", ::loadImageBitmap))
            }
            val trayIcon = remember {
                BitmapPainter(useResource("intranetpass-tray.png", ::loadImageBitmap))
            }
            var windowVisible by remember { mutableStateOf(true) }
            val hideToTray = isTraySupported

            if (hideToTray) {
                Tray(
                    icon = trayIcon,
                    tooltip = "内网密码填充",
                    onAction = { windowVisible = true },
                    menu = {
                        Item(
                            text = "打开主窗口",
                            onClick = { windowVisible = true },
                        )
                        Separator()
                        Item(
                            text = "退出",
                            onClick = ::exitApplication,
                        )
                    },
                )
            }

            Window(
                onCloseRequest = {
                    if (hideToTray) {
                        windowVisible = false
                    } else {
                        exitApplication()
                    }
                },
                visible = windowVisible,
                title = "内网密码填充",
                icon = windowIcon,
                state = rememberWindowState(width = 1100.dp, height = 740.dp),
            ) {
                App(
                    session = session,
                    bridgeStatus = bridgeStatus,
                    nativeHostDetail = hostStatus.detail,
                    nativeHostPath = hostStatus.hostPath,
                    nativeHostAutoRegisterError = autoRegister.takeUnless { it.ok }?.message,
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
