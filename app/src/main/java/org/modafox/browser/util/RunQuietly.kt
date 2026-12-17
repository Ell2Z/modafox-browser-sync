package org.modafox.browser.util

/**
 * Executes [block] and discards any thrown [Throwable], returning [Unit].
 * Intended for fire-and-forget cleanup/best-effort calls so Kotlin's return-value
 * checker continues flagging ignored `Result` values elsewhere.
 */
inline fun runQuietly(block: () -> Unit) {
    try {
        block()
    } catch (_: Throwable) {
    }
}
