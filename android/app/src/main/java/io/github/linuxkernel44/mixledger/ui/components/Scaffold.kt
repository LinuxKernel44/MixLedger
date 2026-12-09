package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.ProvideBackdrop
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/**
 * Warm paper with two very soft lights (vermilion top-right, ink bottom-left). Flat enough to stay faithful to the web,
 * just enough colour for the glass to have something to bend.
 */
@Composable
fun PaperBackground(modifier: Modifier = Modifier) {
    val c = MixTheme.colors
    Box(
        modifier.background(c.bg).drawBehind {
            drawRect(
                Brush.radialGradient(
                    listOf(c.accent.copy(alpha = if (c.isDark) 0.16f else 0.11f), c.accent.copy(alpha = 0f)),
                    center = Offset(size.width * 0.98f, size.height * 0.02f),
                    radius = size.width * 0.95f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    listOf(c.ink.copy(alpha = if (c.isDark) 0.07f else 0.06f), c.ink.copy(alpha = 0f)),
                    center = Offset(size.width * 0.0f, size.height * 0.98f),
                    radius = size.width * 1.0f,
                ),
            )
        },
    )
}

/**
 * Screen frame with floating glass chrome. [content] scrolls underneath the bars and receives the padding it needs.
 * The whole content layer is the backdrop the top/bottom bars and overlays refract; a separate "paper" layer (page
 * background only) is the backdrop for loose glass controls placed directly on the page. Cards publish their own.
 */
@Composable
fun GlassScaffold(
    modifier: Modifier = Modifier,
    topBar: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val density = LocalDensity.current
    val screen = rememberLayerBackdrop()
    val paper = rememberLayerBackdrop()
    var topPx by remember { mutableIntStateOf(0) }
    var bottomPx by remember { mutableIntStateOf(0) }
    Box(modifier.fillMaxSize().background(MixTheme.colors.bg)) {
        Box(Modifier.fillMaxSize().layerBackdrop(screen)) {
            PaperBackground(Modifier.matchParentSize().layerBackdrop(paper))
            ProvideBackdrop(paper) {
                content(with(density) { PaddingValues(top = topPx.toDp(), bottom = bottomPx.toDp()) })
            }
        }
        // Soft fade so content scrolling under the clock and icons stays legible.
        val bg = MixTheme.colors.bg
        val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(statusBar + 24.dp)
                .background(Brush.verticalGradient(0f to bg, statusBar.value / (statusBar.value + 24f) to bg, 1f to bg.copy(alpha = 0f))),
        )
        ProvideBackdrop(screen) {
            if (topBar != null) Box(Modifier.align(Alignment.TopCenter).onSizeChanged { topPx = it.height }) { topBar() }
            if (bottomBar != null) Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { bottomPx = it.height }) { bottomBar() }
            overlay()
        }
    }
}
