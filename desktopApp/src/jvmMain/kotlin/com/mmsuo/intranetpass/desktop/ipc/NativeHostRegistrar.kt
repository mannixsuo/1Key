package com.mmsuo.intranetpass.desktop.ipc

import com.mmsuo.intranetpass.ipc.BridgeProtocol
import com.mmsuo.intranetpass.vault.JvmAppDirectories
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.writeText

/**
 * Current-user Native Messaging registration that points browsers at the
 * **desktop app binary** (Windows) or a thin trampoline that re-execs it with
 * [--native-messaging] (Linux / macOS — Chromium cannot pass argv in the
 * manifest). Gradle [prepareNativeHost] wrappers exist only for development.
 */
object NativeHostRegistrar {
    const val DEFAULT_CHROME_EXTENSION_ID = "gnknchkoacddibpoppnalfhlbnlbhaon"
    const val DEFAULT_FIREFOX_EXTENSION_ID = "intranetpass@mmsuo"
    const val APP_FILE_UNIX = "IntranetPasswordAutofill"
    const val APP_FILE_WINDOWS = "IntranetPasswordAutofill.exe"
    /** Unix trampoline: `exec` of [APP_FILE_UNIX] with [NativeMessagingLaunch.FLAG]. */
    const val HOST_TRAMPOLINE_UNIX = "intranetpass-nmh"
    /** Dev-only Windows wrapper under `desktopApp/build/native-host/`. */
    const val HOST_TRAMPOLINE_WINDOWS_DEV = "intranetpass-nmh.bat"
    @Deprecated("Use HOST_TRAMPOLINE_UNIX", ReplaceWith("HOST_TRAMPOLINE_UNIX"))
    const val HOST_FILE_UNIX = HOST_TRAMPOLINE_UNIX
    @Deprecated("Use HOST_TRAMPOLINE_WINDOWS_DEV", ReplaceWith("HOST_TRAMPOLINE_WINDOWS_DEV"))
    const val HOST_FILE_WINDOWS = HOST_TRAMPOLINE_WINDOWS_DEV
    const val NATIVE_HOST_ENV = "INTRANETPASS_NATIVE_HOST"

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
        runCommand: (List<String>) -> Int = ::runProcess,
    ): Status {
        val host = locateHost(osName, env, userHome, userDir, appPath)
        val registered = isRegistered(osName, userHome, env, runCommand)
        val detail = when {
            host == null -> "未找到桌面应用可执行文件。请先安装或启动桌面应用；开发环境可运行 prepareNativeHost。"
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
        chromeExtensionId: String = env("CHROME_EXTENSION_ID")?.takeIf { it.isNotBlank() }
            ?: DEFAULT_CHROME_EXTENSION_ID,
        firefoxExtensionId: String = env("FIREFOX_EXTENSION_ID")?.takeIf { it.isNotBlank() }
            ?: DEFAULT_FIREFOX_EXTENSION_ID,
        runCommand: (List<String>) -> Int = ::runProcess,
    ): Result {
        val host = locateHost(osName, env, userHome, userDir, appPath)
            ?: return Result(false, "未找到桌面应用可执行文件（Native Messaging 与桌面应用共用同一入口）。")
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

    fun locateHost(
        osName: String = System.getProperty("os.name").orEmpty(),
        env: (String) -> String? = System::getenv,
        userHome: String = System.getProperty("user.home").orEmpty(),
        userDir: String = System.getProperty("user.dir").orEmpty(),
        appPath: String? = System.getProperty("jpackage.app-path"),
    ): Path? {
        env(NATIVE_HOST_ENV)?.takeIf { it.isNotBlank() }?.let { return Path.of(it) }

        val windows = osName.lowercase().contains("win")
        val candidates = mutableListOf<Path>()

        if (!appPath.isNullOrBlank()) {
            val launcher = Path.of(appPath).toAbsolutePath()
            if (launcher.isRegularFile()) {
                if (windows) {
                    // Windows browsers append the extension origin; register the app exe itself.
                    return launcher
                }
                // Unix: trampoline adds --native-messaging (manifests cannot pass argv).
                launcher.parent?.resolve(HOST_TRAMPOLINE_UNIX)?.takeIf { it.isRegularFile() }?.let {
                    return it
                }
                return launcher
            }
            val launcherDir = launcher.parent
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
                candidates.add(Path.of(localAppData, "IntranetPasswordAutofill", APP_FILE_WINDOWS))
            }
            candidates.add(Path.of(programFiles, "IntranetPasswordAutofill", APP_FILE_WINDOWS))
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
            candidates.add(Path.of("/opt/intranetpasswordautofill/bin", HOST_TRAMPOLINE_UNIX))
            candidates.add(Path.of("/opt/intranetpasswordautofill/bin", APP_FILE_UNIX))
            candidates.add(Path.of(userHome, ".local/share/IntranetPasswordAutofill/bin", HOST_TRAMPOLINE_UNIX))
            candidates.add(Path.of(userHome, ".local/share/IntranetPasswordAutofill/bin", APP_FILE_UNIX))
            if (osName.lowercase().contains("mac")) {
                candidates.add(
                    Path.of(
                        "/Applications/IntranetPasswordAutofill.app/Contents/MacOS",
                        HOST_TRAMPOLINE_UNIX,
                    ),
                )
                candidates.add(
                    Path.of(
                        "/Applications/IntranetPasswordAutofill.app/Contents/MacOS",
                        APP_FILE_UNIX,
                    ),
                )
            }
        }

        return candidates.firstOrNull { it.isRegularFile() }
    }

    internal fun chromeManifestJson(hostPath: Path, extensionId: String, osName: String): String {
        val path = jsonEscape(nativeHostPath(hostPath, osName))
        return """
            {
              "name": "${BridgeProtocol.HOST_NAME}",
              "description": "Intranet password autofill native host",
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
              "description": "Intranet password autofill native host",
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
