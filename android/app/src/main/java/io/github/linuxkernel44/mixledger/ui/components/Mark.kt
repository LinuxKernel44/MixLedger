package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/** The MixLedger logo mark: four rounded bars, the last one in vermilion. Same geometry as the web's `mark.svg`. */
@Composable
fun MixMark(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val c = MixTheme.colors
    Canvas(modifier.size(size)) {
        val k = this.size.width / 22f
        fun bar(x: Float, y: Float, w: Float, h: Float, color: androidx.compose.ui.graphics.Color) =
            drawRoundRect(color, Offset(x * k, y * k), Size(w * k, h * k), CornerRadius(1.5f * k))
        bar(2f, 8f, 3f, 6f, c.ink)
        bar(7f, 3f, 3f, 16f, c.ink)
        bar(12f, 6f, 3f, 10f, c.ink)
        bar(17f, 9f, 3f, 4f, c.accent)
    }
}

/** Logo plus serif wordmark, as in the web's `.brandline`. */
@Composable
fun BrandLine(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Row(
        modifier,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        MixMark(size = 30.dp)
        MxText("MixLedger", style = MixTheme.type.brand.copy(fontSize = 30.sp))
    }
}
