package org.modafox.browser.util

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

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

private val LANG_SUBDOMAIN_REGEX = Regex("^[a-zA-Z]{2,3}$")
private val SECOND_LEVEL_PUBLIC_SUFFIXES = setOf(
    "co", "com", "org", "net", "gov", "edu", "ac", "mil", "ne", "or", "go", "gr", "lg", "sch", "nic", "gen", "web"
)

private fun isBareTwoLabelPublicSuffix(host: String): Boolean {
    val parts = host.split('.')
    return parts.size == 2 && parts[1].length == 2 && parts[0].lowercase() in SECOND_LEVEL_PUBLIC_SUFFIXES
}

private fun safeTopPrivateDomain(host: String): String? =
    runCatching { "https://$host".toHttpUrlOrNull()?.topPrivateDomain() }.getOrNull()

/**
 * Strips common mobile host prefixes when switching a page to Desktop Mode:
 * - Leading `m.` or `mobile.` (e.g. `m.youtube.com` -> `youtube.com`)
 * - Language-prefixed `.m.` (e.g. `en.m.wikipedia.org` -> `en.wikipedia.org`)
 */
fun stripMobileSubdomain(url: String): String {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd <= 0) return url
    val scheme = url.substring(0, schemeEnd).lowercase()
    if (scheme != "http" && scheme != "https") return url

    val authStart = schemeEnd + 3
    var authEnd = url.length
    for (i in authStart until url.length) {
        val c = url[i]
        if (c == '/' || c == '?' || c == '#') {
            authEnd = i
            break
        }
    }
    val authority = url.substring(authStart, authEnd)
    val atIdx = authority.lastIndexOf('@')
    val hostPortStart = if (atIdx >= 0) authStart + atIdx + 1 else authStart
    val hostPort = url.substring(hostPortStart, authEnd)
    if (hostPort.startsWith("[")) return url // IPv6 literal
    val colonIdx = hostPort.indexOf(':')
    val hostEnd = if (colonIdx >= 0) hostPortStart + colonIdx else authEnd
    val host = url.substring(hostPortStart, hostEnd)
    val newHost = stripMobileHostPrefix(host) ?: return url
    return url.substring(0, hostPortStart) + newHost + url.substring(hostEnd)
}

private fun stripMobileHostPrefix(host: String): String? {
    val labels = host.split('.')
    if (labels.size < 3) return null
    val candidate = when {
        labels[0].equals("m", ignoreCase = true) || labels[0].equals("mobile", ignoreCase = true) ->
            labels.drop(1).joinToString(".")
        labels.size >= 4 && labels[1].equals("m", ignoreCase = true) && LANG_SUBDOMAIN_REGEX.matches(labels[0]) ->
            (listOf(labels[0]) + labels.drop(2)).joinToString(".")
        else -> return null
    }
    val originalDomain = safeTopPrivateDomain(host)
    if (originalDomain != null) {
        val candidateDomain = safeTopPrivateDomain(candidate)
        if (candidateDomain == null || !candidateDomain.equals(originalDomain, ignoreCase = true)) {
            return null
        }
    } else if (isBareTwoLabelPublicSuffix(candidate)) {
        return null
    }
    return candidate
}

private fun canonicalDesktopMobileHost(host: String): String {
    val lower = host.lowercase()
    val noMobile = stripMobileHostPrefix(lower) ?: lower
    val labels = noMobile.split('.')
    return if (labels.size >= 3 && labels[0] == "www") labels.drop(1).joinToString(".") else noMobile
}

/**
 * Returns true when [currentUrl] is the same page as [preDesktopUrl] (same host ignoring
 * `www.`/`m.`/`mobile.`/`<lang>.m.` prefixes, same path, and every query pair from
 * [preDesktopUrl] still present in [currentUrl]), ignoring extra parameters added by redirects.
 */
fun matchesPreDesktopUrl(preDesktopUrl: String, currentUrl: String): Boolean {
    val saved = preDesktopUrl.toHttpUrlOrNull() ?: return false
    val current = currentUrl.toHttpUrlOrNull() ?: return false
    if (saved == current) return false
    if (canonicalDesktopMobileHost(saved.host) != canonicalDesktopMobileHost(current.host)) return false
    val savedPath = saved.encodedPath.ifEmpty { "/" }
    val currentPath = current.encodedPath.ifEmpty { "/" }
    if (savedPath != currentPath) return false
    for (name in saved.queryParameterNames) {
        val remaining = current.queryParameterValues(name).toMutableList()
        for (value in saved.queryParameterValues(name)) {
            if (!remaining.remove(value)) return false
        }
    }
    return true
}
