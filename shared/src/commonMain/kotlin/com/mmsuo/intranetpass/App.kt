package com.mmsuo.intranetpass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mmsuo.intranetpass.crypto.SkeletonVaultCrypto
import com.mmsuo.intranetpass.ui.AppShell
import com.mmsuo.intranetpass.ui.theme.AppTheme
import com.mmsuo.intranetpass.vault.VaultSession

@Composable
fun App() {
    val session = remember { VaultSession(SkeletonVaultCrypto()) }
    var unlocked by remember { mutableStateOf(false) }

    AppTheme {
        AppShell(
            session = session,
            unlocked = unlocked,
            onUnlockedChange = { unlocked = it },
        )
    }
}
