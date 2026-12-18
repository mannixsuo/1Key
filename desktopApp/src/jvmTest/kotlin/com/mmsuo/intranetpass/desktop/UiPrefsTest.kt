package com.mmsuo.intranetpass.desktop

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UiPrefsTest {
    @Test
    fun checklistDismissPersists() {
        val dir = Files.createTempDirectory("intranet-pass-ui-prefs")
        assertFalse(UiPrefs.isFirstRunChecklistDismissed(dir))
        UiPrefs.dismissFirstRunChecklist(dir)
        assertTrue(UiPrefs.isFirstRunChecklistDismissed(dir))
    }

    @Test
    fun firstTrayHideToastOnlyOnce() {
        val dir = Files.createTempDirectory("intranet-pass-ui-tray")
        assertTrue(UiPrefs.consumeFirstTrayHideToast(dir))
        assertFalse(UiPrefs.consumeFirstTrayHideToast(dir))
    }
}
