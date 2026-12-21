package org.modafox.browser.browser.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors

private data class ThemeSwatch(val key: String, val label: Int, val bg: Color, val fg: Color)

private val ThemeSwatches = listOf(
    ThemeSwatch(ReaderSettings.THEME_AUTO, R.string.reader_theme_auto, Color(0xFFE8EAED), Color(0xFF1A1A1A)),
    ThemeSwatch(ReaderSettings.THEME_LIGHT, R.string.reader_theme_light, Color(0xFFFFFFFF), Color(0xFF1A1A1A)),
    ThemeSwatch(ReaderSettings.THEME_SEPIA, R.string.reader_theme_sepia, Color(0xFFF4ECD8), Color(0xFF5B4636)),
    ThemeSwatch(ReaderSettings.THEME_DARK, R.string.reader_theme_dark, Color(0xFF121212), Color(0xFFE3E3E3))
)

internal fun readerThemeBackground(resolvedTheme: String): Color =
    ThemeSwatches.firstOrNull { it.key == resolvedTheme }?.bg ?: Color(0xFFFFFFFF)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderAppearancePanel(settings: ReaderSettings, onChange: (ReaderSettings) -> Unit) {
    val colors = LocalModaFoxColors.current
    Surface(color = colors.popupBackground, modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ThemeSwatches.forEach { swatch ->
                    val selected = settings.theme == swatch.key
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(swatch.bg)
                                .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.divider, CircleShape)
                                .clickable { onChange(settings.copy(theme = swatch.key)) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = swatch.fg, modifier = Modifier.size(20.dp))
                            else Text("Aa", color = swatch.fg, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(stringResource(swatch.label), color = colors.secondaryText, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.reader_text_size), color = colors.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
                FilledTonalIconButton(
                    onClick = { onChange(settings.copy(fontSize = (settings.fontSize - ReaderSettings.FONT_STEP).coerceAtLeast(ReaderSettings.MIN_FONT_SIZE))) },
                    enabled = settings.fontSize > ReaderSettings.MIN_FONT_SIZE
                ) { Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.reader_text_smaller)) }
                Text(
                    "${settings.fontSize * 100 / ReaderSettings.DEFAULT_FONT_SIZE}%",
                    color = colors.onSurface,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(56.dp)
                )
                FilledTonalIconButton(
                    onClick = { onChange(settings.copy(fontSize = (settings.fontSize + ReaderSettings.FONT_STEP).coerceAtMost(ReaderSettings.MAX_FONT_SIZE))) },
                    enabled = settings.fontSize < ReaderSettings.MAX_FONT_SIZE
                ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.reader_text_larger)) }
            }

            ReaderSegmentRow(
                label = R.string.reader_font,
                options = listOf(ReaderSettings.FONT_SERIF to R.string.reader_font_serif, ReaderSettings.FONT_SANS to R.string.reader_font_sans),
                selected = settings.font,
                fontFor = { if (it == ReaderSettings.FONT_SERIF) FontFamily.Serif else FontFamily.SansSerif }
            ) { onChange(settings.copy(font = it)) }

            ReaderSegmentRow(
                label = R.string.reader_line_spacing,
                options = listOf(
                    ReaderSettings.SPACING_COMPACT to R.string.reader_spacing_compact,
                    ReaderSettings.SPACING_NORMAL to R.string.reader_spacing_normal,
                    ReaderSettings.SPACING_RELAXED to R.string.reader_spacing_relaxed
                ),
                selected = settings.lineSpacing
            ) { onChange(settings.copy(lineSpacing = it)) }

            ReaderSegmentRow(
                label = R.string.reader_width,
                options = listOf(
                    ReaderSettings.WIDTH_NARROW to R.string.reader_width_narrow,
                    ReaderSettings.WIDTH_MEDIUM to R.string.reader_width_medium,
                    ReaderSettings.WIDTH_WIDE to R.string.reader_width_wide
                ),
                selected = settings.width
            ) { onChange(settings.copy(width = it)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSegmentRow(
    label: Int,
    options: List<Pair<String, Int>>,
    selected: String,
    fontFor: (String) -> FontFamily? = { null },
    onSelect: (String) -> Unit
) {
    val colors = LocalModaFoxColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(label), color = colors.onSurface, fontSize = 14.sp)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (key, text) ->
                SegmentedButton(
                    selected = selected == key,
                    onClick = { onSelect(key) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    icon = {}
                ) {
                    Text(stringResource(text), fontFamily = fontFor(key), fontSize = 13.sp, maxLines = 1)
                }
            }
        }
    }
}
