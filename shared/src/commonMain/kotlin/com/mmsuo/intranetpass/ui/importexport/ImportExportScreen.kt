package com.mmsuo.intranetpass.ui.importexport

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mmsuo.intranetpass.ui.DesktopFiles

@Composable
fun ImportExportScreen(
    usedEmptyMasterPassword: Boolean,
    onExportEncrypted: (String) -> Result<Unit>,
    onImportEncrypted: (path: String, backupPassword: String?) -> Result<Unit>,
    onExportPlainJson: (String) -> Result<Unit>,
    onImportPlainJson: (String) -> Result<Unit>,
) {
    var notice by remember { mutableStateOf("加密备份可在解锁后往返导入。明文 JSON 仅在解锁后可选导出。") }
    var confirmPlainExport by remember { mutableStateOf(false) }
    var confirmPlainImport by remember { mutableStateOf(false) }
    var pendingBackupPath by remember { mutableStateOf<String?>(null) }
    val backupPasswordState = rememberTextFieldState()

    fun exportEncrypted() {
        val path = DesktopFiles.pickSave(
            title = "导出加密备份",
            suggestedName = "intranet-pass-backup.ipbak",
            extensions = listOf("ipbak", "ipvault"),
        )
        if (path == null) {
            notice = "已取消导出。"
            return
        }
        onExportEncrypted(path)
            .onSuccess { notice = "已导出加密备份：$path" }
            .onFailure { notice = it.message ?: "导出加密备份失败" }
    }

    fun importEncrypted(path: String, backupPassword: String?) {
        onImportEncrypted(path, backupPassword)
            .onSuccess {
                pendingBackupPath = null
                notice = "已导入加密备份并写回当前保险库。"
            }
            .onFailure {
                pendingBackupPath = path
                notice = it.message ?: "导入失败。如备份使用了不同主密码，请输入备份主密码。"
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
    ) {
        Text("导入 / 导出", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("加密备份使用与保险库相同的 AES-GCM 格式。明文 JSON 会写出全部密码，仅允许在已解锁时操作。")
        if (usedEmptyMasterPassword) {
            Spacer(Modifier.height(8.dp))
            Text(
                "当前保险库使用空主密码路径：加密备份同样可被任何能打开本机的人解开。",
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { exportEncrypted() }) {
            Text("导出加密备份")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                val path = DesktopFiles.pickOpen(
                    title = "导入加密备份",
                    extensions = listOf("ipbak", "ipvault"),
                )
                if (path == null) {
                    notice = "已取消导入。"
                } else {
                    importEncrypted(path, backupPassword = null)
                }
            },
        ) {
            Text("导入加密备份")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { confirmPlainExport = true }) {
            Text("导出明文 JSON（需已解锁）")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { confirmPlainImport = true }) {
            Text("导入明文 JSON（需已解锁）")
        }
        Spacer(Modifier.height(16.dp))
        Text(notice, style = MaterialTheme.typography.bodyMedium)
    }

    if (confirmPlainExport) {
        AlertDialog(
            onDismissRequest = { confirmPlainExport = false },
            title = { Text("导出明文 JSON？") },
            text = { Text("文件将包含全部用户名和密码，未加密。仅在受控环境中保存，不要发送到网络。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmPlainExport = false
                        val path = DesktopFiles.pickSave(
                            title = "导出明文 JSON",
                            suggestedName = "intranet-pass-plaintext.json",
                            extensions = listOf("json"),
                        )
                        if (path == null) {
                            notice = "已取消明文导出。"
                        } else {
                            onExportPlainJson(path)
                                .onSuccess { notice = "已导出明文 JSON：$path" }
                                .onFailure { notice = it.message ?: "明文导出失败" }
                        }
                    },
                ) { Text("仍要导出") }
            },
            dismissButton = {
                TextButton(onClick = { confirmPlainExport = false }) { Text("返回") }
            },
        )
    }

    if (confirmPlainImport) {
        AlertDialog(
            onDismissRequest = { confirmPlainImport = false },
            title = { Text("导入明文 JSON？") },
            text = { Text("导入会用文件中的凭据和白名单替换当前保险库内容。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmPlainImport = false
                        val path = DesktopFiles.pickOpen(
                            title = "导入明文 JSON",
                            extensions = listOf("json"),
                        )
                        if (path == null) {
                            notice = "已取消明文导入。"
                        } else {
                            onImportPlainJson(path)
                                .onSuccess { notice = "已导入明文 JSON 并写回加密保险库。" }
                                .onFailure { notice = it.message ?: "明文导入失败" }
                        }
                    },
                ) { Text("替换并导入") }
            },
            dismissButton = {
                TextButton(onClick = { confirmPlainImport = false }) { Text("返回") }
            },
        )
    }

    val backupPath = pendingBackupPath
    if (backupPath != null) {
        AlertDialog(
            onDismissRequest = { pendingBackupPath = null },
            title = { Text("输入备份主密码") },
            text = {
                Column {
                    Text("当前主密码未能解开该备份。请输入导出该备份时使用的主密码。空主密码请留空。")
                    Spacer(Modifier.height(12.dp))
                    OutlinedSecureTextField(
                        state = backupPasswordState,
                        label = { Text("备份主密码") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        importEncrypted(backupPath, backupPasswordState.text.toString())
                    },
                ) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingBackupPath = null }) { Text("取消") }
            },
        )
    }
}
