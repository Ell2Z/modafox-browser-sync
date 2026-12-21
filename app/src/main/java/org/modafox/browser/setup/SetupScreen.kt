package org.modafox.browser.setup

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.modafox.browser.R
import org.modafox.browser.util.runQuietly

internal class SetupHaptics(private val feedback: HapticFeedback) {
    fun tick() = feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
    fun click() = feedback.performHapticFeedback(HapticFeedbackType.ContextClick)
    fun confirm() = feedback.performHapticFeedback(HapticFeedbackType.Confirm)
    fun reject() = feedback.performHapticFeedback(HapticFeedbackType.Reject)
    fun toggle(on: Boolean) = feedback.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
}

@Composable
internal fun rememberSetupHaptics(): SetupHaptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { SetupHaptics(feedback) }
}

@Composable
fun SetupScreen(activity: SetupActivity, state: SetupUiState) {
    val palette = rememberOnboardingPalette()
    val haptics = rememberSetupHaptics()
    val scope = rememberCoroutineScope()
    val steps = state.steps

    val pagerState = rememberPagerState(
        initialPage = state.index.coerceIn(0, steps.lastIndex),
        pageCount = { steps.size }
    )

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                val clamped = page.coerceIn(0, steps.lastIndex)
                state.index = clamped
                if (clamped > 0) state.consentChecked = true
            }
    }

    val goToPage: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(0, steps.lastIndex)
        if (clamped != pagerState.currentPage) {
            scope.launch { pagerState.animateScrollToPage(clamped) }
        }
    }
    val advanceOrFinish: () -> Unit = {
        if (pagerState.currentPage >= steps.lastIndex) {
            haptics.confirm()
            activity.finishSetup()
        } else {
            goToPage(pagerState.currentPage + 1)
        }
    }

    BackHandler(enabled = pagerState.currentPage > 0) {
        haptics.click()
        goToPage(pagerState.currentPage - 1)
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        activity.markNotificationsAsked()
        state.notificationsGranted = granted
        if (granted) {
            haptics.confirm()
            scope.launch {
                delay(650)
                if (state.step == SetupStep.NOTIFICATIONS) advanceOrFinish()
            }
        }
    }

    LaunchedEffect(state.isDefaultBrowser) {
        if (state.isDefaultBrowser && state.defaultBrowserRequested && state.step == SetupStep.DEFAULT_BROWSER) {
            state.defaultBrowserRequested = false
            haptics.confirm()
            delay(750)
            if (state.step == SetupStep.DEFAULT_BROWSER) advanceOrFinish()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ModaFoxOnboardingBackdrop(palette = palette)

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val isSmallHeight = maxHeight < 600.dp
            val isWide = maxWidth >= 600.dp
            val cardWidth = if (isWide) 420.dp else (maxWidth - 48.dp).coerceAtLeast(280.dp)
            val horizontalPad = ((maxWidth - cardWidth) / 2f).coerceAtLeast(16.dp)
            val pagerHeight = if (isSmallHeight) {
                (maxHeight - 36.dp).coerceAtLeast(420.dp)
            } else {
                (maxHeight * 0.80f).coerceIn(480.dp, 680.dp)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize()
            ) {
                Spacer(modifier = Modifier.weight(1f))

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(pagerHeight),
                    contentPadding = PaddingValues(horizontal = horizontalPad),
                    pageSize = PageSize.Fill,
                    beyondViewportPageCount = 1,
                    pageSpacing = if (isWide) 24.dp else 12.dp,
                    key = { steps[it].name }
                ) { pageIndex ->
                    val page = steps[pageIndex]
                    val isLastPage = pageIndex == steps.lastIndex
                    when (page) {
                        SetupStep.WELCOME -> WelcomeOnboardingCard(
                            activity = activity,
                            state = state,
                            isSmallHeight = isSmallHeight,
                            palette = palette,
                            onContinue = {
                                state.consentChecked = true
                                advanceOrFinish()
                            }
                        )
                        SetupStep.DEFAULT_BROWSER -> DefaultBrowserOnboardingCard(
                            isDefault = state.isDefaultBrowser,
                            isSmallHeight = isSmallHeight,
                            palette = palette,
                            onSetDefault = { activity.requestDefaultBrowser() },
                            onSkip = { advanceOrFinish() },
                            onContinue = { advanceOrFinish() }
                        )
                        SetupStep.APPEARANCE -> AppearanceOnboardingCard(
                            theme = state.theme,
                            addressBarPosition = state.addressBarPosition,
                            isSmallHeight = isSmallHeight,
                            palette = palette,
                            onSelectTheme = { activity.selectTheme(it) },
                            onSelectAddressBarPosition = { pos ->
                                val hideOnScroll = state.scrollHideMode != "off"
                                state.addressBarPosition = pos
                                state.scrollHideMode = if (hideOnScroll) "search_bar" else "off"
                            },
                            onContinue = { advanceOrFinish() }
                        )
                        SetupStep.SEARCH -> SearchOnboardingCard(
                            state = state,
                            isSmallHeight = isSmallHeight,
                            palette = palette,
                            onContinue = { advanceOrFinish() }
                        )
                        SetupStep.ADDONS -> AddonsOnboardingCard(
                            addonRequests = state.addonRequests,
                            isLastPage = isLastPage,
                            isSmallHeight = isSmallHeight,
                            palette = palette,
                            onInstallAddon = { addon -> activity.installAddon(addon) },
                            onContinue = { advanceOrFinish() },
                            onSkip = { advanceOrFinish() }
                        )
                        SetupStep.NOTIFICATIONS -> NotificationsOnboardingCard(
                            granted = state.notificationsGranted,
                            isSmallHeight = isSmallHeight,
                            palette = palette,
                            onAllow = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    runQuietly { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                                } else {
                                    advanceOrFinish()
                                }
                            },
                            onFinish = {
                                activity.markNotificationsAsked()
                                advanceOrFinish()
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                OnboardingPagerDots(
                    count = steps.size,
                    current = pagerState.currentPage,
                    palette = palette,
                    modifier = Modifier.padding(bottom = if (isSmallHeight) 8.dp else 18.dp)
                )
            }
        }
    }
}
