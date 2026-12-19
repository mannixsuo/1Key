package com.mmsuo.onekey.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeProtocol
import com.mmsuo.intranetpass.vault.JvmAppDirectories
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.writeText

/**
 * 把本桌面应用登记给当前用户的 Chrome / Edge / Firefox，
 * 让浏览器扩展能拉起这个程序，和桌面应用通信。
 *
 * 扩展不能直接启动任意程序。系统里需要先放一份「宿主清单」JSON
 * （Native Messaging manifest）。清单里有一个字段叫 `path`，值为某个
 * 可执行文件的绝对路径。扩展请求通信时，浏览器读取这份清单，再启动
 * `path` 写明的那个程序。本文件负责：找到该程序、写出清单、并告诉浏览器去哪里读清单。
 *
 * `path` 最终要写成哪个文件：
 * - **Windows**：桌面应用 `1Key.exe` 本身。浏览器启动它时，会在命令行后面自动加上
 *   扩展地址（例如 `chrome-extension://...`）。应用看到这个参数，就知道这次是浏览器
 *   在叫它，于是走后台通信、不打开窗口。
 * - **Linux / macOS**：同目录的小脚本 `1key-nmh`。Chromium 的清单只能写一个文件路径，
 *   写不了 `--native-messaging` 这类启动参数；所以先启动这个脚本，脚本再执行
 *   `1Key --native-messaging`，用这个开关告诉应用进入浏览器通信模式。
 *   这种「先启动一个小入口、再转去真正程序」的脚本叫跳板（trampoline）。
 *
 * 开发时还没有打包出 `1Key.exe` / `1Key`：
 * - Gradle 任务 `prepareNativeHost` 会在构建目录生成仅供本机开发用的跳板；
 * - 若当前是用 JVM 直接跑（`:desktopApp:run` 或 IDE），自动注册也可能在应用数据目录
 *   再写一份跳板，用当前 Java 和 classpath 启动同一入口。
 *
 * Registers this desktop app with the current user's browsers so extensions can launch it.
 * Browser extensions cannot start arbitrary programs: they need a host manifest JSON whose
 * `path` field is the absolute path of an executable. On Windows that executable is `1Key.exe`
 * (the browser appends the extension URL on the command line). On Linux / macOS it is the
 * `1key-nmh` helper script, which then starts `1Key --native-messaging`, because Chromium
 * manifests cannot pass extra arguments. Dev wrappers: Gradle `prepareNativeHost`, or a JVM
 * trampoline written under the app data dir when running from IDE / `:desktopApp:run`.
 */
object NativeHostRegistrar {
    const val DEFAULT_CHROME_EXTENSION_ID = "gnknchkoacddibpoppnalfhlbnlbhaon"
    const val DEFAULT_FIREFOX_EXTENSION_ID = "1key@mmsuo"
    const val APP_FILE_UNIX = "1Key"
    const val APP_FILE_WINDOWS = "1Key.exe"
    /** Unix trampoline: `exec` of [APP_FILE_UNIX] with [NativeMessagingLaunch.FLAG]. */
    const val HOST_TRAMPOLINE_UNIX = "1key-nmh"
    /** Dev-only Windows wrapper under `desktopApp/build/native-host/` or app data. */
    const val HOST_TRAMPOLINE_WINDOWS_DEV = "1key-nmh.bat"
    const val DESKTOP_MAIN_CLASS = "com.mmsuo.onekey.desktop.MainKt"
    const val CLASSPATH_FILE = "classpath.txt"
    const val NATIVE_HOST_ENV = "1KEY_NATIVE_HOST"

    /** Shown when no packaged exe and no JVM trampoline can be created. */
    const val HOST_NOT_FOUND_MESSAGE =
        "未能解析 Native Messaging 入口：未找到 $APP_FILE_WINDOWS / $APP_FILE_UNIX，" +
            "且无法为当前 JVM 生成开发跳板（缺少可用的 java.class.path）。" +
            "请启动已安装的桌面应用，或开发环境运行 :desktopApp:prepareNativeHost 后设置 $NATIVE_HOST_ENV。"

    data class Status(
        val hostPath: String?,
        val registered: Boolean,
        val detail: String,
    )

    data class Result(
        val ok: Boolean,
        val message: String,
        val hostPath: String? = null,
        val manifestDir: String? = null,
    )

