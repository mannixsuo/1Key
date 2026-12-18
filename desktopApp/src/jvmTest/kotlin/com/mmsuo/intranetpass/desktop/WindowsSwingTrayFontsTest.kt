package com.mmsuo.intranetpass.desktop

import java.awt.Font
import kotlin.test.Test
import kotlin.test.assertEquals

class WindowsSwingTrayFontsTest {
    @Test
    fun prefersMicrosoftYaHeiUiWhenAvailable() {
        val family = WindowsSwingTrayFonts.resolveFamily(
            availableFamilies = setOf("Arial", "Microsoft YaHei UI", "SimSun"),
        )
        assertEquals("Microsoft YaHei UI", family)
    }

    @Test
    fun fallsBackToYaHeiThenSimSunThenDialog() {
        assertEquals(
            "Microsoft YaHei",
            WindowsSwingTrayFonts.resolveFamily(setOf("Microsoft YaHei", "SimSun")),
        )
        assertEquals(
            "SimSun",
            WindowsSwingTrayFonts.resolveFamily(setOf("Arial", "SimSun")),
        )
        assertEquals(
            Font.DIALOG,
            WindowsSwingTrayFonts.resolveFamily(setOf("Arial", "Segoe UI")),
        )
    }

    @Test
    fun menuFontUsesResolvedFamily() {
        val font = WindowsSwingTrayFonts.menuFont(
            size = 14,
            availableFamilies = setOf("微软雅黑"),
        )
        // getName() is the requested family; getFamily() may remap if the face is absent.
        assertEquals("微软雅黑", font.name)
        assertEquals(14, font.size)
        assertEquals(Font.PLAIN, font.style)
    }
}
