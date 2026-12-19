package com.mmsuo.onekey.desktop

import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import kotlin.collections.iterator

/**
 * OpenJDK's Windows fontconfig defines `sequence.allfonts.UTF-8.{hi,ja,ko}` but not
 * `UTF-8.zh*`. With `file.encoding=UTF-8`, AWT tray PopupMenu / MenuItem fall back to
 * Arial/ANSI and render Chinese as tofu (□).
 *
 * Same root cause / fix as Cryptomator (#1474 / PR #4384): materialize
 * `fontconfig.properties` from `fontconfig.properties.src` with the missing zh sequences
 * before AWT initializes. JDK prefers `.properties` over the precompiled `.bfc`.
 *
 * Call [install] at the very start of `main`, before Compose/AWT.
 */
object WindowsAwtChineseFontConfig {
    /** Same component fonts as the existing GBK / x-windows-950 / x-MS950-HKSCS sequences. */
    val chineseUtf8Sequences: Map<String, String> = mapOf(
        "sequence.allfonts.UTF-8.zh" to
            "alphabetic,chinese-ms936,dingbats,symbol,chinese-ms936-extb",
        "sequence.allfonts.UTF-8.zh.TW" to
            "alphabetic,chinese-ms950,dingbats,symbol,chinese-ms950-extb",
        "sequence.allfonts.UTF-8.zh.HK" to
            "alphabetic,chinese-ms950,chinese-hkscs,dingbats,symbol,chinese-ms950-extb",
    )

    private const val SUN_AWT_FONTCONFIG = "sun.awt.fontconfig"

    fun isWindows(osName: String = System.getProperty("os.name").orEmpty()): Boolean =
        osName.contains("win", ignoreCase = true)

    /** True when [props] already contains every Chinese UTF-8 sequence we need. */
    fun alreadyPatched(props: Properties): Boolean =
        chineseUtf8Sequences.keys.all { props.containsKey(it) }

    /**
     * Adds missing Chinese UTF-8 sequences to [props].
     * @return true if any key was added.
     */
    fun mergeChineseSequences(props: Properties): Boolean {
        var changed = false
        for ((key, value) in chineseUtf8Sequences) {
            if (!props.containsKey(key)) {
                props.setProperty(key, value)
                changed = true
            }
        }
        return changed
    }

    /**
     * Patches the current JVM's Windows fontconfig so AWT tray menus can show CJK.
     * No-op on non-Windows, when already configured, or when `fontconfig.properties.src` is absent.
     */
    fun install(
        javaHome: Path = Path.of(System.getProperty("java.home")),
        osName: String = System.getProperty("os.name").orEmpty(),
        existingSunAwtFontconfig: String? = System.getProperty(SUN_AWT_FONTCONFIG),
        setSystemProperty: (String, String) -> Unit = System::setProperty,
    ): InstallResult {
        if (!isWindows(osName)) return InstallResult.SkippedNotWindows
        if (existingSunAwtFontconfig != null) return InstallResult.SkippedAlreadyConfigured

        val libDir = javaHome.resolve("lib")
        val src = libDir.resolve("fontconfig.properties.src")
        if (!Files.isRegularFile(src)) return InstallResult.SkippedMissingSource

        val props = loadFontConfigBase(libDir)
        if (alreadyPatched(props) && Files.isRegularFile(libDir.resolve("fontconfig.properties"))) {
            return InstallResult.AlreadyPatched
        }
        mergeChineseSequences(props)

        val runtimeTarget = libDir.resolve("fontconfig.properties")
        // Prefer writing beside the runtime (packaged app / writable JDK). Fall back to temp
        // + sun.awt.fontconfig when java.home/lib is not writable (e.g. Program Files).
        if (tryWrite(runtimeTarget, props)) {
            return InstallResult.WroteRuntimeProperties(runtimeTarget)
        }

        val temp = Files.createTempFile("intranetpass-fontconfig-", ".properties")
        temp.toFile().deleteOnExit()
        writeProperties(temp, props)
        setSystemProperty(SUN_AWT_FONTCONFIG, temp.toAbsolutePath().toString())
        return InstallResult.WroteTempProperties(temp)
    }

    /**
     * Build-time helper: write patched `fontconfig.properties` into a jlink runtime image.
     * Used by the Windows packaging Gradle task.
     */
    fun patchRuntimeImage(runtimeRoot: Path): InstallResult {
        val libDir = runtimeRoot.resolve("lib")
        if (!Files.isRegularFile(libDir.resolve("fontconfig.properties.src"))) {
            return InstallResult.SkippedMissingSource
        }
        val props = loadFontConfigBase(libDir)
        if (alreadyPatched(props) && Files.isRegularFile(libDir.resolve("fontconfig.properties"))) {
            return InstallResult.AlreadyPatched
        }
        mergeChineseSequences(props)
        val target = libDir.resolve("fontconfig.properties")
        writeProperties(target, props)
        return InstallResult.WroteRuntimeProperties(target)
    }

    private fun loadFontConfigBase(libDir: Path): Properties {
        val props = Properties()
        Files.newInputStream(libDir.resolve("fontconfig.properties.src")).use { props.load(it) }
        val existing = libDir.resolve("fontconfig.properties")
        if (Files.isRegularFile(existing)) {
            Files.newInputStream(existing).use { props.load(it) }
        }
        return props
    }

    private fun tryWrite(path: Path, props: Properties): Boolean =
        runCatching {
            writeProperties(path, props)
            true
        }.getOrDefault(false)

    private fun writeProperties(path: Path, props: Properties) {
        path.parent?.let { Files.createDirectories(it) }
        Files.newOutputStream(path).use { out ->
            props.store(
                out,
                "fontconfig.properties.src + UTF-8.zh sequences (Windows AWT tray CJK)",
            )
        }
    }

    sealed class InstallResult {
        data object SkippedNotWindows : InstallResult()
        data object SkippedAlreadyConfigured : InstallResult()
        data object SkippedMissingSource : InstallResult()
        data object AlreadyPatched : InstallResult()
        data class WroteRuntimeProperties(val path: Path) : InstallResult()
        data class WroteTempProperties(val path: Path) : InstallResult()
    }
}
