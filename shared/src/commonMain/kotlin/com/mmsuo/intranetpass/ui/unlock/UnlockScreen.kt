package com.mmsuo.intranetpass.ui.unlock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun UnlockScreen(
    vaultLocation: String,
    existingEmptyMasterPassword: Boolean?,
    vaultExists: Boolean,
    onUnlock: (String) -> Result<Unit>,
) {
    val passwordState = rememberTextFieldState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun currentPassword(): String = passwordState.text.toString()

    fun attemptUnlock(password: String) {
        onUnlock(password)
            .onSuccess { error = null }
            .onFailure { failure ->
                error = failure.message ?: "无法解锁：主密码不正确或保险库已损坏"
            }
    }

    fun tryUnlock() {
        error = null
        if (currentPassword().isEmpty()) {
            confirmEmpty = true
            return
        }
        attemptUnlock(currentPassword())
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                Text("解锁保险库", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "本地保管内网站点账号。主密码可以为空，但会显著降低保护强度。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(24.dp))
                OutlinedSecureTextField(
                    state = passwordState,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("主密码") },
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { tryUnlock() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (vaultExists) "解锁" else "创建并解锁")
                }
                if (error != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    buildString {
                        append("保险库文件：")
                        append(vaultLocation)
                        if (existingEmptyMasterPassword == true) {
                            append("。此保险库使用空主密码路径。")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("使用空主密码？") },
            text = {
                Text("空主密码意味着任何能打开本机的人都可以解锁保险库。仅建议在受控内网电脑上使用。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEmpty = false
                        attemptUnlock("")
                    },
                ) {
                    Text("仍要解锁")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) {
                    Text("返回")
                }
            },
        )
    }
}
