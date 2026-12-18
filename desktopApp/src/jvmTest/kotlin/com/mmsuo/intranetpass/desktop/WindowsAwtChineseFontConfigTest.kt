package com.mmsuo.intranetpass.desktop

import java.nio.file.Files
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WindowsAwtChineseFontConfigTest {
    @Test
    fun mergeAddsMissingUtf8ZhSequences() {
        val props = Properties().apply {
            setProperty("sequence.allfonts.UTF-8", "alphabetic,dingbats,symbol")
            setProperty("sequence.allfonts.GBK", "alphabetic,chinese-ms936,dingbats,symbol")
        }
        assertFalse(WindowsAwtChineseFontConfig.alreadyPatched(props))
        assertTrue(WindowsAwtChineseFontConfig.mergeChineseSequences(props))
        assertTrue(WindowsAwtChineseFontConfig.alreadyPatched(props))
        assertEquals(
            "alphabetic,chinese-ms936,dingbats,symbol,chinese-ms936-extb",
            props.getProperty("sequence.allfonts.UTF-8.zh"),
        )
        assertEquals(
            "alphabetic,chinese-ms950,dingbats,symbol,chinese-ms950-extb",
            props.getProperty("sequence.allfonts.UTF-8.zh.TW"),
        )
        assertEquals(
            "alphabetic,chinese-ms950,chinese-hkscs,dingbats,symbol,chinese-ms950-extb",
            props.getProperty("sequence.allfonts.UTF-8.zh.HK"),
        )
        // English / default UTF-8 sequence left intact.
        assertEquals("alphabetic,dingbats,symbol", props.getProperty("sequence.allfonts.UTF-8"))
        assertFalse(WindowsAwtChineseFontConfig.mergeChineseSequences(props))
    }

    @Test
    fun installSkipsNonWindows() {
        val result = WindowsAwtChineseFontConfig.install(osName = "Linux")
        assertIs<WindowsAwtChineseFontConfig.InstallResult.SkippedNotWindows>(result)
    }

    @Test
    fun installSkipsWhenSunAwtFontconfigAlreadySet() {
        val result = WindowsAwtChineseFontConfig.install(
            osName = "Windows 11",
            existingSunAwtFontconfig = "/tmp/already.properties",
        )
        assertIs<WindowsAwtChineseFontConfig.InstallResult.SkippedAlreadyConfigured>(result)
    }

    @Test
    fun installWritesTempWhenRuntimeLibNotWritable() {
        val javaHome = Files.createTempDirectory("intranetpass-java-home")
        val lib = javaHome.resolve("lib")
        Files.createDirectories(lib)
        Files.writeString(
            lib.resolve("fontconfig.properties.src"),
            """
            sequence.allfonts.UTF-8=alphabetic,dingbats,symbol
            sequence.allfonts.GBK=alphabetic,chinese-ms936,dingbats,symbol
            sequence.allfonts.x-windows-950=alphabetic,chinese-ms950,dingbats,symbol
            sequence.allfonts.x-MS950-HKSCS=alphabetic,chinese-ms950,chinese-hkscs,dingbats,symbol
            """.trimIndent(),
        )

        // Make lib non-writable so install falls back to temp + sun.awt.fontconfig.
        check(lib.toFile().setWritable(false, /* ownerOnly = */ false))

        val propsSet = mutableMapOf<String, String>()
        try {
            val result = WindowsAwtChineseFontConfig.install(
                javaHome = javaHome,
                osName = "Windows 11",
                existingSunAwtFontconfig = null,
                setSystemProperty = { key, value -> propsSet[key] = value },
            )
            val wrote = assertIs<WindowsAwtChineseFontConfig.InstallResult.WroteTempProperties>(result)
            assertTrue(Files.isRegularFile(wrote.path))
            assertEquals(wrote.path.toAbsolutePath().toString(), propsSet["sun.awt.fontconfig"])

            val loaded = Properties()
            Files.newInputStream(wrote.path).use { loaded.load(it) }
            assertTrue(WindowsAwtChineseFontConfig.alreadyPatched(loaded))
        } finally {
            lib.toFile().setWritable(true, false)
        }
    }

    @Test
    fun patchRuntimeImageWritesPropertiesBesideSrc() {
        val runtime = Files.createTempDirectory("intranetpass-runtime")
        val lib = runtime.resolve("lib")
        Files.createDirectories(lib)
        Files.writeString(
            lib.resolve("fontconfig.properties.src"),
            "sequence.allfonts.UTF-8=alphabetic,dingbats,symbol\n",
        )

        val result = WindowsAwtChineseFontConfig.patchRuntimeImage(runtime)
        val wrote = assertIs<WindowsAwtChineseFontConfig.InstallResult.WroteRuntimeProperties>(result)
        assertEquals(lib.resolve("fontconfig.properties"), wrote.path)

        val loaded = Properties()
        Files.newInputStream(wrote.path).use { loaded.load(it) }
        assertTrue(WindowsAwtChineseFontConfig.alreadyPatched(loaded))
        assertEquals("alphabetic,dingbats,symbol", loaded.getProperty("sequence.allfonts.UTF-8"))

        val again = WindowsAwtChineseFontConfig.patchRuntimeImage(runtime)
        assertIs<WindowsAwtChineseFontConfig.InstallResult.AlreadyPatched>(again)
    }
}
