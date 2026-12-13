package org.modafox.browser.util

import java.util.Locale

fun formatFileSize(bytes: Long): String {
    val kb = 1024.0
    val mb = kb * kb
    val gb = mb * kb
    return when {
        bytes >= gb -> String.format(Locale.US, "%.1f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}

fun formatStorageBytes(bytes: Long): String {
    val kb = 1024.0
    val mb = kb * kb
    val gb = mb * kb
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.2f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.2f KB", bytes / kb)
        else -> "$bytes B"
    }
}
