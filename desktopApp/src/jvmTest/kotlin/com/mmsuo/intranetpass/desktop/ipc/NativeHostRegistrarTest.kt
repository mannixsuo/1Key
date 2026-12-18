package com.mmsuo.intranetpass.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeProtocol
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeHostRegistrarTest {
    @Test
    fun windowsStatusUsesRegistryNotManifestFileAlone() {
        val home = Files.createTempDirectory("intranet-pass-nm-home")
        val dataDir = home.resolve("AppData").resolve("Roaming").resolve("IntranetPasswordAutofill")
        Files.createDirectories(dataDir.resolve("native-messaging"))
        // Manifest on disk alone must not count as registered on Windows.
        Files.writeString(
            dataDir.resolve("native-messaging").resolve("${BridgeProtocol.HOST_NAME}.chrome.json"),
            "{}",
        )

        val queried = mutableListOf<String>()
        val status = NativeHostRegistrar.status(
            osName = "Windows 11",
            env = { key ->
                when (key) {
                    "APPDATA" -> dataDir.parent.parent.toString()
                    else -> null
                }
            },
            userHome = home.toString(),
            userDir = home.toString(),
            appPath = null,
            runCommand = { command ->
                if (command.getOrNull(0) == "reg" && command.getOrNull(1) == "query") {
                    queried += command[2]
                    1 // not found
                } else {
                    1
                }
            },
        )

        assertFalse(status.registered)
        assertTrue(queried.any { it.contains("HKCU\\Software\\Google\\Chrome\\NativeMessagingHosts") })
    }

    @Test
    fun windowsStatusRegisteredWhenAnyHkcuKeyExists() {
        val home = Files.createTempDirectory("intranet-pass-nm-home-ok")
        val status = NativeHostRegistrar.status(
            osName = "Windows 10",
            env = { null },
            userHome = home.toString(),
            userDir = home.toString(),
            appPath = null,
            runCommand = { command ->
                if (command.getOrNull(0) == "reg" &&
                    command.getOrNull(1) == "query" &&
                    command.getOrNull(2)?.contains("Microsoft\\Edge") == true
                ) {
                    0
                } else {
                    1
                }
            },
        )
        assertTrue(status.registered)
    }

    @Test
    fun windowsRegistryKeysCoverChromeEdgeChromiumFirefox() {
        val keys = NativeHostRegistrar.windowsRegistryKeys()
        assertTrue(keys.any { it.contains("Google\\Chrome") })
        assertTrue(keys.any { it.contains("Microsoft\\Edge") })
        assertTrue(keys.any { it.contains("Chromium") })
        assertTrue(keys.any { it.contains("Mozilla") })
        assertTrue(keys.all { it.endsWith(BridgeProtocol.HOST_NAME) })
    }
}
