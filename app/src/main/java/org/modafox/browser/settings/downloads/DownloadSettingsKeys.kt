package org.modafox.browser.settings.downloads

object DownloadSettingsKeys {
    const val PREF_DOWNLOAD_LOCATION_MODE  = "download_location_mode"
    const val PREF_DOWNLOAD_CUSTOM_URI     = "download_custom_uri"
    const val PREF_DOWNLOAD_SAVED_LOCATIONS = "download_saved_locations"
    const val MODE_DEFAULT                 = "default"
    const val MODE_CUSTOM                  = "custom"
    const val PREF_UNMETERED_ONLY          = "download_unmetered_only"
    const val DEFAULT_UNMETERED_ONLY       = false
    const val PREF_SCHEDULE_ENABLED        = "download_schedule_enabled"
    const val DEFAULT_SCHEDULE_ENABLED     = false
    const val PREF_SCHEDULE_START_MINUTES  = "download_schedule_start_minutes"
    const val DEFAULT_SCHEDULE_START_MINUTES = 23 * 60
    const val PREF_SCHEDULE_END_MINUTES    = "download_schedule_end_minutes"
    const val DEFAULT_SCHEDULE_END_MINUTES = 7 * 60
    const val PREF_RETRY_ENABLED           = "download_retry_enabled"
    const val DEFAULT_RETRY_ENABLED        = true
    const val PREF_CONCURRENT_DOWNLOADS    = "download_concurrent_limit"
    const val DEFAULT_CONCURRENT_DOWNLOADS = 3
    const val PREF_SPEED_LIMIT_AMOUNT      = "download_speed_limit_amount"
    const val DEFAULT_SPEED_LIMIT_AMOUNT   = 0
    const val PREF_TOTAL_SPEED_LIMIT_AMOUNT = "download_total_speed_limit_amount"
    const val DEFAULT_TOTAL_SPEED_LIMIT_AMOUNT = 0
    const val PREF_TOTAL_SPEED_LIMIT_UNIT  = "download_total_speed_limit_unit"
    const val PREF_SPEED_LIMIT_UNIT        = "download_speed_limit_unit"
    const val PREF_HISTORY_INCOGNITO       = "download_history_incognito"
    const val DEFAULT_HISTORY_INCOGNITO    = true
    const val PREF_QUICK_DOWNLOAD          = "download_quick_download"
    const val DEFAULT_QUICK_DOWNLOAD       = false
    const val PREF_QUICK_DOWNLOAD_IMAGES   = "download_quick_download_images"
    const val DEFAULT_QUICK_DOWNLOAD_IMAGES = false
    const val PREF_DETECT_MEGA_LINKS       = "download_detect_mega_links"
    const val DEFAULT_DETECT_MEGA_LINKS    = true
    const val PREF_LIBRARY_GRID            = "download_library_grid"
    const val PREF_LIBRARY_VIEW_MODE       = "download_library_view_mode"
    const val PREF_KEEP_SCREEN_ON          = "download_keep_screen_on"
    const val DEFAULT_KEEP_SCREEN_ON       = false
    const val PREF_CATEGORIZE_DOWNLOADS    = "download_categorize_downloads"
    const val DEFAULT_CATEGORIZE_DOWNLOADS = false
    const val PREF_DUPLICATE_HANDLING      = "download_duplicate_handling"
    const val DUPLICATE_ASK                = "ask"
    const val DUPLICATE_ADD                = "duplicate"
    const val DUPLICATE_OVERWRITE          = "overwrite"
    const val DEFAULT_DUPLICATE_HANDLING   = DUPLICATE_ASK
}
