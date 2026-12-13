package org.modafox.browser.settings.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.settings.common.SettingsPickerOptionBottomSpacing
import org.modafox.browser.settings.common.SettingsPickerOptionContentPadding
import org.modafox.browser.setup.SelectableCard
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxRadioButton
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
private fun HomepageDialogFooter(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss) {
            Text(stringResource(android.R.string.cancel), color = colors.primary, fontWeight = FontWeight.Medium)
        }
        TextButton(onClick = onConfirm) {
            Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun HomepageChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    current: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    var selected by remember(current) { mutableStateOf(current) }

    ModaFoxDialog(
        title = title,
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = { HomepageDialogFooter(onDismiss) { onConfirm(selected) } }
    ) {
        options.forEach { (key, label) ->
            val sel = selected == key
            SelectableCard(
                selected = sel, onClick = { selected = key },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = SettingsPickerOptionContentPadding, bottomSpacing = SettingsPickerOptionBottomSpacing
            ) {
                ModaFoxRadioButton(selected = sel)
                Text(
                    label, color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)
                )
            }
        }
    }
}

@Composable
fun HomepageConfirmDialog(
    title: String,
    message: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = title,
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = { HomepageDialogFooter(onDismiss, onConfirm) }
    ) {
        Text(message, color = colors.secondaryText, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
    }
}
