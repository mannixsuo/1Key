package com.mmsuo.intranetpass.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mmsuo.intranetpass.ipc.BridgeStatus
import com.mmsuo.intranetpass.ui.credentials.CredentialsScreen
import com.mmsuo.intranetpass.ui.extensions.ExtensionsScreen
import com.mmsuo.intranetpass.ui.importexport.ImportExportScreen
import com.mmsuo.intranetpass.ui.unlock.UnlockScreen
import com.mmsuo.intranetpass.vault.VaultSession

@Composable
fun AppShell(
    session: VaultSession,
    unlocked: Boolean,
    onUnlockedChange: (Boolean) -> Unit,
    bridgeStatus: BridgeStatus = BridgeStatus.skeleton(),
    nativeHostDetail: String = "Native Messaging 宿主尚未注册",
    nativeHostPath: String? = null,
    nativeHostRegistered: Boolean = false,
    showFirstRunChecklist: Boolean = false,
    onDismissFirstRunChecklist: () -> Unit = {},
    onRegisterNativeHost: () -> Result<String> = {
        Result.failure(IllegalStateException("当前入口未接入宿主注册"))
    },
    onUnregisterNativeHost: () -> Result<String> = {
        Result.failure(IllegalStateException("当前入口未接入宿主注册"))
    },
) {
    if (!unlocked) {
        UnlockScreen(
            vaultLocation = session.vaultLocation(),
            existingEmptyMasterPassword = session.vaultUsesEmptyMasterPassword(),
            vaultExists = session.vaultExists(),
            onUnlock = { password ->
                session.unlock(password).onSuccess { onUnlockedChange(true) }
            },
        )
        return
    }

    var screen by remember { mutableStateOf(AppScreen.Credentials) }
    var revision by remember { mutableIntStateOf(0) }
    val bridge = bridgeStatus
    val credentials = session.listCredentials()
    val checklistVisible = showFirstRunChecklist &&
        (credentials.isEmpty() || !nativeHostRegistered)

    fun bump() {
        revision += 1
    }

    Scaffold(
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                val lockLabel = if (unlocked) "已解锁" else "已锁定"
                val hostLabel = if (bridge.nativeMessagingReady) "宿主已注册" else "宿主未注册"
                Text(
                    text = "桥接：${bridge.detail}  ·  $hostLabel  ·  保险库$lockLabel  ·  ${session.vaultLocation()}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        },
    ) { padding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            NavigationRail(
                modifier = Modifier.fillMaxHeight(),
                header = {
                    TextButton(
                        onClick = {
                            session.lock()
                            onUnlockedChange(false)
                        },
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text("锁定")
                    }
                },
            ) {
                AppScreen.entries.forEach { item ->
                    NavigationRailItem(
                        selected = screen == item,
                        onClick = { screen = item },
                        icon = {
                            Text(
                                text = when (item) {
                                    AppScreen.Credentials -> "凭据"
                                    AppScreen.ImportExport -> "备份"
                                    AppScreen.Extensions -> "扩展"
                                },
                            )
                        },
                        label = { Text(item.label) },
                        alwaysShowLabel = true,
                    )
                }
            }

            Surface(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (screen) {
                    AppScreen.Credentials -> CredentialsScreen(
                        credentials = credentials,
                        revision = revision,
                        nativeHostRegistered = nativeHostRegistered,
                        showFirstRunChecklist = checklistVisible,
                        onDismissFirstRunChecklist = onDismissFirstRunChecklist,
                        onOpenExtensions = { screen = AppScreen.Extensions },
                        onSave = {
                            session.upsertCredential(it).also { bump() }
                        },
                        onDelete = {
                            session.deleteCredential(it).also { bump() }
                        },
                    )
                    AppScreen.ImportExport -> ImportExportScreen(
                        usedEmptyMasterPassword = session.usedEmptyMasterPassword,
                        onExportEncrypted = { session.exportEncryptedBackup(it) },
                        onImportEncrypted = { path, backupPassword ->
                            session.importEncryptedBackup(path, backupPassword).also { bump() }
                        },
                        onExportPlainJson = { session.exportPlainJson(it) },
                        onImportPlainJson = { path ->
                            session.importPlainJson(path).also { bump() }
                        },
                    )
                    AppScreen.Extensions -> ExtensionsScreen(
                        nativeHostDetail = nativeHostDetail,
                        nativeHostPath = nativeHostPath,
                        onRegisterNativeHost = onRegisterNativeHost,
                        onUnregisterNativeHost = onUnregisterNativeHost,
                    )
                }
            }
        }
    }
}
