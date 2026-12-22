package org.modafox.browser.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import java.io.File

sealed interface UpdateFlowStep {
    data object None : UpdateFlowStep
    data object Checking : UpdateFlowStep
    data object NoUpdate : UpdateFlowStep
    data object CheckFailed : UpdateFlowStep
    data class Available(
        val version: String,
        val currentVersion: String,
        val versionCode: Long,
        val changelog: String,
        val downloadUrl: String?,
        val expectedSha256: String?
    ) : UpdateFlowStep
    data object Downloading : UpdateFlowStep
    data class DownloadFailed(
        val version: String,
        val versionCode: Long,
        val downloadUrl: String,
        val expectedSha256: String?,
        val checksumMismatch: Boolean
    ) : UpdateFlowStep
    data class InstallPermissionRequired(val apkFile: File) : UpdateFlowStep
}

class DownloadProgressState {
    var statusText by mutableStateOf("")
    var isIndeterminate by mutableStateOf(true)
    var isVerifying by mutableStateOf(false)
    var hasChecksum by mutableStateOf(false)
    var progressFraction by mutableFloatStateOf(0f)
    var percentage by mutableIntStateOf(0)
    var sizeText by mutableStateOf("")
    var speedText by mutableStateOf("")
}

class UpdateFlowState(
    val hideStatusBar: Boolean,
    val hideSystemNavigation: Boolean,
    val download: DownloadProgressState = DownloadProgressState()
) {
    var step by mutableStateOf<UpdateFlowStep>(UpdateFlowStep.None)
    var checkJob: Job? = null
}
