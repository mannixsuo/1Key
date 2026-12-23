package com.mmsuo.intranetpass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mmsuo.intranetpass.ipc.BridgeStatus
import com.mmsuo.intranetpass.ui.AppShell
import com.mmsuo.intranetpass.ui.DesktopShellMode
import com.mmsuo.intranetpass.ui.defaultVaultStore
import com.mmsuo.intranetpass.ui.theme.AppTheme
import com.mmsuo.intranetpass.vault.VaultSession

@Composable
fun App(
    session: VaultSession? = null,
    unlocked: Boolean = false,
    onUnlockedChange: (Boolean) -> Unit = {},
    bridgeStatus: BridgeStatus = BridgeStatus.skeleton(),
    nativeHostDetail: String = "Native Messaging 宿主尚未注册",
    nativeHostPath: String? = null,
    nativeHostRegistered: Boolean = false,
    nativeHostAutoRegisterError: String? = null,
    showFirstRunChecklist: Boolean = false,
    onDismissFirstRunChecklist: () -> Unit = {},
    trayHideNotice: String? = null,
    onTrayHideNoticeShown: () -> Unit = {},
    onRegisterNativeHost: () -> Result<String> = {
        Result.failure(IllegalStateException("当前入口未接入宿主注册"))
    },
    onUnregisterNativeHost: () -> Result<String> = {
        Result.failure(IllegalStateException("当前入口未接入宿主注册"))
    },
    onQuit: () -> Unit = {},
    launchAtLoginEnabled: Boolean = false,
    onLaunchAtLoginChange: (Boolean) -> Result<String> = {
        Result.failure(IllegalStateException("当前入口未接入登录启动"))
    },
    shellMode: DesktopShellMode = DesktopShellMode.StatusCabin,
    onShellModeChange: (DesktopShellMode) -> Unit = {},
) {
    val vaultSession = session ?: remember { VaultSession(defaultVaultStore()) }

    AppTheme {
        val snackbarHostState = remember { SnackbarHostState() }
        LaunchedEffect(nativeHostAutoRegisterError) {
            val message = nativeHostAutoRegisterError ?: return@LaunchedEffect
            snackbarHostState.showSnackbar("Native Messaging 自动注册失败：$message")
        }
        LaunchedEffect(trayHideNotice) {
            val message = trayHideNotice ?: return@LaunchedEffect
            snackbarHostState.showSnackbar(message)
            onTrayHideNoticeShown()
        }
        Box(modifier = Modifier.fillMaxSize()) {
            AppShell(
                session = vaultSession,
                unlocked = unlocked,
                onUnlockedChange = onUnlockedChange,
                bridgeStatus = bridgeStatus,
                nativeHostDetail = nativeHostDetail,
                nativeHostPath = nativeHostPath,
                nativeHostRegistered = nativeHostRegistered,
                showFirstRunChecklist = showFirstRunChecklist,
                onDismissFirstRunChecklist = onDismissFirstRunChecklist,
                onRegisterNativeHost = onRegisterNativeHost,
                onUnregisterNativeHost = onUnregisterNativeHost,
                onQuit = onQuit,
                launchAtLoginEnabled = launchAtLoginEnabled,
                onLaunchAtLoginChange = onLaunchAtLoginChange,
                shellMode = shellMode,
                onShellModeChange = onShellModeChange,
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            )
        }
    }
}
