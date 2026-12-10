package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.linuxkernel44.mixledger.ui.glass.GlassRole
import io.github.linuxkernel44.mixledger.ui.glass.LocalGlass
import io.github.linuxkernel44.mixledger.ui.glass.glass
import io.github.linuxkernel44.mixledger.ui.glass.glassCapsule
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/** A segmented-control pill: clear glass, solid leaf green when selected. */
@Composable
fun MxChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: MxIconData? = null,
) {
    val c = MixTheme.colors
    val env = LocalGlass.current
    val press = rememberPress()
    val shape = glassCapsule(small = true)
    val textColor = if (selected) c.onPrimary else c.ink
    val surface = if (env.active) {
        Modifier.glass(shape, GlassRole.Control, tint = if (selected) c.primary.copy(alpha = 0.92f) else Color.Unspecified) {
            scaleX = press.scale.value; scaleY = press.scale.value
        }
    } else {
        Modifier
            .graphicsLayer { scaleX = press.scale.value; scaleY = press.scale.value }
            .background(if (selected) c.primary else c.panel, shape)
            .border(1.dp, if (selected) c.primary else c.line2, shape)
    }
    Row(
        modifier
            .then(surface)
            .tappable(press, role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .defaultMinSize(minHeight = 36.dp)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) MxIcon(icon, tint = textColor, size = 16.dp)
        MxText(text, style = MixTheme.type.buttonSmall, color = textColor, maxLines = 1)
    }
}

/** Workflow state of a song. Mirrors the web's `.pill` classes. */
enum class PillTone { Neutral, ToMix, Mixing, InReview, Revision, Approved }

/** Status pill: state is always text plus a dot, never colour alone. */
@Composable
fun StatusPill(label: String, tone: PillTone, modifier: Modifier = Modifier) {
    val c = MixTheme.colors
    val bg: Color
    val fg: Color
    val dot: Color
    when (tone) {
        PillTone.Neutral -> { bg = c.soft; fg = c.body; dot = c.muted }
        PillTone.ToMix -> { bg = c.soft; fg = c.body; dot = c.rest }
        PillTone.Mixing -> { bg = c.soft; fg = c.body; dot = c.primary }
        PillTone.InReview -> { bg = Color(0xFFF6E7B8); fg = c.ink; dot = c.warn }
        PillTone.Revision -> { bg = c.accentBg; fg = c.accentInk; dot = c.accent }
        PillTone.Approved -> { bg = c.goodBg; fg = c.goodInk; dot = c.good }
    }
    Row(
        modifier.defaultMinSize(minHeight = 26.dp).background(bg, RoundedCornerShape(13.dp)).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(dot, CircleShape))
        MxText(label, style = MixTheme.type.pill, color = fg, maxLines = 1)
    }
}

/** Accent count bubble (unread notifications, comments). */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    val c = MixTheme.colors
    Box(
        modifier.defaultMinSize(minWidth = 20.dp, minHeight = 20.dp).background(c.accent, RoundedCornerShape(10.dp)).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) { MxText(if (count > 99) "99+" else count.toString(), style = MixTheme.type.pill.copy(fontSize = 11.sp), color = c.onAccent, maxLines = 1) }
}
