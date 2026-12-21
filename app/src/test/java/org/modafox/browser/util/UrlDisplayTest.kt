package org.modafox.browser.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun stripMobileSubdomain_stripsCommonMobilePrefixes() {
        assertEquals("https://youtube.com/watch?v=1", stripMobileSubdomain("https://m.youtube.com/watch?v=1"))
        assertEquals("https://twitter.com/home#top", stripMobileSubdomain("https://mobile.twitter.com/home#top"))
        assertEquals("https://en.wikipedia.org/wiki/Firefox", stripMobileSubdomain("https://en.m.wikipedia.org/wiki/Firefox"))
        assertEquals("https://bbc.co.uk/news", stripMobileSubdomain("https://m.bbc.co.uk/news"))
        assertEquals("http://example.com:8080/a", stripMobileSubdomain("http://m.example.com:8080/a"))
    }

    @Test
    fun stripMobileSubdomain_preservesNonMobileAndShortHosts() {
        assertEquals("https://m.com/", stripMobileSubdomain("https://m.com/"))
        assertEquals("https://mobile.co.uk/", stripMobileSubdomain("https://mobile.co.uk/"))
        assertEquals("https://m.com.br/login", stripMobileSubdomain("https://m.com.br/login"))
        assertEquals("https://www.youtube.com/", stripMobileSubdomain("https://www.youtube.com/"))
        assertEquals("https://mail.google.com/", stripMobileSubdomain("https://mail.google.com/"))
        assertEquals("about:blank", stripMobileSubdomain("about:blank"))
    }

    @Test
    fun matchesPreDesktopUrl_matchesRedirectedSamePageWithExtraParams() {
        assertTrue(matchesPreDesktopUrl("https://m.youtube.com/", "https://www.youtube.com/?app=desktop"))
        assertTrue(
            matchesPreDesktopUrl(
                "https://m.youtube.com/watch?v=abc",
                "https://www.youtube.com/watch?app=desktop&v=abc"
            )
        )
        assertTrue(
            matchesPreDesktopUrl(
                "https://en.m.wikipedia.org/wiki/Firefox",
                "https://en.wikipedia.org/wiki/Firefox"
            )
        )
        assertTrue(matchesPreDesktopUrl("https://m.example.com/a?x=1", "https://example.com/a?x=1&mode=full"))
    }

    @Test
    fun matchesPreDesktopUrl_rejectsDifferentPageQueryOrSameUrl() {
        assertFalse(matchesPreDesktopUrl("https://m.youtube.com/", "https://www.youtube.com/watch?v=abc"))
        assertFalse(
            matchesPreDesktopUrl(
                "https://m.youtube.com/watch?v=abc",
                "https://www.youtube.com/watch?v=xyz"
            )
        )
        assertFalse(matchesPreDesktopUrl("https://m.youtube.com/", "https://example.com/"))
        assertFalse(matchesPreDesktopUrl("https://m.youtube.com/", "https://m.youtube.com/"))
        assertFalse(
            matchesPreDesktopUrl(
                "https://m.example.com/a?x=1&x=2",
                "https://example.com/a?x=1&x=1"
            )
        )
        assertFalse(matchesPreDesktopUrl("about:blank", "https://example.com/"))
    }
}
