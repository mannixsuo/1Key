package com.mmsuo.onekey.desktop

import java.nio.file.Files
import java.nio.file.Path

/**
 * 当前用户的登录启动项。登录拉起时命令行带 [ARG]，界面据此隐藏到托盘。
 *
 * Windows 写 HKCU Run；macOS 写 LaunchAgent；Linux 写 autostart 桌面文件。
 */
object LaunchAtLogin {
    const val ARG = "--autostart"
    private const val VALUE_NAME = "1Key"
    private const val RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val MAC_LABEL = "com.mmsuo.onekey"

    fun launchedAtLogin(args: Array<String>): Boolean = args.any { it == ARG }

    fun isEnabled(
        osName: String = System.getProperty("os.name").orEmpty(),
        userHome: String = System.getProperty("user.home").orEmpty(),
    ): Boolean = runCatching {
        when (platform(osName)) {
            Platform.Windows -> windowsEnabled()
            Platform.Mac -> Files.isRegularFile(macPlist(userHome))
            Platform.Linux -> Files.isRegularFile(linuxDesktop(userHome))
        }
    }.getOrDefault(false)

    fun setEnabled(
        enabled: Boolean,
        osName: String = System.getProperty("os.name").orEmpty(),
        userHome: String = System.getProperty("user.home").orEmpty(),
        launcher: Path? = locateUiLauncher(osName),
    ): Result<String> = runCatching {
        if (!enabled) {
            disable(platform(osName), userHome)
            return@runCatching "已关闭登录后自动启动"
        }
        val exe = launcher ?: error("请使用安装后的 1Key 程序设置登录后自动启动")
        enable(platform(osName), userHome, exe)
        "已开启登录后自动启动，启动后进入托盘"
    }

    /** 已开启时按当前程序路径重写启动项，避免挪动安装目录后失效。 */
    fun refreshIfEnabled(
        osName: String = System.getProperty("os.name").orEmpty(),
        userHome: String = System.getProperty("user.home").orEmpty(),
        launcher: Path? = locateUiLauncher(osName),
    ) {
        if (!isEnabled(osName, userHome)) return
        if (launcher == null) {
            System.err.println("登录启动项未刷新：找不到 1Key 程序路径")
            return
        }
        setEnabled(true, osName, userHome, launcher).onFailure { failure ->
            System.err.println("登录启动项刷新失败：${failure.message}")
        }
    }

    internal fun locateUiLauncher(
        osName: String = System.getProperty("os.name").orEmpty(),
        appPath: String? = System.getProperty("jpackage.app-path"),
        processCommand: Path? = currentProcessCommand(),
    ): Path? {
        val windows = platform(osName) == Platform.Windows
        uiLauncher(appPath?.let { Path.of(it) }, windows)?.let { return it }
        return uiLauncher(processCommand, windows)
    }

    internal fun windowsCommand(exe: Path): String {
        val path = exe.toAbsolutePath().normalize().toString().replace("/", "\\")
        require(!path.contains('"')) { "程序路径不能包含引号" }
        return "\"$path\" $ARG"
    }

    internal fun linuxDesktopEntry(exe: Path): String {
        val path = exe.toAbsolutePath().normalize().toString()
        require(!path.contains('"') && !path.contains('\n')) { "程序路径不能包含引号或换行" }
        return """
            [Desktop Entry]
            Type=Application
            Name=1Key
            Exec="$path" $ARG
            X-GNOME-Autostart-enabled=true
        """.trimIndent() + "\n"
    }

    internal fun macPlist(exe: Path): String {
        val path = xmlEscape(exe.toAbsolutePath().normalize().toString())
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0">
            <dict>
              <key>Label</key>
              <string>$MAC_LABEL</string>
              <key>ProgramArguments</key>
              <array>
                <string>$path</string>
                <string>$ARG</string>
              </array>
              <key>RunAtLoad</key>
              <true/>
            </dict>
            </plist>
        """.trimIndent() + "\n"
    }

    private fun enable(platform: Platform, userHome: String, exe: Path) {
        when (platform) {
            Platform.Windows -> {
                val code = runProcess(
                    listOf("reg", "add", RUN_KEY, "/v", VALUE_NAME, "/t", "REG_SZ", "/d", windowsCommand(exe), "/f"),
                )
                check(code == 0) { "写入登录启动项失败" }
            }
            Platform.Mac -> writeFile(macPlist(userHome), macPlist(exe))
            Platform.Linux -> writeFile(linuxDesktop(userHome), linuxDesktopEntry(exe))
        }
    }

    private fun disable(platform: Platform, userHome: String) {
        when (platform) {
            Platform.Windows -> {
                if (!windowsEnabled()) return
                val code = runProcess(listOf("reg", "delete", RUN_KEY, "/v", VALUE_NAME, "/f"))
                check(code == 0) { "删除登录启动项失败" }
            }
            Platform.Mac -> Files.deleteIfExists(macPlist(userHome))
            Platform.Linux -> Files.deleteIfExists(linuxDesktop(userHome))
        }
    }

    private fun windowsEnabled(): Boolean =
        runProcess(listOf("reg", "query", RUN_KEY, "/v", VALUE_NAME)) == 0

    private fun uiLauncher(path: Path?, windows: Boolean): Path? {
        if (path == null) return null
        val absolute = path.toAbsolutePath().normalize()
        if (!Files.isRegularFile(absolute)) return null
        val name = absolute.fileName.toString()
        val expected = if (windows) "1Key.exe" else "1Key"
        return absolute.takeIf { name.equals(expected, ignoreCase = windows) }
    }

    private fun currentProcessCommand(): Path? =
        runCatching {
            ProcessHandle.current().info().command().orElse(null)?.takeIf { it.isNotBlank() }?.let { Path.of(it) }
        }.getOrNull()

    private fun macPlist(userHome: String): Path =
        Path.of(userHome, "Library", "LaunchAgents", "$MAC_LABEL.plist")

    private fun linuxDesktop(userHome: String): Path =
        Path.of(userHome, ".config", "autostart", "1key.desktop")

    private fun writeFile(file: Path, content: String) {
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private fun xmlEscape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun runProcess(command: List<String>): Int {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        process.inputStream.bufferedReader().readText()
        return process.waitFor()
    }

    private fun platform(osName: String): Platform {
        val lower = osName.lowercase()
        return when {
            lower.contains("win") -> Platform.Windows
            lower.contains("mac") -> Platform.Mac
            else -> Platform.Linux
        }
    }

    private enum class Platform { Windows, Mac, Linux }
}
