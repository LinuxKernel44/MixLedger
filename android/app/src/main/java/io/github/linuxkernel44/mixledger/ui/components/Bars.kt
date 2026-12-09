package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.GlassRole
import io.github.linuxkernel44.mixledger.ui.glass.LocalGlass
import io.github.linuxkernel44.mixledger.ui.glass.ProvideBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.glass
import io.github.linuxkernel44.mixledger.ui.glass.glassCapsule
import io.github.linuxkernel44.mixledger.ui.glass.glassPanel
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/** Floating glass top bar: optional back button, serif title (like the web's page headers), trailing actions. */
@Composable
fun GlassTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = MixTheme.colors
    Box(modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().glass(glassPanel(24.dp), GlassRole.Chrome).height(58.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) MxIconButton(MxIcons.Back, "Back", onBack, filled = false) else Box(Modifier.size(10.dp))
            Column(Modifier.weight(1f).padding(horizontal = 6.dp), verticalArrangement = Arrangement.Center) {
                MxText(title, style = MixTheme.type.name, maxLines = 1)
                if (subtitle != null) MxText(subtitle, style = MixTheme.type.meta.copy(lineHeight = 14.sp), color = c.muted, maxLines = 1)
            }
            actions()
        }
    }
}

data class TabItem(val label: String, val icon: MxIconData, val badge: Int = 0)

/** Floating glass tab bar with a sliding selection lens. */
@Composable
fun GlassTabBar(
    items: List<TabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MixTheme.colors
    Box(modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 20.dp, vertical = 10.dp)) {
        val tabsBackdrop = rememberLayerBackdrop()
        BoxWithConstraints(Modifier.fillMaxWidth().glass(glassCapsule(small = false), GlassRole.Chrome).padding(6.dp)) {
            val itemWidth = maxWidth / items.size
            val indicatorX by animateDpAsState(itemWidth * selectedIndex, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow), label = "tab")
            Row(Modifier.fillMaxWidth().layerBackdrop(tabsBackdrop)) {
                items.forEachIndexed { i, item ->
                    val selected = i == selectedIndex
                    val press = rememberPress(pressedScale = 0.92f)
                    Column(
                        Modifier.weight(1f).height(54.dp)
                            .tappable(press, role = Role.Tab) { onSelect(i) }
                            .semantics { this.selected = selected },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box {
                            MxIcon(item.icon, tint = if (selected) c.ink else c.muted, size = 23.dp, strokeWidth = if (selected) 2f else 1.7f)
                            if (item.badge > 0) CountBadge(item.badge, Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-6).dp))
                        }
                        MxText(item.label, style = MixTheme.type.tab, color = if (selected) c.ink else c.muted, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
            ProvideBackdrop(tabsBackdrop) {
                val shape = glassCapsule(small = true)
                val lens = if (LocalGlass.current.active) {
                    Modifier.glass(shape, GlassRole.Control, tint = c.ink.copy(alpha = 0.07f), blurScale = 0f, lensScale = 0.3f)
                } else {
                    // Flat design: a quiet tinted pill, drawn behind nothing opaque so the icon stays visible.
                    Modifier.background(c.ink.copy(alpha = 0.08f), shape)
                }
                Box(Modifier.offset(x = indicatorX).size(itemWidth, 54.dp).then(lens))
            }
        }
    }
}
