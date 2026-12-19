package com.mmsuo.onekey.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeProtocol
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeHostRegistrarTest {
    @Test
    fun windowsLocateHostPrefersPackagedDesktopExe() {
        val root = Files.createTempDirectory("intranet-pass-nm-exe")
        val exe = root.resolve(NativeHostRegistrar.APP_FILE_WINDOWS)
        Files.writeString(exe, "stub")
        // Legacy bat must not win over the desktop exe next to jpackage.app-path.
        Files.writeString(root.resolve(NativeHostRegistrar.HOST_TRAMPOLINE_WINDOWS_DEV), "@echo off")

        val found = NativeHostRegistrar.locateHost(
            osName = "Windows 11",
            env = { null },
            userHome = root.toString(),
            userDir = root.toString(),
            appPath = exe.toString(),
            processCommand = null,
        )
        assertEquals(exe.toAbsolutePath().normalize(), found?.toAbsolutePath()?.normalize())
    }

    @Test
    fun windowsLocateHostUsesProcessExeWhenJpackagePathMissing() {
        val root = Files.createTempDirectory("intranet-pass-nm-process")
        val exe = root.resolve(NativeHostRegistrar.APP_FILE_WINDOWS)
        Files.writeString(exe, "stub")

        val found = NativeHostRegistrar.locateHost(
            osName = "Windows 11",
            env = { null },
            userHome = root.resolve("home").toString(),
            userDir = root.resolve("cwd").toString(),
            appPath = null,
            processCommand = exe,
        )
        assertEquals(exe.toAbsolutePath().normalize(), found?.toAbsolutePath()?.normalize())
    }

    @Test
    fun windowsLocateHostFindsExeBesideRuntimeJava() {
        val root = Files.createTempDirectory("intranet-pass-nm-jlink")
        val exe = root.resolve(NativeHostRegistrar.APP_FILE_WINDOWS)
        Files.writeString(exe, "stub")
        val java = root.resolve("runtime").resolve("bin").resolve("java.exe")
        Files.createDirectories(java.parent)
        Files.writeString(java, "stub")

        val found = NativeHostRegistrar.locateHost(
            osName = "Windows 10",
            env = { null },
            userHome = root.resolve("home").toString(),
            userDir = root.resolve("cwd").toString(),
            appPath = null,
            processCommand = java,
        )
        assertEquals(exe.toAbsolutePath().normalize(), found?.toAbsolutePath()?.normalize())
    }

    @Test
    fun windowsRegisterWritesJvmTrampolineWhenNoExe() {
        val root = Files.createTempDirectory("intranet-pass-nm-jvm")
        val home = root.resolve("home")
        val javaHome = root.resolve("jdk")
        val javaBin = javaHome.resolve("bin").resolve("java.exe")
        Files.createDirectories(javaBin.parent)
        Files.writeString(javaBin, "stub")
        val appData = home.resolve("AppData").resolve("Roaming")
        Files.createDirectories(appData)

        val result = NativeHostRegistrar.register(
            osName = "Windows 11",
            env = { key ->
                when (key) {
                    "APPDATA" -> appData.toString()
                    else -> null
                }
            },
            userHome = home.toString(),
            userDir = root.resolve("cwd").toString(),
            appPath = null,
            processCommand = javaBin,
            javaHome = javaHome.toString(),
            classPath = root.resolve("app.jar").toString(),
            runCommand = { 0 },
        )

        assertTrue(result.ok, result.message)
        val bat = appData.resolve("IntranetPasswordAutofill")
            .resolve("native-messaging")
            .resolve(NativeHostRegistrar.HOST_TRAMPOLINE_WINDOWS_DEV)
        assertTrue(Files.isRegularFile(bat))
        assertEquals(bat.toAbsolutePath().normalize().toString(), result.hostPath)
        val batText = Files.readString(bat)
        assertTrue(batText.contains(NativeHostRegistrar.DESKTOP_MAIN_CLASS))
        assertTrue(batText.contains(NativeMessagingLaunch.FLAG))
        assertTrue(batText.contains("java.exe"))
    }

    @Test
    fun registerFailsWithClearMessageWhenHostImpossible() {
        val root = Files.createTempDirectory("intranet-pass-nm-miss")
        val result = NativeHostRegistrar.register(
            osName = "Windows 11",
            env = { null },
            userHome = root.toString(),
            userDir = root.toString(),
            appPath = null,
            processCommand = null,
            javaHome = null,
            classPath = null,
            runCommand = { 0 },
        )
        assertFalse(result.ok)
        assertEquals(NativeHostRegistrar.HOST_NOT_FOUND_MESSAGE, result.message)
        assertNull(result.hostPath)
    }

    @Test
    fun linuxLocateHostPrefersTrampolineBesideApp() {
        val root = Files.createTempDirectory("intranet-pass-nm-unix")
        val bin = root.resolve("bin")
        Files.createDirectories(bin)
        val app = bin.resolve(NativeHostRegistrar.APP_FILE_UNIX)
        val trampoline = bin.resolve(NativeHostRegistrar.HOST_TRAMPOLINE_UNIX)
        Files.writeString(app, "#!/bin/sh\n")
        Files.writeString(trampoline, "#!/bin/sh\nexec \"\$DIR/IntranetPasswordAutofill\" --native-messaging\n")

        val found = NativeHostRegistrar.locateHost(
            osName = "Linux",
            env = { null },
            userHome = root.toString(),
            userDir = root.toString(),
            appPath = app.toString(),
            processCommand = null,
        )
        assertEquals(trampoline.toAbsolutePath().normalize(), found?.toAbsolutePath()?.normalize())
    }

    @Test
    fun chromeManifestPointsAtGivenHostPath() {
        val host = Path.of("C:", "Apps", "IntranetPasswordAutofill.exe")
        val json = NativeHostRegistrar.chromeManifestJson(host, "abc123", "Windows 11")
        assertTrue(json.contains("\"path\":"))
        assertTrue(json.contains("IntranetPasswordAutofill.exe"))
        assertTrue(json.contains("chrome-extension://abc123/"))
        assertFalse(json.contains("intranetpass-nmh.bat"))
    }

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
