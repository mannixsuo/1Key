package com.mmsuo.onekey.desktop

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LaunchAtLoginTest {
    @Test
    fun windowsCommandQuotesPathAndAddsFlag() {
        val exe = Files.createTempFile("1Key", ".exe")
        val command = LaunchAtLogin.windowsCommand(exe)
        assertTrue(command.startsWith("\""))
        assertTrue(command.endsWith("\" ${LaunchAtLogin.ARG}"))
        assertTrue(command.contains(exe.toAbsolutePath().normalize().toString().replace("/", "\\")))
    }

    @Test
    fun linuxAndMacEntriesRoundTripInTempHome() {
        val home = Files.createTempDirectory("1key-login-home")
        val exe = home.resolve("1Key")
        Files.writeString(exe, "stub")

        val linuxOn = LaunchAtLogin.setEnabled(true, "Linux", home.toString(), exe)
        assertTrue(linuxOn.isSuccess)
        assertTrue(LaunchAtLogin.isEnabled("Linux", home.toString()))
        val desktop = Files.readString(home.resolve(".config/autostart/1key.desktop"))
        assertTrue(desktop.contains(LaunchAtLogin.ARG))
        assertTrue(LaunchAtLogin.setEnabled(false, "Linux", home.toString(), exe).isSuccess)
        assertFalse(LaunchAtLogin.isEnabled("Linux", home.toString()))

        val macOn = LaunchAtLogin.setEnabled(true, "Mac OS X", home.toString(), exe)
        assertTrue(macOn.isSuccess)
        assertTrue(LaunchAtLogin.isEnabled("Mac OS X", home.toString()))
        val plist = Files.readString(home.resolve("Library/LaunchAgents/com.mmsuo.onekey.plist"))
        assertTrue(plist.contains(LaunchAtLogin.ARG))
        assertTrue(LaunchAtLogin.setEnabled(false, "Mac OS X", home.toString(), exe).isSuccess)
        assertFalse(LaunchAtLogin.isEnabled("Mac OS X", home.toString()))
    }

    @Test
    fun rejectsMissingLauncherAndJavaProcess() {
        val home = Files.createTempDirectory("1key-login-missing")
        val failed = LaunchAtLogin.setEnabled(true, "Linux", home.toString(), launcher = null)
        assertTrue(failed.isFailure)
        assertEquals("请使用安装后的 1Key 程序设置登录后自动启动", failed.exceptionOrNull()?.message)

        val java = home.resolve("java")
        Files.writeString(java, "stub")
        assertNull(LaunchAtLogin.locateUiLauncher("Linux", appPath = null, processCommand = java))
    }

    @Test
    fun launchedAtLoginReadsFlag() {
        assertTrue(LaunchAtLogin.launchedAtLogin(arrayOf(LaunchAtLogin.ARG)))
        assertFalse(LaunchAtLogin.launchedAtLogin(emptyArray()))
    }
}
