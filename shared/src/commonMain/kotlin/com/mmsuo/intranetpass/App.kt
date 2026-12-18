package com.mmsuo.intranetpass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    nativeHostAutoRegisterError: String? = null,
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
        val snackbarHostState = remember { SnackbarHostState() }
        LaunchedEffect(nativeHostAutoRegisterError) {
            val message = nativeHostAutoRegisterError ?: return@LaunchedEffect
            snackbarHostState.showSnackbar("Native Messaging 自动注册失败：$message")
        }
        Box(modifier = Modifier.fillMaxSize()) {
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
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            )
        }
    }
}
