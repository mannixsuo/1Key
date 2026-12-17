package com.mmsuo.intranetpass.ui.importexport

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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

@Composable
fun ImportExportScreen() {
    var notice by remember { mutableStateOf("导入导出将在保险库加密完成后提供。") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
    ) {
        Text("导入 / 导出", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("计划支持加密备份；明文 JSON 仅在解锁后可选导出。")
        Spacer(Modifier.height(16.dp))
        Button(onClick = { notice = "导出尚未实现：需要先完成加密保险库。" }) {
            Text("导出加密备份")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { notice = "导入尚未实现：需要先完成加密保险库。" }) {
            Text("导入备份")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { notice = "明文 JSON 导出尚未实现，且仅允许在解锁后进行。" }) {
            Text("导出 JSON（需已解锁）")
        }
        Spacer(Modifier.height(16.dp))
        Text(notice, style = MaterialTheme.typography.bodyMedium)
    }
}
