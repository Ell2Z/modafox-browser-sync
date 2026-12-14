package org.modafox.browser.util

fun stripUrlForDisplay(url: String): String {
    if (url.startsWith("file:///", ignoreCase = true)) {
        val name = url.substring(8)
        return if (name.isNotEmpty()) "Local · $name" else url
    }
    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) return url
    val withoutScheme = url.substringAfter("://")
    val withoutWww = if (withoutScheme.startsWith("www.", ignoreCase = true)) withoutScheme.substring(4) else withoutScheme
    return withoutWww.removeSuffix("/").ifEmpty { url }
}
