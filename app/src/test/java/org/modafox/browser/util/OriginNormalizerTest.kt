package org.modafox.browser.util

import org.junit.Assert.assertEquals
import org.junit.Test

class OriginNormalizerTest {

    @Test
    fun extractHost_handlesFullUrlsAndPaths() {
        assertEquals("example.com", extractHost("https://example.com/path?q=1#frag"))
        assertEquals("sub.example.com", extractHost("http://SUB.EXAMPLE.COM:8080/test"))
    }

    @Test
    fun extractHost_handlesBareHostsAndUserInfo() {
        assertEquals("example.com", extractHost("  Example.com/login  "))
        assertEquals("example.org", extractHost("https://user:pass@Example.org:443/a"))
        assertEquals("", extractHost("   "))
    }

    @Test
    fun extractHost_handlesMalformedInputFallback() {
        assertEquals("bad host", extractHost("http://user@bad host:9999/path?x=1#y"))
    }
}
