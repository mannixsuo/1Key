package com.mmsuo.intranetpass.ui.credentials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mmsuo.intranetpass.vault.Credential
import com.mmsuo.intranetpass.whitelist.HostMatcher
import kotlin.random.Random

@Composable
fun CredentialsScreen(
    credentials: List<Credential>,
    revision: Int,
    onSave: (Credential) -> Result<Unit>,
    onDelete: (String) -> Result<Unit>,
) {
    var editingId by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    val passwordState = rememberTextFieldState()
    var error by remember { mutableStateOf<String?>(null) }
    // revision forces recomposition after session mutations
    @Suppress("UNUSED_VARIABLE")
    val unused = revision

    fun resetForm() {
        editingId = null
        title = ""
        host = ""
        username = ""
        passwordState.edit { replace(0, length, "") }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text("凭据", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("只保存用户名和密码。按站点 host 精确匹配，稍后由扩展在点击图标后读取。保存后写入加密保险库。")
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("名称") },
            singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("站点 host") },
            singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("用户名") },
            singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedSecureTextField(
            state = passwordState,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("密码") },
        )
        Spacer(Modifier.height(12.dp))
        Row {
            Button(
                onClick = {
                    val normalized = HostMatcher.normalize(host)
                    when {
                        title.isBlank() -> error = "请填写名称"
                        normalized == null -> error = "host 无效"
                        username.isBlank() -> error = "请填写用户名"
                        passwordState.text.isBlank() -> error = "请填写密码"
                        else -> {
                            onSave(
                                Credential(
                                    id = editingId ?: "cred-${Random.nextLong().toString(16)}",
                                    title = title.trim(),
                                    host = normalized,
                                    username = username.trim(),
                                    password = passwordState.text.toString(),
                                ),
                            ).onSuccess {
                                error = null
                                resetForm()
                            }.onFailure { failure ->
                                error = failure.message ?: "保存失败"
                            }
                        }
                    }
                },
            ) {
                Text(if (editingId == null) "保存" else "更新")
            }
            if (editingId != null) {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { resetForm(); error = null }) {
                    Text("取消编辑")
                }
            }
        }
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error!!, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(24.dp))
        if (credentials.isEmpty()) {
            Text("还没有凭据。")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                credentials.forEach { item ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium)
                                Text("${item.host} · ${item.username}")
                            }
                            Spacer(Modifier.width(12.dp))
                            OutlinedButton(
                                onClick = {
                                    editingId = item.id
                                    title = item.title
                                    host = item.host
                                    username = item.username
                                    passwordState.edit { replace(0, length, item.password) }
                                    error = null
                                },
                            ) {
                                Text("编辑")
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    onDelete(item.id).onFailure { failure ->
                                        error = failure.message ?: "删除失败"
                                    }
                                    if (editingId == item.id) {
                                        resetForm()
                                    }
                                },
                            ) {
                                Text("删除")
                            }
                        }
                    }
                }
            }
        }
    }
}
