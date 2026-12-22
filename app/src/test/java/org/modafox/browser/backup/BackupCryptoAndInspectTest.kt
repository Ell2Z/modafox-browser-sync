package org.modafox.browser.backup

import org.json.JSONArray
import org.json.JSONObject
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

    @Test
    fun homeTileCountReplaceOrderAndMergeSideBySide() {
        val defaultTiles = JSONArray()
            .put(JSONObject().put("type", "action").put("id", "a1").put("action", "bookmarks"))
            .put(JSONObject().put("type", "action").put("id", "a2").put("action", "history"))
            .put(JSONObject().put("type", "action").put("id", "a3").put("action", "downloads"))
            .put(JSONObject().put("type", "action").put("id", "a4").put("action", "extensions"))
            .put(JSONObject().put("type", "site").put("id", "s1").put("url", "https://www.facebook.com").put("title", "Facebook").put("icon", false))
            .put(JSONObject().put("type", "site").put("id", "s2").put("url", "https://www.youtube.com").put("title", "YouTube").put("icon", false))
            .put(JSONObject().put("type", "site").put("id", "s3").put("url", "https://github.com").put("title", "GitHub").put("icon", false))

        assertEquals(7, BackupImporter.countHomeTiles(defaultTiles))

        // User removed all 7 defaults and set 6 custom shortcuts in specific positions (with 1 custom icon & 1 folder)
        val userBackupTiles = JSONArray()
            .put(JSONObject().put("type", "site").put("id", "u1").put("url", "https://news.ycombinator.com").put("title", "HN").put("icon", true))
            .put(JSONObject().put("type", "site").put("id", "u2").put("url", "https://wikipedia.org").put("title", "Wiki").put("icon", false))
            .put(JSONObject().put("type", "site").put("id", "s3").put("url", "https://github.com").put("title", "GitHub").put("icon", false))
            .put(JSONObject().put("type", "site").put("id", "s1").put("url", "https://reddit.com").put("title", "Reddit").put("icon", true))
            .put(
                JSONObject()
                    .put("type", "folder")
                    .put("id", "f1")
                    .put("name", "Dev")
                    .put(
                        "sites",
                        JSONArray()
                            .put(JSONObject().put("type", "site").put("id", "u5").put("url", "https://kotlinlang.org").put("title", "Kotlin").put("icon", false))
                            .put(JSONObject().put("type", "site").put("id", "u6").put("url", "https://developer.android.com").put("title", "Android").put("icon", false))
                    )
            )
            // Unsafe URL must be stripped cleanly
            .put(JSONObject().put("type", "site").put("id", "bad").put("url", "javascript:alert(1)").put("title", "Bad").put("icon", false))

        // Replace mode preserves exact positions & drops unsafe entries
        val (replaced, replacedCount) = BackupImporter.sanitizeHomeTiles(userBackupTiles)
        assertEquals(6, replacedCount)
        assertEquals(5, replaced.length())
        assertEquals("https://news.ycombinator.com", replaced.getJSONObject(0).getString("url"))
        assertEquals("https://wikipedia.org", replaced.getJSONObject(1).getString("url"))
        assertEquals("https://github.com", replaced.getJSONObject(2).getString("url"))
        assertEquals("https://reddit.com", replaced.getJSONObject(3).getString("url"))
        assertEquals("folder", replaced.getJSONObject(4).getString("type"))
        assertEquals("Dev", replaced.getJSONObject(4).getString("name"))

        // Merge mode keeps all 7 existing defaults in place and appends non-duplicate user tiles side-by-side
        val (merged, addedCount, iconRemap) = BackupImporter.mergeHomeTiles(defaultTiles, userBackupTiles)
        // GitHub is deduplicated; HN, Wiki, Reddit + 2 folder sites = 5 added
        assertEquals(5, addedCount)
        assertEquals(11, merged.length())
        // First 7 positions are untouched defaults
        assertEquals("bookmarks", merged.getJSONObject(0).getString("action"))
        assertEquals("https://github.com", merged.getJSONObject(6).getString("url"))
        // Newly added tiles follow side-by-side in backup order
        assertEquals("https://news.ycombinator.com", merged.getJSONObject(7).getString("url"))
        assertEquals("https://wikipedia.org", merged.getJSONObject(8).getString("url"))
        assertEquals("https://reddit.com", merged.getJSONObject(9).getString("url"))
        assertEquals("Dev", merged.getJSONObject(10).getString("name"))
        // Colliding custom-icon tile ID ("s1") must be remapped so it does not overwrite existing tile IDs
        val redditId = merged.getJSONObject(9).getString("id")
        assertTrue(redditId != "s1")
        assertEquals(redditId, iconRemap["s1"])

        // Legacy backup with manifest favorites=0 still recounts favorites from favorites/home_tiles.json
        val legacyZip = buildTestZip(
            mapOf(
                "manifest.json" to """{"formatVersion":1,"counts":{"favorites":0}}""",
                "favorites/home_tiles.json" to replaced.toString()
            )
        )
        val inspected = BackupImporter.inspectBytes(legacyZip) as BackupInspectResult.Ready
        assertEquals(6, inspected.preview.counts.favorites)
    }
}
