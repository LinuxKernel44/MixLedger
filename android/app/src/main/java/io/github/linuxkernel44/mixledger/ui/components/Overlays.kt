package io.github.linuxkernel44.mixledger.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.GlassRole
import io.github.linuxkernel44.mixledger.ui.glass.ProvideBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.glass
import io.github.linuxkernel44.mixledger.ui.glass.glassPanel
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/**
 * A glass surface that also publishes a plain panel layer for the controls placed on it, so glass buttons inside a
 * dialog or sheet refract the dialog itself instead of the page far behind it.
 */
@Composable
fun GlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    role: GlassRole = GlassRole.Surface,
    edges: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = MixTheme.colors
    val inner = rememberLayerBackdrop()
    Box(modifier) {
        Box(Modifier.matchParentSize().glass(shape, role, edges = edges))
        Box(Modifier.matchParentSize().layerBackdrop(inner).background(c.panel.copy(alpha = 0.45f), shape))
        ProvideBackdrop(inner) { Column(Modifier.fillMaxWidth(), content = content) }
    }
}

/** Centered confirmation dialog on a dimmed, still-visible page. Place it in the scaffold's `overlay` slot. */
@Composable
fun BoxScope.GlassDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String? = "Cancel",
    destructive: Boolean = false,
    body: (@Composable ColumnScope.() -> Unit)? = null,
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(visible, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.34f)).clickable(interactionSource = null, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            GlassSurface(
                glassPanel(28.dp),
                modifier.padding(28.dp).widthIn(max = 380.dp).clickable(interactionSource = null, indication = null) {},
            ) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MxText(title, style = MixTheme.type.title.copy(fontSize = 26.sp))
                    if (message != null) MxText(message, color = MixTheme.colors.body)
                    body?.invoke(this)
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                        if (dismissText != null) MxButton(dismissText, onDismiss, style = MxButtonStyle.Ghost)
                        MxButton(confirmText, onConfirm, style = if (destructive) MxButtonStyle.Accent else MxButtonStyle.Primary)
                    }
                }
            }
        }
    }
}

/** Bottom sheet with a grab handle. Place it in the scaffold's `overlay` slot. */
@Composable
fun BoxScope.GlassSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(visible, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.34f)).clickable(interactionSource = null, indication = null, onClick = onDismiss),
        ) {}
    }
    AnimatedVisibility(
        visible,
        Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
    ) {
        GlassSurface(
            glassPanel(32.dp),
            modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp).windowInsetsPadding(WindowInsets.navigationBars)
                .heightIn(max = 640.dp).clickable(interactionSource = null, indication = null) {},
        ) {
            Box(Modifier.padding(top = 10.dp, bottom = 4.dp).align(Alignment.CenterHorizontally).background(MixTheme.colors.line2, CircleShape).padding(horizontal = 20.dp, vertical = 2.dp))
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), content = content)
        }
    }
}
