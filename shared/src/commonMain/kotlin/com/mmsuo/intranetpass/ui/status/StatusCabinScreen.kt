package com.mmsuo.intranetpass.ui.status

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mmsuo.intranetpass.ui.unlock.UnlockForm

/**
 * Default desktop window for browser-first P0: lock status, bridge one-liner,
 * unlock / lock, open full settings, quit. Close-to-tray is handled by the window host.
 */
@Composable
fun StatusCabinScreen(
    unlocked: Boolean,
    vaultLocation: String,
    vaultExists: Boolean,
    existingEmptyMasterPassword: Boolean?,
    bridgeOneLiner: String,
    onUnlock: (String) -> Result<Unit>,
    onLock: () -> Unit,
    onOpenSettings: () -> Unit,
    onQuit: () -> Unit,
    launchAtLoginEnabled: Boolean = false,
    onLaunchAtLoginChange: (Boolean) -> Result<String> = {
        Result.failure(IllegalStateException("当前入口未接入登录启动"))
    },
) {
    var launchAtLogin by remember(launchAtLoginEnabled) { mutableStateOf(launchAtLoginEnabled) }
    var launchAtLoginError by remember { mutableStateOf<String?>(null) }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("状态舱", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "日常填密请用浏览器扩展；此处负责解锁与桥接状态。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (unlocked) "保险库：已解锁" else "保险库：已锁定",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "桥接：$bridgeOneLiner",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(8.dp))

                if (!unlocked) {
                    UnlockForm(
                        vaultLocation = vaultLocation,
                        existingEmptyMasterPassword = existingEmptyMasterPassword,
                        vaultExists = vaultExists,
                        onUnlock = onUnlock,
                        compact = true,
                    )
                } else {
                    OutlinedButton(
                        onClick = onLock,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("锁定保险库")
                    }
                }

                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onOpenSettings,
                    enabled = unlocked,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("打开完整设置")
                }
                OutlinedButton(
                    onClick = onQuit,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("退出")
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("登录后自动启动")
                    Switch(
                        checked = launchAtLogin,
                        onCheckedChange = { enabled ->
                            onLaunchAtLoginChange(enabled)
                                .onSuccess {
                                    launchAtLogin = enabled
                                    launchAtLoginError = null
                                }
                                .onFailure {
                                    launchAtLoginError = it.message ?: "设置登录启动失败"
                                }
                        },
                    )
                }
                Text(
                    "启动后进入托盘，保险库保持锁定。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                )
                if (launchAtLoginError != null) {
                    Text(launchAtLoginError!!, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "关闭窗口将隐藏到托盘，扩展仍可用；退出请用此按钮或托盘菜单。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                )
            }
        }
    }
}
