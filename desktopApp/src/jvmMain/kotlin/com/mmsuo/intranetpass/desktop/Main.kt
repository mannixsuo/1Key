package com.mmsuo.intranetpass.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberWindowState
import com.mmsuo.intranetpass.App
import com.mmsuo.intranetpass.desktop.ipc.LoopbackBridge
import com.mmsuo.intranetpass.desktop.ipc.NativeHostRegistrar
import com.mmsuo.intranetpass.desktop.ipc.NativeMessagingHost
import com.mmsuo.intranetpass.desktop.ipc.NativeMessagingLaunch
import com.mmsuo.intranetpass.ipc.BridgeStatus
import com.mmsuo.intranetpass.ui.DesktopShellMode
import com.mmsuo.intranetpass.ui.defaultVaultStore
import com.mmsuo.intranetpass.vault.VaultSession
import kotlin.system.exitProcess

private val CABIN_WINDOW_WIDTH = 440.dp
private val CABIN_WINDOW_HEIGHT = 620.dp
private val SETTINGS_WINDOW_WIDTH = 1100.dp
private val SETTINGS_WINDOW_HEIGHT = 740.dp

/**
 * 桌面入口 / Desktop entry.
 *
 * 同一二进制三种模式（互斥）：
 * 1. Native Messaging stdio — 浏览器短暂拉起，不启 UI，stdout 专供 NM 帧；
 * 2. `--register-native-host` / `--unregister-native-host` — CLI 注册后立即退出；
 * 3. 正常 UI — 持有 [VaultSession]、启动回环桥、幂等自动注册 NM 宿主，并可隐藏到托盘。
 *
 * Same binary, three mutually exclusive modes: browser NM host, CLI register/unregister, or UI.
 */
