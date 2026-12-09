package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.GlassRole
import io.github.linuxkernel44.mixledger.ui.glass.LocalGlass
import io.github.linuxkernel44.mixledger.ui.glass.ProvideBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.glass
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/** Glass toggle: a solid ink track with a glass thumb that refracts it. Flat white thumb without glass. */
@Composable
fun MxSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MixTheme.colors
    val env = LocalGlass.current
    val press = rememberPress(enabled, pressedScale = 1f)
    val progress by animateFloatAsState(if (checked) 1f else 0f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMedium), label = "switch")
    val trackW = 54.dp
    val trackH = 32.dp
    val thumb = 26.dp
    val inset = 3.dp
    val x by animateDpAsState((trackW - thumb - inset * 2) * progress + inset, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMedium), label = "thumb")
    val trackColor = lerp(c.line2, c.ink, progress)
    val backdrop = rememberLayerBackdrop()
    val thumbColor = if (c.isDark) Color(0xFFEDEBE4) else Color.White
    Box(
        modifier
            .size(trackW, trackH)
            .alpha(if (enabled) 1f else 0.45f)
            .toggleable(checked, press.source, null, enabled, Role.Switch, onCheckedChange),
        contentAlignment = androidx.compose.ui.Alignment.CenterStart,
    ) {
        Box(Modifier.matchParentSize().layerBackdrop(backdrop).background(trackColor, CircleShape))
        ProvideBackdrop(backdrop) {
            val thumbModifier = if (env.active) {
                Modifier.glass(CircleShape, GlassRole.Control, tint = thumbColor.copy(alpha = 0.85f)).border(0.75.dp, c.line2, CircleShape)
            } else {
                Modifier.shadow(3.dp, CircleShape, clip = false).background(thumbColor, CircleShape).border(0.5.dp, c.line2, CircleShape)
            }
            Box(Modifier.offset(x = x).size(thumb).then(thumbModifier))
        }
    }
}
