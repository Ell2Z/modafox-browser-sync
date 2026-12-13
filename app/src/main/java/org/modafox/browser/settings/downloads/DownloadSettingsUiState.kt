package org.modafox.browser.settings.downloads

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class DownloadSettingsDialog {
    LOCATION, SPEED_LIMIT, TOTAL_SPEED_LIMIT, DUPLICATE_HANDLING
}

class DownloadSettingsUiState(
    initialLocationMode: String,
    initialCustomUri: Uri?,
    initialSavedLocations: List<Uri>,
    initialCategorizeDownloads: Boolean,
    initialDuplicateHandling: String,
    initialUnmeteredOnly: Boolean,
    initialScheduleEnabled: Boolean,
    initialScheduleStartMinutes: Int,
    initialScheduleEndMinutes: Int,
    initialConcurrentDownloads: Int,
    initialSpeedLimitAmount: Int,
    initialSpeedLimitUnit: String,
    initialTotalSpeedLimitAmount: Int,
    initialTotalSpeedLimitUnit: String,
    initialRetryEnabled: Boolean,
    initialIgnoringBatteryOptimizations: Boolean,
    initialShowGrantAllFilesAccessRow: Boolean,
    initialAllFilesAccessGranted: Boolean,
    initialHistoryIncognito: Boolean,
    initialKeepScreenOn: Boolean,
    initialQuickDownload: Boolean,
    initialQuickDownloadImages: Boolean,
    initialDetectMegaLinks: Boolean,
    initialHideStatusBar: Boolean,
    initialHideSystemNavigation: Boolean
) {
    var locationMode by mutableStateOf(initialLocationMode)
    var customUri by mutableStateOf(initialCustomUri)
    var savedLocations by mutableStateOf(initialSavedLocations)
    var categorizeDownloads by mutableStateOf(initialCategorizeDownloads)
    var duplicateHandling by mutableStateOf(initialDuplicateHandling)
    var unmeteredOnly by mutableStateOf(initialUnmeteredOnly)

    var scheduleEnabled by mutableStateOf(initialScheduleEnabled)
    var scheduleStartMinutes by mutableStateOf(initialScheduleStartMinutes)
    var scheduleEndMinutes by mutableStateOf(initialScheduleEndMinutes)

    var concurrentDownloads by mutableStateOf(initialConcurrentDownloads)

    var speedLimitAmount by mutableStateOf(initialSpeedLimitAmount)
    var speedLimitUnit by mutableStateOf(initialSpeedLimitUnit)
    var totalSpeedLimitAmount by mutableStateOf(initialTotalSpeedLimitAmount)
    var totalSpeedLimitUnit by mutableStateOf(initialTotalSpeedLimitUnit)

    var retryEnabled by mutableStateOf(initialRetryEnabled)

    var ignoringBatteryOptimizations by mutableStateOf(initialIgnoringBatteryOptimizations)

    var showGrantAllFilesAccessRow by mutableStateOf(initialShowGrantAllFilesAccessRow)
    var allFilesAccessGranted by mutableStateOf(initialAllFilesAccessGranted)

    var historyIncognito by mutableStateOf(initialHistoryIncognito)
    var keepScreenOn by mutableStateOf(initialKeepScreenOn)
    var quickDownload by mutableStateOf(initialQuickDownload)
    var quickDownloadImages by mutableStateOf(initialQuickDownloadImages)
    var detectMegaLinks by mutableStateOf(initialDetectMegaLinks)
    var hideStatusBar by mutableStateOf(initialHideStatusBar)
    var hideSystemNavigation by mutableStateOf(initialHideSystemNavigation)

    var openDialog by mutableStateOf<DownloadSettingsDialog?>(null)
}
