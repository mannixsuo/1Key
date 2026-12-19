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
 * 把 Native Messaging 宿主登记给当前用户的 Chrome / Edge / Firefox，
 * 让浏览器扩展能拉起独立宿主，再转到已运行的桌面应用。
 *
 * 扩展不能直接启动任意程序。系统里需要先放一份「宿主清单」JSON
 * （Native Messaging manifest）。清单里有一个字段叫 `path`，值为某个
 * 可执行文件的绝对路径。扩展请求通信时，浏览器读取这份清单，再启动
 * `path` 写明的那个程序。本文件负责：找到该程序、写出清单、并告诉浏览器去哪里读清单。
 *
 * `path` 指向独立宿主，不指向桌面 UI：
 * - **Windows**：`1Key-BrowserSupport.exe`
 * - **Linux / macOS**：`1Key-BrowserSupport`
 *
 * 开发时还没有打包出上述 helper：
 * - Gradle 任务 `prepareNativeHost` 会在构建目录生成仅供本机开发用的启动脚本；
 * - 若当前是用 JVM 直接跑（`:desktopApp:run` 或 IDE），自动注册也可能在应用数据目录
 *   再写一份启动脚本，用当前 Java 和 classpath 启动 [BROWSER_SUPPORT_MAIN_CLASS]。
 *
 * Registers the separate Native Messaging helper with the current user's browsers.
 * Manifest `path` points at `1Key-BrowserSupport` (`.exe` on Windows), not the desktop UI.
 * Dev wrappers: Gradle `prepareNativeHost`, or a JVM launcher under the app data dir.
 */
object NativeHostRegistrar {
    const val DEFAULT_CHROME_EXTENSION_ID = "gnknchkoacddibpoppnalfhlbnlbhaon"
    const val DEFAULT_FIREFOX_EXTENSION_ID = "1key@mmsuo"
    const val APP_FILE_UNIX = "1Key"
    const val APP_FILE_WINDOWS = "1Key.exe"
    const val HOST_FILE_UNIX = "1Key-BrowserSupport"
    const val HOST_FILE_WINDOWS = "1Key-BrowserSupport.exe"
    /** Dev-only Windows launcher under `desktopApp/build/native-host/` or app data. */
    const val HOST_DEV_WINDOWS = "1Key-BrowserSupport.bat"
    const val HOST_DEV_WINDOWS_ARGS = "1Key-BrowserSupport.args"
    const val BROWSER_SUPPORT_MAIN_CLASS = "com.mmsuo.onekey.desktop.OneKeyBrowserSupport"
    const val CLASSPATH_FILE = "classpath.txt"
    const val NATIVE_HOST_ENV = "1KEY_NATIVE_HOST"