fun main(args: Array<String>) {
    // 浏览器宿主模式：禁止 AWT/Compose，避免污染 stdout 上的 NM 长度前缀帧。
    // Browser host mode: no AWT/Compose — stdout is reserved for NM frames.
    if (NativeMessagingLaunch.isNativeMessagingMode(args)) {
        NativeMessagingHost.runStdio()
        return
    }

    // Best-effort AWT fontconfig patch（部分 AWT 路径/提示框）。Windows 托盘菜单走 Swing
    // JPopupMenu —— Compose Tray 的 AWT PopupMenu 对中文仍会显示 □。
    WindowsAwtChineseFontConfig.install()
    if (WindowsAwtChineseFontConfig.isWindows()) {
        // Compose 启动前切系统 L&F，使 Swing 托盘菜单外观贴近 Windows 原生。
        runCatching {
            javax.swing.UIManager.setLookAndFeel(
                javax.swing.UIManager.getSystemLookAndFeelClassName(),
            )
        }
    }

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
    // UI 进程持有保险库；浏览器侧 NM 子进程只经 pairing 文件转发到此回环。
    // UI process owns the vault; browser-spawned NM child only relays via pairing → loopback.
    val loopback = runCatching { LoopbackBridge.start(session) }
    // 每次成功启动都幂等注册当前用户（非仅安装时一次），避免换路径后扩展找不到宿主。
    // Idempotent current-user registration on every successful launch (not install-only).
    val autoRegister = runCatching { NativeHostRegistrar.register() }
        .getOrElse { failure ->
            NativeHostRegistrar.Result(false, "自动注册异常：${failure.message}")
        }
    if (!autoRegister.ok) {
        System.err.println("Native Messaging 自动注册失败：${autoRegister.message}")
    }

    val loopbackBase = loopback.fold(
        onSuccess = { it.status() },
        onFailure = { LoopbackBridge.unavailable("回环桥接未能启动：${it.message}") },
    )

    fun refreshHostStatus(): NativeHostRegistrar.Status = NativeHostRegistrar.status()

    /**
     * 合并回环就绪态与本机 NM 注册态，供状态舱展示。
     * 回环失败时整份状态以 [loopbackBase] 为准，不再用宿主注册覆盖。
     */
    fun composeBridge(hostStatus: NativeHostRegistrar.Status): BridgeStatus {
        if (!loopback.isSuccess) return loopbackBase
        return loopbackBase.copy(
            nativeMessagingReady = hostStatus.registered,
            detail = "${loopbackBase.detail} · ${hostStatus.detail}",
        )
    }

    val initialHost = refreshHostStatus()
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
            var unlocked by remember { mutableStateOf(false) }
            var hostStatus by remember { mutableStateOf(initialHost) }
            var bridgeStatus by remember { mutableStateOf(composeBridge(initialHost)) }
            var shellMode by remember { mutableStateOf(DesktopShellMode.StatusCabin) }
            var showFirstRunChecklist by remember {
                mutableStateOf(!UiPrefs.isFirstRunChecklistDismissed())
            }
            var trayHideNotice by remember { mutableStateOf<String?>(null) }
            val hideToTray = isTraySupported
            val windowState = rememberWindowState(
                size = DpSize(CABIN_WINDOW_WIDTH, CABIN_WINDOW_HEIGHT),
            )

            fun applyHostRefresh() {
                val status = refreshHostStatus()
                hostStatus = status
                bridgeStatus = composeBridge(status)
            }

            fun trayTooltip(): String {
                val lock = if (unlocked) "已解锁" else "已锁定"
                return if (unlocked && !hostStatus.registered) {
                    "内网密码填充 · $lock · 宿主未注册"
                } else {
                    "内网密码填充 · $lock"
                }
            }

            fun showStatusCabin() {
                shellMode = DesktopShellMode.StatusCabin
                windowVisible = true
            }

            LaunchedEffect(shellMode) {
                windowState.size = when (shellMode) {
                    DesktopShellMode.StatusCabin -> DpSize(CABIN_WINDOW_WIDTH, CABIN_WINDOW_HEIGHT)
                    DesktopShellMode.FullSettings -> DpSize(SETTINGS_WINDOW_WIDTH, SETTINGS_WINDOW_HEIGHT)
                }
            }

            if (hideToTray) {
                val tooltip = trayTooltip()
                if (WindowsAwtChineseFontConfig.isWindows()) {
                    // Windows：Compose Tray 的 AWT PopupMenu 中文常变 □，改用 Swing 菜单。
                    // AWT PopupMenu (Compose Tray) cannot reliably render Chinese on Windows.
                    WindowsSwingTray(
                        icon = trayIcon,
                        tooltip = tooltip,
                        onAction = ::showStatusCabin,
                        menu = buildList {
                            add(SwingTrayEntry.Item("打开状态舱", ::showStatusCabin))
                            if (unlocked) {
                                add(
                                    SwingTrayEntry.Item("锁定保险库") {
                                        session.lock()
                                        unlocked = false
                                        showStatusCabin()
                                    },
                                )
                            }
                            add(SwingTrayEntry.Separator)
                            add(SwingTrayEntry.Item("退出", ::exitApplication))
                        },
                    )
                } else {
                    Tray(
                        icon = trayIcon,
                        tooltip = tooltip,
                        onAction = ::showStatusCabin,
                        menu = {
                            Item(text = "打开状态舱", onClick = ::showStatusCabin)
                            if (unlocked) {
                                Item(
                                    text = "锁定保险库",
                                    onClick = {
                                        session.lock()
                                        unlocked = false
                                        showStatusCabin()
                                    },
                                )
                            }
                            Separator()
                            Item(text = "退出", onClick = ::exitApplication)
                        },
                    )
                }
            }

            Window(
                onCloseRequest = {
                    if (hideToTray) {
                        if (UiPrefs.consumeFirstTrayHideToast()) {
                            // 首次关闭：先留窗显示 snackbar，再在 onTrayHideNoticeShown 里真正隐藏。
                            // Keep window visible long enough for the snackbar, then hide.
                            trayHideNotice = "已隐藏到托盘，扩展仍可用；退出请用托盘菜单。"
                        } else {
                            windowVisible = false
                        }
                    } else {
                        exitApplication()
                    }
                },
                visible = windowVisible,
                title = when (shellMode) {
                    DesktopShellMode.StatusCabin -> "内网密码填充 · 状态舱"
                    DesktopShellMode.FullSettings -> "内网密码填充 · 完整设置"
                },
                icon = windowIcon,
                state = windowState,
            ) {
                App(
                    session = session,
                    unlocked = unlocked,
                    onUnlockedChange = { unlocked = it },
                    bridgeStatus = bridgeStatus,
                    nativeHostDetail = hostStatus.detail,
                    nativeHostPath = hostStatus.hostPath,
                    nativeHostRegistered = hostStatus.registered,
                    nativeHostAutoRegisterError = autoRegister.takeUnless { it.ok }?.message,
                    showFirstRunChecklist = showFirstRunChecklist,
                    onDismissFirstRunChecklist = {
                        UiPrefs.dismissFirstRunChecklist()
                        showFirstRunChecklist = false
                    },
                    trayHideNotice = trayHideNotice,
                    onTrayHideNoticeShown = {
                        trayHideNotice = null
                        windowVisible = false
                    },
                    onRegisterNativeHost = {
                        val result = NativeHostRegistrar.register()
                        applyHostRefresh()
                        if (result.ok) Result.success(result.message) else Result.failure(IllegalStateException(result.message))
                    },
                    onUnregisterNativeHost = {
                        val result = NativeHostRegistrar.unregister()
                        applyHostRefresh()
                        if (result.ok) Result.success(result.message) else Result.failure(IllegalStateException(result.message))
                    },
                    onQuit = ::exitApplication,
                    shellMode = shellMode,
                    onShellModeChange = { mode -> shellMode = mode },
                )
            }
        }
    } finally {
        loopback.getOrNull()?.stop()
    }
}
