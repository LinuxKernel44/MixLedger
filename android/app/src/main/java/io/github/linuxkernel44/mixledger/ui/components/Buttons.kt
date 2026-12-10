package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.ui.glass.GlassRole
import io.github.linuxkernel44.mixledger.ui.glass.LocalGlass
import io.github.linuxkernel44.mixledger.ui.glass.glass
import io.github.linuxkernel44.mixledger.ui.glass.glassCapsule
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/** Visual weight of a button. Primary is the solid leaf-green pill; Ghost is a clear glass pill. */
enum class MxButtonStyle { Primary, Ghost, Accent, Good }

@Composable
fun MxButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: MxButtonStyle = MxButtonStyle.Primary,
    small: Boolean = false,
    enabled: Boolean = true,
    icon: MxIconData? = null,
    fullWidth: Boolean = false,
) {
    val c = MixTheme.colors
    val env = LocalGlass.current
    val press = rememberPress(enabled)
    val shape = glassCapsule(small = true)
    val fill = when (style) {
        MxButtonStyle.Primary -> c.primary
        MxButtonStyle.Ghost -> Color.Transparent
        MxButtonStyle.Accent -> c.accent
        MxButtonStyle.Good -> c.good
    }
    val content = when (style) {
        MxButtonStyle.Primary -> c.onPrimary
        MxButtonStyle.Ghost -> c.ink
        MxButtonStyle.Accent, MxButtonStyle.Good -> c.onAccent
    }
    val surface = if (env.active) {
        Modifier.glass(shape, GlassRole.Control, tint = if (style == MxButtonStyle.Ghost) Color.Unspecified else fill.copy(alpha = 0.92f)) {
            scaleX = press.scale.value; scaleY = press.scale.value
        }
    } else {
        Modifier
            .graphicsLayer { scaleX = press.scale.value; scaleY = press.scale.value }
            .let { if (style == MxButtonStyle.Ghost) it.background(c.panel, shape).border(1.dp, c.line2, shape) else it.background(fill, shape) }
    }
    Box(
        modifier
            .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .then(surface)
            .tappable(press, enabled, onClick = onClick)
            .defaultMinSize(minHeight = if (small) 36.dp else 44.dp)
            .padding(horizontal = if (small) 14.dp else 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) MxIcon(icon, tint = content, size = if (small) 16.dp else 18.dp)
            MxText(text, style = if (small) MixTheme.type.buttonSmall else MixTheme.type.button, color = content, maxLines = 1)
        }
    }
}

/** Round glass icon button (back, close, more...). */
@Composable
fun MxIconButton(
    icon: MxIconData,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    enabled: Boolean = true,
    tint: Color = MixTheme.colors.ink,
    filled: Boolean = true,
    /** A solid leaf-green button (play and pause). */
    primary: Boolean = false,
) {
    val c = MixTheme.colors
    val env = LocalGlass.current
    val press = rememberPress(enabled)
    val surface = when {
        primary && env.active -> Modifier.glass(CircleShape, GlassRole.Control, tint = c.primary.copy(alpha = 0.92f)) { scaleX = press.scale.value; scaleY = press.scale.value }
        primary -> Modifier.graphicsLayer { scaleX = press.scale.value; scaleY = press.scale.value }.background(c.primary, CircleShape)
        !filled -> Modifier.graphicsLayer { scaleX = press.scale.value; scaleY = press.scale.value }
        env.active -> Modifier.glass(CircleShape, GlassRole.Control) { scaleX = press.scale.value; scaleY = press.scale.value }
        else -> Modifier
            .graphicsLayer { scaleX = press.scale.value; scaleY = press.scale.value }
            .background(c.panel, CircleShape)
            .border(1.dp, c.line2, CircleShape)
    }
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .then(surface)
            .tappable(press, enabled, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .size(size),
        contentAlignment = Alignment.Center,
    ) { MxIcon(icon, tint = if (primary) c.onPrimary else tint, size = size * 0.5f) }
}
