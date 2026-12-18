package org.modafox.browser.setup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.modafox.browser.R
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.extensions.ModaFoxExtensions
import java.io.File
import org.modafox.browser.util.runQuietly

class SetupAddon(
    val id: String,
    val slug: String,
    val nameRes: Int,
    val descRes: Int,
    val icon: ImageVector,
    val recommended: Boolean
) {
    val downloadUrl: String get() = "https://addons.mozilla.org/firefox/downloads/latest/$slug/latest.xpi"
}

internal val SetupAddons = listOf(
    SetupAddon("uBlock0@raymondhill.net", "ublock-origin", R.string.setup_addon_ublock_name, R.string.setup_addon_ublock, Icons.Outlined.Block, true),
    SetupAddon("addon@darkreader.org", "darkreader", R.string.setup_addon_darkreader_name, R.string.setup_addon_darkreader, Icons.Outlined.DarkMode, true),
    SetupAddon("sponsorBlocker@ajay.app", "sponsorblock", R.string.setup_addon_sponsorblock_name, R.string.setup_addon_sponsorblock, Icons.Outlined.FastForward, true),
    SetupAddon("{58c32ac4-0d6c-4d6f-ae2c-96aaf8ffcb66}", "google-search-fixer", R.string.setup_addon_google_search_fixer_name, R.string.setup_addon_google_search_fixer, Icons.Outlined.Search, false),
    SetupAddon("{446900e4-71c2-419f-a6a7-df9c091e268b}", "bitwarden-password-manager", R.string.setup_addon_bitwarden_name, R.string.setup_addon_bitwarden, Icons.Outlined.Password, false),
    SetupAddon("idcac-pub@guus.ninja", "istilldontcareaboutcookies", R.string.setup_addon_cookies_name, R.string.setup_addon_cookies, Icons.Outlined.Cookie, false),
    SetupAddon("{036a55b4-5e72-4d05-a06c-cba2dfcc134a}", "traduzir-paginas-web", R.string.setup_addon_twp_name, R.string.setup_addon_twp, Icons.Outlined.Translate, false),
    SetupAddon("{aecec67f-0d10-4fa7-b7c7-609a2db280cf}", "violentmonkey", R.string.setup_addon_violentmonkey_name, R.string.setup_addon_violentmonkey, Icons.Outlined.Code, false)
)

internal object AddonIconCache {
    val icons = mutableStateMapOf<String, ImageBitmap>()
    private val loading = HashSet<String>()

    suspend fun load(context: Context, slug: String) {
        if (icons.containsKey(slug) || !loading.add(slug)) return
        val appContext = context.applicationContext
        val bitmap = withContext(Dispatchers.IO) { readOrFetch(appContext, slug) }
        loading.remove(slug)
        if (bitmap != null) icons[slug] = bitmap.asImageBitmap()
    }

    private fun readOrFetch(context: Context, slug: String): Bitmap? = runCatching {
        val dir = File(context.cacheDir, "setup_addon_icons").apply { mkdirs() }
        val file = File(dir, "$slug.png")
        if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)?.let { return@runCatching it }
        }
        val detail = JSONObject(httpText("https://addons.mozilla.org/api/v5/addons/addon/$slug/"))
        val sizes = detail.optJSONObject("icons")
        val iconUrl = listOf("128", "64").firstNotNullOfOrNull { size -> sizes?.optString(size)?.takeIf { it.startsWith("https://") } }
            ?: detail.optString("icon_url").takeIf { it.startsWith("https://") }
            ?: return@runCatching null
        val bitmap = httpBitmap(iconUrl) ?: return@runCatching null
        runQuietly { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        bitmap
    }.getOrNull()

    private fun httpText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        return ModaFoxDownloadManager.httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            response.body.string()
        }
    }

    private fun httpBitmap(url: String): Bitmap? {
        val request = Request.Builder().url(url).build()
        return ModaFoxDownloadManager.httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            response.body.byteStream().use { BitmapFactory.decodeStream(it) }
        }
    }
}

@Composable
internal fun rememberAddonIcon(addon: SetupAddon): ImageBitmap? {
    val context = LocalContext.current
    LaunchedEffect(addon.slug) { AddonIconCache.load(context, addon.slug) }
    return ModaFoxExtensions.icons[addon.id] ?: AddonIconCache.icons[addon.slug]
}

@Composable
internal fun isAddonInstalled(addon: SetupAddon): Boolean {
    val name = stringResource(addon.nameRes)
    return ModaFoxExtensions.extensions.any { it.id == addon.id || it.name.equals(name, ignoreCase = true) }
}
