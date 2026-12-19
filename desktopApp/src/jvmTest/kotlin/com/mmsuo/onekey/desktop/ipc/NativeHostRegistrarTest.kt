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
    fun windowsLocateHostPrefersPackagedHelperBesideDesktopExe() {
        val root = Files.createTempDirectory("1key-nm-exe")
        val exe = root.resolve(NativeHostRegistrar.APP_FILE_WINDOWS)
        val helper = root.resolve(NativeHostRegistrar.HOST_FILE_WINDOWS)
        Files.writeString(exe, "stub")
        Files.writeString(helper, "stub")
        Files.writeString(root.resolve(NativeHostRegistrar.HOST_DEV_WINDOWS), "@echo off")

        val found = NativeHostRegistrar.locateHost(
            osName = "Windows 11",
            env = { null },
            userHome = root.toString(),
            userDir = root.toString(),
            appPath = exe.toString(),
            processCommand = null,
        )
        assertEquals(helper.toAbsolutePath().normalize(), found?.toAbsolutePath()?.normalize())
    }

    @Test
    fun windowsLocateHostDoesNotReturnDesktopExe() {
        val root = Files.createTempDirectory("1key-nm-no-helper")
        val exe = root.resolve(NativeHostRegistrar.APP_FILE_WINDOWS)
        Files.writeString(exe, "stub")

        val found = NativeHostRegistrar.locateHost(
            osName = "Windows 11",
            env = { null },
            userHome = root.resolve("home").toString(),
            userDir = root.resolve("cwd").toString(),
            appPath = exe.toString(),
            processCommand = exe,
        )
        assertNull(found)
    }

    @Test
    fun windowsLocateHostFindsHelperBesideRuntimeJava() {
        val root = Files.createTempDirectory("1key-nm-jlink")
        val helper = root.resolve(NativeHostRegistrar.HOST_FILE_WINDOWS)
        Files.writeString(helper, "stub")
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
        assertEquals(helper.toAbsolutePath().normalize(), found?.toAbsolutePath()?.normalize())
    }

    @Test
    fun windowsRegisterWritesJvmLauncherWhenNoHelper() {
        val root = Files.createTempDirectory("1key-nm-jvm")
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
        val bat = appData.resolve("1Key")
            .resolve("native-messaging")
            .resolve(NativeHostRegistrar.HOST_DEV_WINDOWS)
        assertTrue(Files.isRegularFile(bat))
        assertEquals(bat.toAbsolutePath().normalize().toString(), result.hostPath)
        val batText = Files.readString(bat)
        val argsText = Files.readString(
            appData.resolve("1Key")
                .resolve("native-messaging")
                .resolve(NativeHostRegistrar.HOST_DEV_WINDOWS_ARGS),
        )
        assertTrue(batText.contains("java.exe"))
        assertTrue(batText.contains(NativeHostRegistrar.HOST_DEV_WINDOWS_ARGS))
        assertFalse(batText.contains("set /p"))
        assertTrue(argsText.contains(NativeHostRegistrar.BROWSER_SUPPORT_MAIN_CLASS))
        assertFalse(batText.contains("--native-messaging"))
    }

    @Test
    fun registerFailsWithClearMessageWhenHostImpossible() {
        val root = Files.createTempDirectory("1key-nm-miss")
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
    fun linuxLocateHostPrefersHelperBesideApp() {
        val root = Files.createTempDirectory("1key-nm-unix")
        val bin = root.resolve("bin")
        Files.createDirectories(bin)
        val app = bin.resolve(NativeHostRegistrar.APP_FILE_UNIX)
        val helper = bin.resolve(NativeHostRegistrar.HOST_FILE_UNIX)
        Files.writeString(app, "#!/bin/sh\n")
        Files.writeString(helper, "#!/bin/sh\n")

        val found = NativeHostRegistrar.locateHost(
            osName = "Linux",
            env = { null },
            userHome = root.toString(),
            userDir = root.toString(),
            appPath = app.toString(),
            processCommand = null,
        )
        assertEquals(helper.toAbsolutePath().normalize(), found?.toAbsolutePath()?.normalize())
    }

    @Test
    fun chromeManifestPointsAtGivenHostPath() {
        val host = Path.of("C:", "Apps", "1Key-BrowserSupport.exe")
        val json = NativeHostRegistrar.chromeManifestJson(host, "abc123", "Windows 11")
        assertTrue(json.contains("\"path\":"))
        assertTrue(json.contains("1Key-BrowserSupport.exe"))
        assertTrue(json.contains("chrome-extension://abc123/"))
        assertFalse(json.contains("1Key.exe"))
    }

    @Test
    fun windowsStatusUsesRegistryNotManifestFileAlone() {
        val home = Files.createTempDirectory("1key-nm-home")
        val dataDir = home.resolve("AppData").resolve("Roaming").resolve("1Key")
        Files.createDirectories(dataDir.resolve("native-messaging"))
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
                    1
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
        val home = Files.createTempDirectory("1key-nm-home-ok")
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
