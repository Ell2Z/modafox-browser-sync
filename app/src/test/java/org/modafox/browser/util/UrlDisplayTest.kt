package org.modafox.browser.util

import org.junit.Assert.assertEquals
import org.junit.Test

class UrlDisplayTest {

    @Test
    fun stripUrlForDisplay_stripsHttpSchemeWwwAndTrailingSlash() {
        assertEquals("example.com", stripUrlForDisplay("https://www.example.com/"))
        assertEquals("example.com/docs", stripUrlForDisplay("http://example.com/docs/"))
        assertEquals("sub.example.com/a", stripUrlForDisplay("HTTPS://WWW.sub.example.com/a"))
    }

    @Test
    fun stripUrlForDisplay_formatsLocalFileUrls() {
        assertEquals("Local · index.html", stripUrlForDisplay("file:///index.html"))
        assertEquals("file:///", stripUrlForDisplay("file:///"))
    }

    @Test
    fun stripUrlForDisplay_leavesNonHttpSchemesUntouched() {
        assertEquals("about:blank", stripUrlForDisplay("about:blank"))
        assertEquals("data:text/plain,hi", stripUrlForDisplay("data:text/plain,hi"))
    }
}
