package org.modafox.browser.privacy

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import kotlinx.coroutines.launch
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.ui.IncognitoIcon
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.ui.theme.ModaFoxPalette

@Composable
internal fun IncognitoLockOverlay(
    activity: MainActivity,
    showSwitchToNormal: Boolean,
    useIncognitoStyling: Boolean = false,
    interceptBack: Boolean = false,
    onSwitchToNormal: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    var authInProgress by remember { mutableStateOf(false) }
    var lastHandledTick by remember { mutableIntStateOf(PrivacyGuard.foregroundPromptTick) }

    val bgColor = if (useIncognitoStyling) Color(0xFF141418) else colors.background
    val accentColor = if (useIncognitoStyling) ModaFoxPalette.incognitoAccent else colors.primary
    val accentTextColor = if (useIncognitoStyling) Color(0xFF141418) else colors.onPrimary
    val titleColor = if (useIncognitoStyling) Color(0xFFEDEDF2) else colors.onSurface
    val bodyColor = if (useIncognitoStyling) Color(0xFFA0A0B0) else colors.secondaryText

    fun triggerAuth() {
        if (authInProgress || activity.isFinishing || activity.isDestroyed) return
        authInProgress = true
        activity.lifecycleScope.launch {
            try {
                val result = DeviceAuthGate.authenticate(
                    activity,
                    activity.getString(R.string.app_lock_prompt_title, activity.getString(R.string.app_name)),
                    activity.getString(R.string.app_lock_prompt_subtitle)
                )
                when (result) {
                    is AuthGateResult.Success -> PrivacyGuard.unlockIncognito()
                    is AuthGateResult.NotAvailable -> {
                        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
                        PrivacyPrefs.setAppLockMode(prefs, PrivacyPrefs.APP_LOCK_MODE_OFF)
                        PrivacyGuard.refreshLockMode(activity)
                    }
                    is AuthGateResult.Error -> {
                        val msg = result.message?.takeIf { it.isNotBlank() }
                        if (msg != null) Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                    }
                    AuthGateResult.Failed -> {}
                }
            } finally {
                authInProgress = false
            }
        }
    }

    if (interceptBack) {
        BackHandler { activity.moveTaskToBack(true) }
    }

    LaunchedEffect(PrivacyGuard.foregroundPromptTick) {
        val currentTick = PrivacyGuard.foregroundPromptTick
        if (currentTick > lastHandledTick) {
            lastHandledTick = currentTick
            triggerAuth()
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(bgColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                IncognitoIcon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(64.dp)
            )
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.incognito_lock_screen_title),
                color = titleColor,
                fontSize = 22.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.incognito_lock_screen_message),
                color = bodyColor,
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = { triggerAuth() },
                colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = accentTextColor)
            ) {
                Text(stringResource(R.string.app_lock_unlock))
            }
            if (showSwitchToNormal) {
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = onSwitchToNormal) {
                    Text(stringResource(R.string.incognito_lock_switch_normal), color = accentColor)
                }
            }
        }
    }
}
