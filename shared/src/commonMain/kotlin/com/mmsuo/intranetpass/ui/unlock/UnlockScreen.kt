package com.mmsuo.intranetpass.ui.unlock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 全屏解锁页：布局壳；空主密码确认等逻辑在 [UnlockForm]。 */
@Composable
fun UnlockScreen(
    vaultLocation: String,
    existingEmptyMasterPassword: Boolean?,
    vaultExists: Boolean,
    onUnlock: (String) -> Result<Unit>,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                UnlockForm(
                    vaultLocation = vaultLocation,
                    existingEmptyMasterPassword = existingEmptyMasterPassword,
                    vaultExists = vaultExists,
                    onUnlock = onUnlock,
                    compact = false,
                )
            }
        }
    }
}
