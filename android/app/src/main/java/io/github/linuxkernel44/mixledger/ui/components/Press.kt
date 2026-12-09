package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

/**
 * Press feedback shared by every tappable control. The scale is applied through the glass modifier's `layerBlock`
 * (not an outer graphicsLayer) so the backdrop offset stays correct while the glass animates.
 */
class Press internal constructor(val source: MutableInteractionSource, val scale: State<Float>)

@Composable
fun rememberPress(enabled: Boolean = true, pressedScale: Float = 0.94f): Press {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    return remember(source) { Press(source, scale) }
}

/** Click handling without a ripple (the scale is the feedback), with the right accessibility role. */
fun Modifier.tappable(
    press: Press,
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier = clickable(
    interactionSource = press.source,
    indication = null,
    enabled = enabled,
    onClickLabel = onClickLabel,
    role = role,
    onClick = onClick,
)