    fun status(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: (String) -> String? = System::getenv,
        userHome: String = System.getProperty("user.home").orEmpty(),
        userDir: String = System.getProperty("user.dir").orEmpty(),
        appPath: String? = System.getProperty("jpackage.app-path"),
        processCommand: Path? = currentProcessCommand(),
        runCommand: (List<String>) -> Int = ::runProcess,
    ): Status {
        val host = locateHost(osName, env, userHome, userDir, appPath, processCommand)
        val registered = isRegistered(osName, userHome, env, runCommand)
        val detail = when {
            host == null -> HOST_NOT_FOUND_MESSAGE
            registered -> "已注册 ${BridgeProtocol.HOST_NAME}，指向桌面应用：$host"
            else -> "已找到桌面应用 $host，尚未为当前用户注册。"
        }
        return Status(hostPath = host?.toString(), registered = registered, detail = detail)
    }

    fun register(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: (String) -> String? = System::getenv,
        userHome: String = System.getProperty("user.home").orEmpty(),
        userDir: String = System.getProperty("user.dir").orEmpty(),
        appPath: String? = System.getProperty("jpackage.app-path"),
        processCommand: Path? = currentProcessCommand(),
        javaHome: String? = System.getProperty("java.home"),
        classPath: String? = System.getProperty("java.class.path"),
        chromeExtensionId: String = env("CHROME_EXTENSION_ID")?.takeIf { it.isNotBlank() }
            ?: DEFAULT_CHROME_EXTENSION_ID,
        firefoxExtensionId: String = env("FIREFOX_EXTENSION_ID")?.takeIf { it.isNotBlank() }
            ?: DEFAULT_FIREFOX_EXTENSION_ID,
        runCommand: (List<String>) -> Int = ::runProcess,
    ): Result {
        val host = locateHost(osName, env, userHome, userDir, appPath, processCommand)
            ?: ensureJvmDevLauncher(osName, env, userHome, javaHome, classPath)
            ?: return Result(false, HOST_NOT_FOUND_MESSAGE)
        if (!host.exists()) {
            return Result(false, "桌面应用路径不存在：$host")
        }
        ensureExecutable(host, osName)

        val manifestDir = manifestDir(osName, env, userHome)
        Files.createDirectories(manifestDir)
        val chromeManifest = manifestDir.resolve("${BridgeProtocol.HOST_NAME}.chrome.json")
        val firefoxManifest = manifestDir.resolve("${BridgeProtocol.HOST_NAME}.firefox.json")
        chromeManifest.writeText(chromeManifestJson(host, chromeExtensionId, osName), StandardCharsets.UTF_8)
        firefoxManifest.writeText(firefoxManifestJson(host, firefoxExtensionId, osName), StandardCharsets.UTF_8)

        return try {
            if (osName.lowercase().contains("win")) {
                registerWindows(chromeManifest, firefoxManifest, runCommand)
            } else {
                registerUnix(osName, userHome, chromeManifest, firefoxManifest)
            }
            Result(
                ok = true,
                message = "已为当前用户注册 ${BridgeProtocol.HOST_NAME}。Chrome / Edge 扩展 $chromeExtensionId，Firefox $firefoxExtensionId。",
                hostPath = host.toAbsolutePath().toString(),
                manifestDir = manifestDir.toAbsolutePath().toString(),
            )
        } catch (failure: Exception) {
            Result(false, "注册失败：${failure.message}", host.toString(), manifestDir.toString())
        }
    }

    fun unregister(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: (String) -> String? = System::getenv,
        userHome: String = System.getProperty("user.home").orEmpty(),
        runCommand: (List<String>) -> Int = ::runProcess,
    ): Result {
        return try {
            if (osName.lowercase().contains("win")) {
                unregisterWindows(runCommand)
            } else {
                unregisterUnix(osName, userHome)
            }
            Result(true, "已移除当前用户的 ${BridgeProtocol.HOST_NAME} 注册。")
        } catch (failure: Exception) {
            Result(false, "卸载注册失败：${failure.message}")
        }
    }

