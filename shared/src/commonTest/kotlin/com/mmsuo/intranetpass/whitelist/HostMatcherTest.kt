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
    fun normalizeStripsUserInfo() {
        assertEquals("oa.example.local", HostMatcher.normalize("https://user:pass@oa.example.local:443/login"))
    }

    @Test
    fun normalizeKeepsIpv4AndIpv6() {
        assertEquals("10.0.0.8", HostMatcher.normalize("http://10.0.0.8:8080/login"))
        assertEquals("::1", HostMatcher.normalize("[::1]:8443"))
        assertEquals("2001:db8::1", HostMatcher.normalize("https://[2001:db8::1]/login"))
    }

    @Test
    fun normalizeRejectsWildcards() {
        assertNull(HostMatcher.normalize("*.intranet.local"))
        assertNull(HostMatcher.normalize("portal.*.local"))
        assertNull(HostMatcher.normalize("oa?.example.local"))
    }

    @Test
    fun whitelistMatchesExactHostOnly() {
        val whitelist = DomainWhitelist()
        whitelist.add("https://oa.example.local:443")
        assertTrue(whitelist.matches("oa.example.local"))
        assertTrue(whitelist.matches("https://OA.example.local:8443/login"))
        assertFalse(whitelist.matches("app.oa.example.local"))
        assertFalse(whitelist.matches("example.local"))
        assertFalse(whitelist.matches("oa.example.local.evil"))
    }

    @Test
    fun whitelistRejectsWildcardEntries() {
        val whitelist = DomainWhitelist()
        assertTrue(whitelist.add("*.intranet.local").isFailure)
        assertTrue(whitelist.hosts().isEmpty())
    }

    @Test
    fun whitelistAddRemoveAndReplaceRoundTrip() {
        val whitelist = DomainWhitelist()
        assertEquals("portal.intranet.local", whitelist.add("https://Portal.Intranet.Local:8443").getOrThrow())
        whitelist.add("oa.example.local").getOrThrow()
        whitelist.add("portal.intranet.local").getOrThrow()
        assertEquals(listOf("portal.intranet.local", "oa.example.local"), whitelist.hosts())

        whitelist.remove("HTTPS://portal.intranet.local/login")
        assertEquals(listOf("oa.example.local"), whitelist.hosts())

        whitelist.replaceAll(listOf("mail.intranet.local:443", "*.skip.me", "MAIL.intranet.local"))
        assertEquals(listOf("mail.intranet.local"), whitelist.hosts())
    }
}
