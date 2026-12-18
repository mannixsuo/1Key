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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mmsuo.intranetpass.vault.Credential
import com.mmsuo.intranetpass.whitelist.HostMatcher
import kotlin.random.Random

@Composable
fun CredentialsScreen(
    credentials: List<Credential>,
    revision: Int,
    nativeHostRegistered: Boolean = true,
    showFirstRunChecklist: Boolean = false,
    onDismissFirstRunChecklist: () -> Unit = {},
    onOpenBrowserSettings: () -> Unit = {},
    onSave: (Credential) -> Result<Unit>,
    onDelete: (String) -> Result<Unit>,
) {
    var editingId by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Credential?>(null) }
    var pendingDuplicate by remember { mutableStateOf<Credential?>(null) }
    var focusFormToken by remember { mutableStateOf(0) }
    val titleFocus = remember { FocusRequester() }
    // revision forces recomposition after session mutations
    @Suppress("UNUSED_VARIABLE")
    val unused = revision

    fun resetForm() {
        editingId = null
        title = ""
        host = ""
        username = ""
        password = ""
        passwordVisible = false
        warning = null
        pendingDuplicate = null
    }

    fun focusAddForm() {
        focusFormToken += 1
    }

    LaunchedEffect(focusFormToken) {
        if (focusFormToken > 0) {
            runCatching { titleFocus.requestFocus() }
        }
    }

    fun saveCredential(credential: Credential, allowDuplicateHost: Boolean) {
        val duplicateHost = credentials.any {
            it.host == credential.host && it.id != credential.id
        }
        if (duplicateHost && !allowDuplicateHost) {
            pendingDuplicate = credential
            warning = "已有相同 host「${credential.host}」的凭据（可保存多个账号）。确认仍要保存？"
            return
        }
        onSave(credential)
            .onSuccess {
                error = null
                warning = null
                pendingDuplicate = null
                resetForm()
            }
            .onFailure { failure ->
                error = failure.message ?: "保存失败"
            }
    }

    fun attemptSave() {
        val normalized = HostMatcher.normalize(host)
        when {
            title.isBlank() -> error = "请填写名称"
            normalized == null -> error = "host 无效"
            username.isBlank() -> error = "请填写用户名"
            password.isBlank() -> error = "请填写密码"
            else -> {
                error = null
                saveCredential(
                    Credential(
                        id = editingId ?: "cred-${Random.nextLong().toString(16)}",
                        title = title.trim(),
                        host = normalized,
                        username = username.trim(),
                        password = password,
                    ),
                    allowDuplicateHost = false,
                )
            }
        }
    }

    val query = search.trim().lowercase()
    val filtered = if (query.isEmpty()) {
        credentials
    } else {
        credentials.filter { item ->
            item.title.lowercase().contains(query) ||
                item.host.lowercase().contains(query) ||
                item.username.lowercase().contains(query)
        }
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

        if (showFirstRunChecklist) {
            Spacer(Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("首次使用清单", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text("① 注册宿主${if (nativeHostRegistered) "（已完成）" else ""}")
                    Text("② 浏览器加载扩展")
                    Text("③ 添加凭据")
                    Text("④ 登录页点击扩展图标填充")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "详细步骤见 docs/install.md。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row {
                        if (!nativeHostRegistered) {
                            Button(onClick = onOpenBrowserSettings) {
                                Text("去浏览器设置注册")
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        OutlinedButton(onClick = {
                            focusAddForm()
                            onDismissFirstRunChecklist()
                        }) {
                            Text("去添加凭据")
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = onDismissFirstRunChecklist) {
                            Text("关闭清单")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            modifier = Modifier.fillMaxWidth().focusRequester(titleFocus),
            label = { Text("名称") },
            singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("站点 host") },
            supportingText = { Text("可粘贴 https://host/path，将自动取 host") },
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
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("密码") },
            singleLine = true,
            visualTransformation = if (passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                TextButton(onClick = { passwordVisible = !passwordVisible }) {
                    Text(if (passwordVisible) "隐藏" else "显示")
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        Row {
            Button(onClick = { attemptSave() }) {
                Text(if (editingId == null) "保存" else "更新")
            }
            if (editingId != null) {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = {
                    resetForm()
                    error = null
                }) {
                    Text("取消编辑")
                }
            }
        }
        if (warning != null) {
            Spacer(Modifier.height(8.dp))
            Text(warning!!, color = MaterialTheme.colorScheme.tertiary)
        }
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error!!, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(24.dp))
        if (credentials.isEmpty()) {
            Text("还没有凭据。")
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = { focusAddForm() }) {
                    Text("添加第一条凭据")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onOpenBrowserSettings) {
                    Text("去浏览器设置")
                }
            }
        } else {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("搜索名称 / host / 用户名") },
                singleLine = true,
            )
            Spacer(Modifier.height(12.dp))
            if (filtered.isEmpty()) {
                Text("没有匹配「$search」的凭据。")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filtered.forEach { item ->
                        val sameHostCount = credentials.count { it.host == item.host }
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                                    Text("${item.host} · ${item.username}")
                                    if (sameHostCount > 1) {
                                        Text(
                                            "同 host 共 $sameHostCount 条账号",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.tertiary,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                OutlinedButton(
                                    onClick = {
                                        editingId = item.id
                                        title = item.title
                                        host = item.host
                                        username = item.username
                                        password = item.password
                                        passwordVisible = false
                                        error = null
                                        warning = null
                                        focusAddForm()
                                    },
                                ) {
                                    Text("编辑")
                                }
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(onClick = { pendingDelete = item }) {
                                    Text("删除")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除凭据？") },
            text = { Text("将删除「${target.title}」（${target.host} / ${target.username}）。此操作不可撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(target.id).onFailure { failure ->
                            error = failure.message ?: "删除失败"
                        }
                        if (editingId == target.id) {
                            resetForm()
                        }
                        pendingDelete = null
                    },
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消")
                }
            },
        )
    }

    pendingDuplicate?.let { credential ->
        AlertDialog(
            onDismissRequest = { pendingDuplicate = null },
            title = { Text("重复 host") },
            text = {
                Text("已有 host「${credential.host}」的凭据。可以保存多个账号；确认继续？")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        saveCredential(credential, allowDuplicateHost = true)
                    },
                ) {
                    Text("仍要保存")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingDuplicate = null
                    warning = null
                }) {
                    Text("取消")
                }
            },
        )
    }
}
