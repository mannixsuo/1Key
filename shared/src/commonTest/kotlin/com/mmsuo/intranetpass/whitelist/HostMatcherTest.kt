package com.mmsuo.intranetpass.whitelist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HostMatcherTest {
    @Test
    fun normalizeKeepsNonDefaultPortAndStripsSchemeAndPath() {
        assertEquals("portal.intranet.local:8443", HostMatcher.normalize("https://Portal.Intranet.Local:8443/login"))
    }

    @Test
    fun normalizeOmitsDefaultPorts() {
        assertEquals("oa.example.local", HostMatcher.normalize("http://oa.example.local:80/login"))
        assertEquals("oa.example.local", HostMatcher.normalize("https://oa.example.local:443/login"))
        assertEquals("oa.example.local:443", HostMatcher.normalize("http://oa.example.local:443/login"))
    }

    @Test
    fun normalizeKeepsExplicitPortWithoutScheme() {
        assertEquals("app.intranet.local:8080", HostMatcher.normalize("app.intranet.local:8080"))
        assertEquals("app.intranet.local:80", HostMatcher.normalize("app.intranet.local:80"))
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
        assertEquals("10.0.0.8:8080", HostMatcher.normalize("http://10.0.0.8:8080/login"))
        assertEquals("[::1]:8443", HostMatcher.normalize("[::1]:8443"))
        assertEquals("2001:db8::1", HostMatcher.normalize("https://[2001:db8::1]/login"))
        assertEquals("[2001:db8::1]:8443", HostMatcher.normalize("https://[2001:db8::1]:8443/login"))
    }

    @Test
    fun normalizeRejectsOutOfRangePort() {
        assertNull(HostMatcher.normalize("app.intranet.local:0"))
        assertNull(HostMatcher.normalize("app.intranet.local:65536"))
    }

    @Test
    fun normalizeRejectsWildcards() {
        assertNull(HostMatcher.normalize("*.intranet.local"))
        assertNull(HostMatcher.normalize("portal.*.local"))
        assertNull(HostMatcher.normalize("oa?.example.local"))
    }
}