    /** Shown when no packaged helper and no JVM dev launcher can be created. */
    const val HOST_NOT_FOUND_MESSAGE =
        "未能解析 Native Messaging 入口：未找到 $HOST_FILE_WINDOWS / $HOST_FILE_UNIX，" +
            "且无法为当前 JVM 生成开发启动脚本（缺少可用的 java.class.path）。" +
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
            registered -> "已注册 ${BridgeProtocol.HOST_NAME}，指向宿主：$host"
            else -> "已找到宿主 $host，尚未为当前用户注册。"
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
            return Result(false, "宿主路径不存在：$host")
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
     * 按优先级解析宿主可执行文件：环境变量覆盖 → 安装目录 helper → 数据目录开发脚本 →
     * 常见安装/开发路径。返回第一个存在的常规文件。清单不会指向桌面 UI 程序。
     *
     * Resolve helper path by priority: env override → packaged helper beside the app →
     * data-dir / Gradle dev launcher → common install paths. Never returns the UI binary.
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
                addHostCandidates(candidates, launcherDir, windows)
                launcherDir.parent?.let { addHostCandidates(candidates, it, windows) }
            }
        }

        // Previously written auto-register JVM launcher (dev / :desktopApp:run).
        candidates.add(manifestDir(osName, env, userHome).resolve(devHostFileName(windows)))

        val cwd = Path.of(userDir.ifBlank { "." }).toAbsolutePath()
        addHostCandidates(candidates, cwd, windows)
        addHostCandidates(candidates, cwd.resolve("bin"), windows)
        candidates.add(cwd.resolve("desktopApp/build/native-host").resolve(devHostFileName(windows)))
        candidates.add(cwd.resolve("build/native-host").resolve(devHostFileName(windows)))
        cwd.parent?.let { parent ->
            candidates.add(parent.resolve("desktopApp/build/native-host").resolve(devHostFileName(windows)))
        }
        if (windows) {
            val localAppData = env("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
            val programFiles = env("ProgramFiles")?.takeIf { it.isNotBlank() } ?: "C:\\Program Files"
            if (localAppData != null) {
                candidates.add(Path.of(localAppData, "1Key", HOST_FILE_WINDOWS))
            }
            candidates.add(Path.of(programFiles, "1Key", HOST_FILE_WINDOWS))
        } else {
            candidates.add(Path.of("/opt/1key/bin", HOST_FILE_UNIX))
            candidates.add(Path.of(userHome, ".local/share/1key/bin", HOST_FILE_UNIX))
            if (osName.lowercase().contains("mac")) {
                candidates.add(Path.of("/Applications/1Key.app/Contents/MacOS", HOST_FILE_UNIX))
            }
        }

        return candidates.firstOrNull { it.isRegularFile() }
    }

    /**
     * 纯 JVM 运行（`:desktopApp:run` / IDE）时：在数据目录写出稳定启动脚本，用当前
     * classpath 启动 [BROWSER_SUPPORT_MAIN_CLASS]，让浏览器无需打包 helper 也能连上宿主。
     *
     * When running under a plain JVM, write a stable launcher for [BROWSER_SUPPORT_MAIN_CLASS].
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
            val bat = outDir.resolve(HOST_DEV_WINDOWS)
            val argsFile = outDir.resolve(HOST_DEV_WINDOWS_ARGS)
            val javaQuoted = javaBin.toAbsolutePath().normalize().toString()
            argsFile.writeText(windowsJavaArgFile(cp), StandardCharsets.UTF_8)
            bat.writeText(
                """
                @echo off
                setlocal
                set DIR=%~dp0
                "$javaQuoted" @"%DIR%$HOST_DEV_WINDOWS_ARGS"
                """.trimIndent() + "\r\n",
                StandardCharsets.UTF_8,
            )
            bat
        } else {
            val launcher = outDir.resolve(HOST_FILE_UNIX)
            val javaQuoted = javaBin.toAbsolutePath().normalize().toString()
            launcher.writeText(
                """
                #!/usr/bin/env bash
                set -euo pipefail
                DIR="$(cd "$(dirname "${'$'}{BASH_SOURCE[0]}")" && pwd)"
                exec "$javaQuoted" -cp "$(cat "${'$'}DIR/$CLASSPATH_FILE")" $BROWSER_SUPPORT_MAIN_CLASS
                """.trimIndent() + "\n",
                StandardCharsets.UTF_8,
            )
            ensureExecutable(launcher, osName)
            launcher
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
        val hostName = packagedHostFileName(windows)
        if (launcher.name.equals(hostName, ignoreCase = windows) && launcher.isRegularFile()) {
            return launcher
        }
        launcher.parent?.let { dir ->
            hostBeside(dir, windows)?.let { return it }
        }
        return findPackagedHostNear(launcher, windows)
    }

    /**
     * 已打包进程：当前若是 helper 则直接用；若是桌面 UI 或 `java`
     *（jpackage 常跑 `runtime/bin/java`），则向上找同安装目录的 helper。
     *
     * Packaged process: use the helper if it is the current command, otherwise walk up
     * from the UI launcher or JVM (jpackage often runs `runtime/bin/java`).
     */
    internal fun resolveFromProcess(processCommand: Path?, windows: Boolean): Path? {
        if (processCommand == null) return null
        val command = processCommand.toAbsolutePath().normalize()
        val fileName = command.name
        val hostName = packagedHostFileName(windows)
        if (fileName.equals(hostName, ignoreCase = windows) && command.isRegularFile()) {
            return command
        }
        return findPackagedHostNear(command, windows)
    }

    internal fun findPackagedHostNear(start: Path, windows: Boolean): Path? {
        var dir: Path? = if (start.isRegularFile()) start.parent else start
        repeat(5) {
            val current = dir ?: return null
            hostBeside(current, windows)?.let { return it }
            dir = current.parent
        }
        return null
    }

    internal fun packagedHostFileName(windows: Boolean): String =
        if (windows) HOST_FILE_WINDOWS else HOST_FILE_UNIX

    internal fun devHostFileName(windows: Boolean): String =
        if (windows) HOST_DEV_WINDOWS else HOST_FILE_UNIX

    private fun addHostCandidates(candidates: MutableList<Path>, dir: Path, windows: Boolean) {
        candidates.add(dir.resolve(packagedHostFileName(windows)))
        if (windows) {
            candidates.add(dir.resolve(HOST_DEV_WINDOWS))
        }
    }

    private fun hostBeside(dir: Path, windows: Boolean): Path? {
        dir.resolve(packagedHostFileName(windows)).takeIf { it.isRegularFile() }?.let { return it }
        dir.resolve("bin").resolve(packagedHostFileName(windows)).takeIf { it.isRegularFile() }?.let { return it }
        if (windows) {
            dir.resolve(HOST_DEV_WINDOWS).takeIf { it.isRegularFile() }?.let { return it }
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

    /** Java `@argfile` treats `\` as escape; quote the classpath so `;` stays one argument. */
    internal fun windowsJavaArgFile(classPath: String): String {
        val escaped = classPath.replace("\\", "\\\\").replace("\"", "\\\"")
        return "-cp\r\n\"$escaped\"\r\n$BROWSER_SUPPORT_MAIN_CLASS\r\n"
    }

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
