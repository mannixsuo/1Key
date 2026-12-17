package com.mmsuo.intranetpass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mmsuo.intranetpass.ipc.BridgeStatus
import com.mmsuo.intranetpass.ui.AppShell
import com.mmsuo.intranetpass.ui.defaultVaultStore
import com.mmsuo.intranetpass.ui.theme.AppTheme
import com.mmsuo.intranetpass.vault.VaultSession

@Composable
fun App(
    session: VaultSession? = null,
    bridgeStatus: BridgeStatus = BridgeStatus.skeleton(),
    nativeHostDetail: String = "Native Messaging 宿主尚未注册",
    nativeHostPath: String? = null,
    onRegisterNativeHost: () -> Result<String> = {
        Result.failure(IllegalStateException("当前入口未接入宿主注册"))
    },
    onUnregisterNativeHost: () -> Result<String> = {
        Result.failure(IllegalStateException("当前入口未接入宿主注册"))
    },
) {
    val vaultSession = session ?: remember { VaultSession(defaultVaultStore()) }
    var unlocked by remember { mutableStateOf(false) }

    AppTheme {
        AppShell(
            session = vaultSession,
            unlocked = unlocked,
            onUnlockedChange = { unlocked = it },
            bridgeStatus = bridgeStatus,
            nativeHostDetail = nativeHostDetail,
            nativeHostPath = nativeHostPath,
            onRegisterNativeHost = onRegisterNativeHost,
            onUnregisterNativeHost = onUnregisterNativeHost,
        )
    }
}
