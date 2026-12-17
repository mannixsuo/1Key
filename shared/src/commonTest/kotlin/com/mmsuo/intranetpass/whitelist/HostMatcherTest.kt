package com.mmsuo.intranetpass.whitelist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HostMatcherTest {
    @Test
    fun normalizeStripsSchemePortAndPath() {
        assertEquals("portal.intranet.local", HostMatcher.normalize("https://Portal.Intranet.Local:8443/login"))
    }

    @Test
    fun normalizeRejectsBlank() {
        assertNull(HostMatcher.normalize("   "))
    }

    @Test
    fun whitelistMatchesExactHostOnly() {
        val whitelist = DomainWhitelist()
        whitelist.add("https://oa.example.local:443")
        assertTrue(whitelist.matches("oa.example.local"))
        assertFalse(whitelist.matches("app.oa.example.local"))
        assertFalse(whitelist.matches("example.local"))
    }
}