    /**
     * 按优先级解析宿主可执行文件：环境变量覆盖 → jpackage/进程旁路径 → 数据目录跳板 →
     * 常见安装/开发路径。返回第一个存在的常规文件。
     *
     * Resolve host path by priority: env override → jpackage/process → data-dir trampoline →
     * common install/dev paths. First existing regular file wins.
     */
    fun locateHost(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: (String) -> String? = System::getenv,
        userHome: String = System.getProperty("user.home").orEmpty(),
        userDir: String = System.getProperty("user.dir").orEmpty(),
        appPath: String? = System.getProperty("jpackage.app-path"),
        processCommand: Path? = currentProcessCommand(),
    ): Path? {
        env(NATIVE_HOST_ENV)?.takeIf { it.isNotBlank() }?.let { return Path.of(it) }

        val windows = osName.lowercase().contains("win")
        val candidates = mutableListOf<Path>()

        resolveFromAppPath(appPath, windows)?.let { return it }
        resolveFromProcess(processCommand, windows)?.let { return it }

        if (!appPath.isNullOrBlank()) {
            val launcherDir = Path.of(appPath).toAbsolutePath().parent
            if (launcherDir != null) {
                if (windows) {
                    candidates.add(launcherDir.resolve(APP_FILE_WINDOWS))
                } else {
                    candidates.add(launcherDir.resolve(HOST_TRAMPOLINE_UNIX))
                    candidates.add(launcherDir.resolve(APP_FILE_UNIX))
                    candidates.add(launcherDir.resolve("bin").resolve(HOST_TRAMPOLINE_UNIX))
                    candidates.add(launcherDir.resolve("bin").resolve(APP_FILE_UNIX))
                }
            }
        }

        // Previously written auto-register JVM trampoline (dev / :desktopApp:run).
        val dataTrampoline = manifestDir(osName, env, userHome).resolve(
            if (windows) HOST_TRAMPOLINE_WINDOWS_DEV else HOST_TRAMPOLINE_UNIX,
        )
        candidates.add(dataTrampoline)

        val cwd = Path.of(userDir.ifBlank { "." }).toAbsolutePath()
        if (windows) {
            candidates.add(cwd.resolve(APP_FILE_WINDOWS))
            candidates.add(cwd.resolve("bin").resolve(APP_FILE_WINDOWS))
            candidates.add(cwd.resolve("desktopApp/build/native-host").resolve(HOST_TRAMPOLINE_WINDOWS_DEV))
            candidates.add(cwd.resolve("build/native-host").resolve(HOST_TRAMPOLINE_WINDOWS_DEV))
            cwd.parent?.let { parent ->
                candidates.add(parent.resolve("desktopApp/build/native-host").resolve(HOST_TRAMPOLINE_WINDOWS_DEV))
            }
            val localAppData = env("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
            val programFiles = env("ProgramFiles")?.takeIf { it.isNotBlank() } ?: "C:\\Program Files"
            if (localAppData != null) {
                candidates.add(Path.of(localAppData, "1Key", APP_FILE_WINDOWS))
            }
            candidates.add(Path.of(programFiles, "1Key", APP_FILE_WINDOWS))
        } else {
            candidates.add(cwd.resolve("bin").resolve(HOST_TRAMPOLINE_UNIX))
            candidates.add(cwd.resolve("bin").resolve(APP_FILE_UNIX))
            candidates.add(cwd.resolve(HOST_TRAMPOLINE_UNIX))
            candidates.add(cwd.resolve(APP_FILE_UNIX))
            candidates.add(cwd.resolve("desktopApp/build/native-host").resolve(HOST_TRAMPOLINE_UNIX))
            candidates.add(cwd.resolve("build/native-host").resolve(HOST_TRAMPOLINE_UNIX))
            cwd.parent?.let { parent ->
                candidates.add(parent.resolve("desktopApp/build/native-host").resolve(HOST_TRAMPOLINE_UNIX))
            }
            candidates.add(Path.of("/opt/1key/bin", HOST_TRAMPOLINE_UNIX))
            candidates.add(Path.of("/opt/1key/bin", APP_FILE_UNIX))
            candidates.add(Path.of(userHome, ".local/share/1key/bin", HOST_TRAMPOLINE_UNIX))
            candidates.add(Path.of(userHome, ".local/share/1key/bin", APP_FILE_UNIX))
            if (osName.lowercase().contains("mac")) {
                candidates.add(
                    Path.of(
                        "/Applications/1Key.app/Contents/MacOS",
                        HOST_TRAMPOLINE_UNIX,
                    ),
                )
                candidates.add(
                    Path.of(
                        "/Applications/1Key.app/Contents/MacOS",
                        APP_FILE_UNIX,
                    ),
                )
            }
        }

        return candidates.firstOrNull { it.isRegularFile() }
    }

    /**
     * 纯 JVM 运行（`:desktopApp:run` / IDE）时：在数据目录写出稳定跳板，用当前
     * classpath 再起 [DESKTOP_MAIN_CLASS] + [NativeMessagingLaunch.FLAG]，让浏览器
     * 无需打包 exe 也能连上同一入口。
     *
     * When running under a plain JVM, write a stable trampoline that relaunches
     * [DESKTOP_MAIN_CLASS] with [NativeMessagingLaunch.FLAG].
     */
    internal fun ensureJvmDevLauncher(
        osName: String,
        env: (String) -> String?,
        userHome: String,
        javaHome: String?,
        classPath: String?,
    ): Path? {
        val cp = classPath?.takeIf { it.isNotBlank() } ?: return null
        val home = javaHome?.takeIf { it.isNotBlank() } ?: return null
        val windows = osName.lowercase().contains("win")
        val javaBin = Path.of(home, "bin", if (windows) "java.exe" else "java")
        if (!javaBin.isRegularFile()) return null

        val outDir = manifestDir(osName, env, userHome)
        Files.createDirectories(outDir)
        val classpathFile = outDir.resolve(CLASSPATH_FILE)
        classpathFile.writeText(cp, StandardCharsets.UTF_8)

        return if (windows) {
            val bat = outDir.resolve(HOST_TRAMPOLINE_WINDOWS_DEV)
            val javaQuoted = javaBin.toAbsolutePath().normalize().toString()
            bat.writeText(
                """
                @echo off
                setlocal
                set DIR=%~dp0
                set /p CP=<"%DIR%$CLASSPATH_FILE"
                "$javaQuoted" -cp "%CP%" $DESKTOP_MAIN_CLASS ${NativeMessagingLaunch.FLAG}
                """.trimIndent() + "\r\n",
                StandardCharsets.UTF_8,
            )
            bat
        } else {
            val trampoline = outDir.resolve(HOST_TRAMPOLINE_UNIX)
            val javaQuoted = javaBin.toAbsolutePath().normalize().toString()
            trampoline.writeText(
                """
                #!/usr/bin/env bash
                set -euo pipefail
                DIR="$(cd "$(dirname "${'$'}{BASH_SOURCE[0]}")" && pwd)"
                exec "$javaQuoted" -cp "$(cat "${'$'}DIR/$CLASSPATH_FILE")" $DESKTOP_MAIN_CLASS ${NativeMessagingLaunch.FLAG}
                """.trimIndent() + "\n",
                StandardCharsets.UTF_8,
            )
            ensureExecutable(trampoline, osName)
            trampoline
        }
    }

    internal fun currentProcessCommand(): Path? =
        runCatching {
            ProcessHandle.current().info().command().orElse(null)?.takeIf { it.isNotBlank() }?.let { Path.of(it) }
        }.getOrNull()

    internal fun resolveFromAppPath(appPath: String?, windows: Boolean): Path? {
        if (appPath.isNullOrBlank()) return null
        val launcher = Path.of(appPath).toAbsolutePath()
        if (!launcher.isRegularFile()) return null
        if (windows) {
            // Windows 浏览器会追加 extension origin；直接注册应用 exe。
            // Windows browsers append the extension origin; register the app exe itself.
            return launcher
        }
        // Unix：优先旁路跳板（可注入 --native-messaging），否则退回启动器本身。
        launcher.parent?.resolve(HOST_TRAMPOLINE_UNIX)?.takeIf { it.isRegularFile() }?.let {
            return it
        }
        return launcher
    }

    /**
     * 已打包进程：优先当前即为 [APP_FILE_WINDOWS]/[APP_FILE_UNIX]/跳板；
     * 若进程是 `java`（jpackage 常跑 `runtime/bin/java`），则向上找同目录应用。
     *
     * Packaged process: prefer the app/trampoline as current command, or walk up from
     * a JVM launcher (jpackage often runs `runtime/bin/java`).
     */
    internal fun resolveFromProcess(processCommand: Path?, windows: Boolean): Path? {
        if (processCommand == null) return null
        val command = processCommand.toAbsolutePath().normalize()
        val fileName = command.name
        if (isJvmLauncherName(fileName)) {
            return findPackagedAppNear(command, windows)
        }
        if (windows) {
            if (fileName.equals(APP_FILE_WINDOWS, ignoreCase = true) && command.isRegularFile()) {
                return command
            }
            return findPackagedAppNear(command, windows = true)
        }
        if (fileName == APP_FILE_UNIX && command.isRegularFile()) {
            command.parent?.resolve(HOST_TRAMPOLINE_UNIX)?.takeIf { it.isRegularFile() }?.let {
                return it
            }
            return command
        }
        if (fileName == HOST_TRAMPOLINE_UNIX && command.isRegularFile()) {
            return command
        }
        return findPackagedAppNear(command, windows = false)
    }

    internal fun findPackagedAppNear(start: Path, windows: Boolean): Path? {
        var dir: Path? = if (start.isRegularFile()) start.parent else start
        repeat(5) {
            val current = dir ?: return null
            if (windows) {
                current.resolve(APP_FILE_WINDOWS).takeIf { it.isRegularFile() }?.let { return it }
            } else {
                current.resolve(HOST_TRAMPOLINE_UNIX).takeIf { it.isRegularFile() }?.let { return it }
                current.resolve("bin").resolve(HOST_TRAMPOLINE_UNIX).takeIf { it.isRegularFile() }?.let { return it }
                current.resolve(APP_FILE_UNIX).takeIf { it.isRegularFile() }?.let { return it }
                current.resolve("bin").resolve(APP_FILE_UNIX).takeIf { it.isRegularFile() }?.let { return it }
            }
            dir = current.parent
        }
        return null
    }

    internal fun isJvmLauncherName(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower == "java" || lower == "java.exe" || lower == "javaw" || lower == "javaw.exe"
    }

    internal fun chromeManifestJson(hostPath: Path, extensionId: String, osName: String): String {
        val path = jsonEscape(nativeHostPath(hostPath, osName))
        return """
            {
              "name": "${BridgeProtocol.HOST_NAME}",
              "description": "1Key native host",
              "path": "$path",
              "type": "stdio",
              "allowed_origins": [
                "chrome-extension://$extensionId/"
              ]
            }
        """.trimIndent() + "\n"
    }

    internal fun firefoxManifestJson(hostPath: Path, extensionId: String, osName: String): String {
        val path = jsonEscape(nativeHostPath(hostPath, osName))
        return """
            {
              "name": "${BridgeProtocol.HOST_NAME}",
              "description": "1Key native host",
              "path": "$path",
              "type": "stdio",
              "allowed_extensions": [
                "$extensionId"
              ]
            }
        """.trimIndent() + "\n"
    }

    internal fun manifestDir(
        osName: String,
        env: (String) -> String?,
        userHome: String,
    ): Path = JvmAppDirectories.defaultDataDir(osName, env, userHome).resolve("native-messaging")

    internal fun chromeManifestTargets(osName: String, userHome: String): List<Path> {
        val os = osName.lowercase()
        val home = Path.of(userHome)
        return when {
            os.contains("mac") -> listOf(
                home.resolve("Library/Application Support/Google/Chrome/NativeMessagingHosts"),
                home.resolve("Library/Application Support/Google/Chrome Beta/NativeMessagingHosts"),
                home.resolve("Library/Application Support/Chromium/NativeMessagingHosts"),
                home.resolve("Library/Application Support/Microsoft Edge/NativeMessagingHosts"),
            )
            os.contains("win") -> emptyList()
            else -> listOf(
                home.resolve(".config/google-chrome/NativeMessagingHosts"),
                home.resolve(".config/google-chrome-beta/NativeMessagingHosts"),
                home.resolve(".config/chromium/NativeMessagingHosts"),
                home.resolve(".config/microsoft-edge/NativeMessagingHosts"),
                home.resolve(".config/microsoft-edge-beta/NativeMessagingHosts"),
            )
        }
    }

    internal fun firefoxManifestTargets(osName: String, userHome: String): List<Path> {
        val os = osName.lowercase()
        val home = Path.of(userHome)
        return when {
            os.contains("mac") -> listOf(home.resolve("Library/Application Support/Mozilla/NativeMessagingHosts"))
            os.contains("win") -> emptyList()
            else -> listOf(home.resolve(".mozilla/native-messaging-hosts"))
        }
    }

    /**
     * Unix：把清单复制到各浏览器用户级 NativeMessagingHosts 目录（Chrome 用 allowed_origins，
     * Firefox 用 allowed_extensions；文件名相同、内容不同）。
     */
    private fun registerUnix(
        osName: String,
        userHome: String,
        chromeManifest: Path,
        firefoxManifest: Path,
    ) {
        val fileName = "${BridgeProtocol.HOST_NAME}.json"
        chromeManifestTargets(osName, userHome).forEach { dir ->
            Files.createDirectories(dir)
            Files.copy(chromeManifest, dir.resolve(fileName), StandardCopyOption.REPLACE_EXISTING)
        }
        firefoxManifestTargets(osName, userHome).forEach { dir ->
            Files.createDirectories(dir)
            Files.copy(firefoxManifest, dir.resolve(fileName), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun unregisterUnix(osName: String, userHome: String) {
        val fileName = "${BridgeProtocol.HOST_NAME}.json"
        (chromeManifestTargets(osName, userHome) + firefoxManifestTargets(osName, userHome)).forEach { dir ->
            Files.deleteIfExists(dir.resolve(fileName))
        }
    }

    /**
     * Windows：浏览器不扫固定目录，而是读 HKCU 下各浏览器的 NativeMessagingHosts 键，
     * 默认值指向我们写出的清单绝对路径（Chrome/Edge 共享 chrome 清单，Mozilla 用 firefox 清单）。
     */
    private fun registerWindows(
        chromeManifest: Path,
        firefoxManifest: Path,
        runCommand: (List<String>) -> Int,
    ) {
        val chromePath = chromeManifest.toAbsolutePath().toString()
        val firefoxPath = firefoxManifest.toAbsolutePath().toString()
        val host = BridgeProtocol.HOST_NAME
        listOf(
            "HKCU\\Software\\Google\\Chrome\\NativeMessagingHosts\\$host" to chromePath,
            "HKCU\\Software\\Microsoft\\Edge\\NativeMessagingHosts\\$host" to chromePath,
            "HKCU\\Software\\Chromium\\NativeMessagingHosts\\$host" to chromePath,
            "HKCU\\Software\\Mozilla\\NativeMessagingHosts\\$host" to firefoxPath,
        ).forEach { (key, manifest) ->
            val code = runCommand(listOf("reg", "add", key, "/ve", "/t", "REG_SZ", "/d", manifest, "/f"))
            if (code != 0) {
                throw IllegalStateException("reg add 失败：$key (exit $code)")
            }
        }
    }

    private fun unregisterWindows(runCommand: (List<String>) -> Int) {
        val host = BridgeProtocol.HOST_NAME
        listOf(
            "HKCU\\Software\\Google\\Chrome\\NativeMessagingHosts\\$host",
            "HKCU\\Software\\Microsoft\\Edge\\NativeMessagingHosts\\$host",
            "HKCU\\Software\\Chromium\\NativeMessagingHosts\\$host",
            "HKCU\\Software\\Mozilla\\NativeMessagingHosts\\$host",
        ).forEach { key ->
            runCommand(listOf("reg", "delete", key, "/f"))
        }
    }

    private fun isRegistered(
        osName: String,
        userHome: String,
        env: (String) -> String?,
        runCommand: (List<String>) -> Int,
    ): Boolean {
        if (osName.lowercase().contains("win")) {
            return windowsRegistryKeys().any { key ->
                runCommand(listOf("reg", "query", key)) == 0
            }
        }
        val chrome = chromeManifestTargets(osName, userHome).firstOrNull()
            ?.resolve("${BridgeProtocol.HOST_NAME}.json")
        return chrome?.isRegularFile() == true
    }

    internal fun windowsRegistryKeys(hostName: String = BridgeProtocol.HOST_NAME): List<String> = listOf(
        "HKCU\\Software\\Google\\Chrome\\NativeMessagingHosts\\$hostName",
        "HKCU\\Software\\Microsoft\\Edge\\NativeMessagingHosts\\$hostName",
        "HKCU\\Software\\Chromium\\NativeMessagingHosts\\$hostName",
        "HKCU\\Software\\Mozilla\\NativeMessagingHosts\\$hostName",
    )

    private fun nativeHostPath(hostPath: Path, osName: String): String {
        val absolute = hostPath.toAbsolutePath().normalize()
        return if (osName.lowercase().contains("win")) {
            absolute.toString().replace("/", "\\")
        } else {
            absolute.toString()
        }
    }

    private fun jsonEscape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun ensureExecutable(host: Path, osName: String) {
        if (osName.lowercase().contains("win")) return
        runCatching {
            val current = Files.getPosixFilePermissions(host).toMutableSet()
            current += PosixFilePermission.OWNER_EXECUTE
            current += PosixFilePermission.GROUP_EXECUTE
            current += PosixFilePermission.OTHERS_EXECUTE
            Files.setPosixFilePermissions(host, current)
        }
    }

    private fun runProcess(command: List<String>): Int {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        process.inputStream.bufferedReader().readText()
        return process.waitFor()
    }
}
