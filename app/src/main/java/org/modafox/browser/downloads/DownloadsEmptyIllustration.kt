package org.modafox.browser.downloads

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.painterResource
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors

private const val VIEWPORT_W = 176f
private const val VIEWPORT_H = 160f

@Composable
internal fun FoxInBoxIllustration(modifier: Modifier = Modifier) {
    val colors = LocalModaFoxColors.current
    val shadowColor = if (colors.isLight) Color(0xFFE0D09D) else Color.Black.copy(alpha = 0.36f)

    Box(modifier.aspectRatio(VIEWPORT_W / VIEWPORT_H)) {
        Canvas(Modifier.fillMaxSize()) {
            val sx = size.width / VIEWPORT_W
            val sy = size.height / VIEWPORT_H
            withTransform({ scale(sx, sy, pivot = Offset.Zero) }) {
                val shadow = Path().apply {
                    moveTo(63.01f, 102.95f)
                    lineTo(174.99f, 118.29f)
                    lineTo(110.08f, 159.36f)
                    lineTo(1.01f, 141.51f)
                    close()
                }
                drawPath(shadow, shadowColor)
                drawPath(
                    path = shadow,
                    color = shadowColor,
                    style = Stroke(width = 1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
        Image(
            painter = painterResource(R.drawable.illustration_fox_box_inside),
            contentDescription = null,
            modifier = Modifier.fillMaxSize()
        )
    }
}
