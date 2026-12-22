package org.modafox.browser.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException

class BackupCryptoAndInspectTest {

    private fun buildTestZip(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun encryptAndDecryptRoundTripAndTamperRejection() {
        val plain = "ModaFox backup payload with UTF-8 Türkçe & 日本語".toByteArray(Charsets.UTF_8)
        val encrypted = BackupCrypto.encrypt(plain, "secret123".toCharArray(), iterations = 10_000)

        assertTrue(BackupCrypto.isEncrypted(encrypted))
        assertFalse(BackupCrypto.isEncrypted(plain))
        assertArrayEquals(plain, BackupCrypto.decrypt(encrypted, "secret123".toCharArray()))

        // Wrong password must fail authentication
        val wrongPwFailed = runCatching {
            BackupCrypto.decrypt(encrypted, "wrong123".toCharArray())
        }.exceptionOrNull() is AEADBadTagException
        assertTrue(wrongPwFailed)

        // Tampered header (AAD) must fail authentication
        val tamperedHeader = encrypted.copyOf()
        tamperedHeader[10] = (tamperedHeader[10].toInt() xor 0xFF).toByte()
        val headerTamperFailed = runCatching {
            BackupCrypto.decrypt(tamperedHeader, "secret123".toCharArray())
        }.exceptionOrNull() is AEADBadTagException
        assertTrue(headerTamperFailed)

        // Tampered ciphertext must fail authentication
        val tamperedBody = encrypted.copyOf()
        tamperedBody[tamperedBody.lastIndex] = (tamperedBody[tamperedBody.lastIndex].toInt() xor 0xFF).toByte()
        val bodyTamperFailed = runCatching {
            BackupCrypto.decrypt(tamperedBody, "secret123".toCharArray())
        }.exceptionOrNull() is AEADBadTagException
        assertTrue(bodyTamperFailed)
    }

    @Test
    fun zipReaderAndEncryptedInspectGuardrails() {
        val zip = buildTestZip(
            mapOf(
                "manifest.json" to """{"formatVersion":1}""",
                "favorites/home_tiles.json" to "[]",
                "favorites/icons/tile_icon_1.png" to "png"
            )
        )
        val parsed = BackupImporter.readZipEntries(zip)
        assertNotNull(parsed)
        assertEquals(3, parsed!!.size)
        assertEquals("""{"formatVersion":1}""", String(parsed["manifest.json"]!!, Charsets.UTF_8))

        // Encrypted inspect without password and with wrong password
        val enc = BackupCrypto.encrypt(zip, "pass99".toCharArray(), iterations = 10_000)
        assertTrue(BackupImporter.inspectBytes(enc) is BackupInspectResult.NeedsPassword)
        assertTrue(BackupImporter.inspectBytes(enc, "bad".toCharArray()) is BackupInspectResult.WrongPassword)

        // Zip-slip path traversal and absolute paths rejected cleanly
        val evilTraversal = buildTestZip(mapOf("../evil.txt" to "nope", "manifest.json" to "{}"))
        assertNull(BackupImporter.readZipEntries(evilTraversal))
        assertTrue(BackupImporter.inspectBytes(evilTraversal) is BackupInspectResult.Invalid)

        val evilAbs = buildTestZip(mapOf("/etc/passwd" to "nope"))
        assertNull(BackupImporter.readZipEntries(evilAbs))

        val evilBackslash = buildTestZip(mapOf("a\\b.txt" to "nope"))
        assertNull(BackupImporter.readZipEntries(evilBackslash))

        // Missing manifest rejected cleanly
        val noManifest = buildTestZip(mapOf("bookmarks.json" to "{}"))
        assertTrue(BackupImporter.inspectBytes(noManifest) is BackupInspectResult.Invalid)
    }

    @Test
    fun excludedPrefKeysNeverExportSensitiveOrDeviceSpecificKeys() {
        assertTrue(BackupExporter.isExcludedPrefKey("app_lock"))
        assertTrue(BackupExporter.isExcludedPrefKey("app_lock_mode"))
        assertTrue(BackupExporter.isExcludedPrefKey("download_custom_uri"))
        assertTrue(BackupExporter.isExcludedPrefKey("homepage_wallpaper_path"))
        assertTrue(BackupExporter.isExcludedPrefKey("setup_complete"))
        assertFalse(BackupExporter.isExcludedPrefKey("app_theme"))
        assertFalse(BackupExporter.isExcludedPrefKey("address_bar_position"))
    }

    @Test
    fun securityValidatorsBlockSpoofedAmoUrlsUnsafeSchemesAndFakePngs() {
        // AMO host & slug validation
        assertEquals(
            "ublock-origin",
            BackupImporter.extractSafeAmoSlug("https://addons.mozilla.org/en-US/firefox/addon/ublock-origin/")
        )
        assertNull(BackupImporter.extractSafeAmoSlug("https://evil.com/addons.mozilla.org/firefox/addon/ublock-origin/"))
        assertNull(BackupImporter.extractSafeAmoSlug("http://addons.mozilla.org/en-US/firefox/addon/ublock-origin/"))
        assertNull(BackupImporter.extractSafeAmoSlug("https://addons.mozilla.org/firefox/addon/.."))
        assertTrue(BackupImporter.isTrustedAmoDownloadUrl("https://addons.mozilla.org/firefox/downloads/file/123/ext.xpi"))
        assertFalse(BackupImporter.isTrustedAmoDownloadUrl("https://addons.mozilla.org.evil.com/ext.xpi"))
        assertFalse(BackupImporter.isTrustedAmoDownloadUrl("http://addons.mozilla.org/ext.xpi"))

        // URL scheme allowlists
        assertTrue(BackupImporter.isAllowedUrl("https://example.com"))
        assertTrue(BackupImporter.isAllowedUrl("http://example.com"))
        assertTrue(BackupImporter.isAllowedUrl("about:blank"))
        assertFalse(BackupImporter.isAllowedUrl("file:///etc/passwd"))
        assertFalse(BackupImporter.isAllowedUrl("content://org.modafox.browser.fileprovider/x"))
        assertFalse(BackupImporter.isAllowedUrl("intent://foo#Intent;end"))
        assertFalse(BackupImporter.isAllowedUrl("javascript:alert(1)", allowBookmarklet = false))
        assertTrue(BackupImporter.isAllowedUrl("javascript:alert(1)", allowBookmarklet = true))

        // Settings string filter
        assertTrue(BackupImporter.isUnsafeSettingString("content://com.android.externalstorage/tree/1"))
        assertTrue(BackupImporter.isUnsafeSettingString("file:///data/local/tmp/a"))
        assertTrue(BackupImporter.isUnsafeSettingString("javascript:void(0)"))
        assertFalse(BackupImporter.isUnsafeSettingString("https://dns.quad9.net/dns-query"))

        // PNG magic validation
        val validPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00)
        assertTrue(BackupImporter.isSafePng(validPng))
        assertFalse(BackupImporter.isSafePng("not a png image".toByteArray()))
        assertFalse(BackupImporter.isSafePng(ByteArray(4)))
    }
}
