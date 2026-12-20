package org.modafox.browser.util

import org.junit.Assert.assertEquals
import org.junit.Test

class SizeFormatterTest {

    @Test
    fun formatFileSize_formatsAllUnits() {
        assertEquals("0 B", formatFileSize(0L))
        assertEquals("512 B", formatFileSize(512L))
        assertEquals("1.0 KB", formatFileSize(1024L))
        assertEquals("1.5 MB", formatFileSize((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.0 GB", formatFileSize(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun formatStorageBytes_usesTwoDecimalPrecision() {
        assertEquals("42 B", formatStorageBytes(42L))
        assertEquals("1.50 KB", formatStorageBytes(1536L))
        assertEquals("2.25 MB", formatStorageBytes((2.25 * 1024 * 1024).toLong()))
        assertEquals("1.00 GB", formatStorageBytes(1024L * 1024 * 1024))
    }
}
