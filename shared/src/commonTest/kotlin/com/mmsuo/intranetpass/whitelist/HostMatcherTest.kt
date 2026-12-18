package com.mmsuo.intranetpass.whitelist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
    fun normalizeAcceptsIpv4AndIpv6() {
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
}
