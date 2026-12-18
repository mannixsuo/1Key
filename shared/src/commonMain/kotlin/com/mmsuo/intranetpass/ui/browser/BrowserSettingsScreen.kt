package com.mmsuo.intranetpass.ui.browser

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Full-settings「浏览器」section: Native Messaging notes and manual re-register.
 * Replaces the former standalone sidebar「扩展」item (browser-first P0).
 */
@Composable
fun BrowserSettingsScreen(
    nativeHostDetail: String,
    nativeHostPath: String?,
    onRegisterNativeHost: () -> Result<String>,
    onUnregisterNativeHost: () -> Result<String>,
) {
    var detail by remember(nativeHostDetail) { mutableStateOf(nativeHostDetail) }
    var notice by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text("浏览器", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("扩展通过 Native Messaging（com.mmsuo.intranetpass）查询本机保险库。宿主就是本桌面应用，无需再启动第二个进程。请先在状态舱解锁，再在浏览器中加载扩展。")
        Spacer(Modifier.height(8.dp))
        Text(
            "每次启动会自动为当前用户注册；Windows 清单指向本程序，Linux / macOS 指向同目录短跳板（再 exec 本程序 --native-messaging）。失败时可在此手动重试。",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(16.dp))
        Text(detail)
        if (!nativeHostPath.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("注册路径：$nativeHostPath", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                onRegisterNativeHost()
                    .onSuccess {
                        notice = it
                        error = null
                        detail = it
                    }
                    .onFailure {
                        error = it.message ?: "注册失败"
                        notice = null
                    }
            },
        ) {
            Text("为当前用户注册 Native Messaging（备用）")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                onUnregisterNativeHost()
                    .onSuccess {
                        notice = it
                        error = null
                        detail = it
                    }
                    .onFailure {
                        error = it.message ?: "卸载注册失败"
                        notice = null
                    }
            },
        ) {
            Text("移除当前用户注册")
        }
        if (notice != null) {
            Spacer(Modifier.height(12.dp))
            Text(notice!!)
        }
        if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(error!!, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(24.dp))
        Text("加载扩展", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text("安装包内的 extensions/chromium 用于 Chrome 与 Edge；extensions/firefox 用于 Firefox。默认扩展 ID：Chrome / Edge 为 gnknchkoacddibpoppnalfhlbnlbhaon，Firefox 为 intranetpass@mmsuo。若浏览器显示了不同 ID，设置 CHROME_EXTENSION_ID 后重新注册。")
        Spacer(Modifier.height(8.dp))
        Text("完整安装与填充步骤见安装包中的 docs/install.md，或仓库 docs/install.md。")
    }
}
