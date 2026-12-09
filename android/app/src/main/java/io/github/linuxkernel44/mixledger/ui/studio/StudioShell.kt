package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.BuildConfig
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.GlassScaffold
import io.github.linuxkernel44.mixledger.ui.components.GlassTabBar
import io.github.linuxkernel44.mixledger.ui.components.GlassTopBar
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.PillTone
import io.github.linuxkernel44.mixledger.ui.components.StatusPill
import io.github.linuxkernel44.mixledger.ui.components.TabItem
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.theme.ThemeMode

/** Everything the studio shell needs from the app. */
data class StudioActions(
    val onLogout: () -> Unit,
    val onChangeServer: () -> Unit,
    val onThemeMode: (ThemeMode) -> Unit,
    val onOpenGlassSettings: () -> Unit,
    val onOpenGallery: () -> Unit,
)

private val tabs = listOf(
    TabItem("Studio", MxIcons.Home),
    TabItem("Projects", MxIcons.Folder),
    TabItem("Alerts", MxIcons.Bell),
    TabItem("More", MxIcons.List),
)

/** The signed-in frame: floating tab bar over the four studio areas. The first three fill in over the next milestones. */
@Composable
fun StudioShell(
    username: String,
    host: String?,
    demo: Boolean,
    themeMode: ThemeMode,
    actions: StudioActions,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    GlassScaffold(
        topBar = { GlassTopBar(title = tabs[tab].label.let { if (tab == 0) "Studio" else it }, subtitle = if (demo) "Demo mode" else host) },
        bottomBar = { GlassTabBar(tabs, tab, { tab = it }) },
    ) { pad ->
        when (tab) {
            3 -> MoreTab(pad, username, host, demo, themeMode, actions)
            else -> SoonTab(pad, tabs[tab].label, demo)
        }
    }
}

@Composable
private fun SoonTab(pad: PaddingValues, name: String, demo: Boolean) {
    val c = MixTheme.colors
    Column(
        Modifier.fillMaxSize().padding(top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 24.dp).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MxCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusPill("In progress", PillTone.Mixing)
                if (demo) StatusPill("Demo", PillTone.Neutral)
            }
            MxText(name, style = MixTheme.type.title)
            MxText("This screen is being built. It arrives in the next update of the Android app.", color = c.body)
        }
    }
}

@Composable
private fun MoreTab(
    pad: PaddingValues,
    username: String,
    host: String?,
    demo: Boolean,
    themeMode: ThemeMode,
    actions: StudioActions,
) {
    val c = MixTheme.colors
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 24.dp).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MxCard {
            Eyebrow("Account")
            MxText(username, style = MixTheme.type.title)
            MxText(if (demo) "Demo mode: sample data, no server." else "Signed in to $host", color = c.body)
            MxButton("Sign out", actions.onLogout, style = MxButtonStyle.Ghost, fullWidth = true)
            if (!demo) MxButton("Change server", actions.onChangeServer, style = MxButtonStyle.Ghost, fullWidth = true)
        }
        MxCard {
            Eyebrow("Appearance")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEach { m -> MxChip(m.name, themeMode == m, { actions.onThemeMode(m) }) }
            }
            MxButton("Liquid Glass settings", actions.onOpenGlassSettings, style = MxButtonStyle.Ghost, icon = MxIcons.Sparkle, fullWidth = true)
        }
        MxCard {
            Eyebrow("About")
            MxText("MixLedger for Android ${BuildConfig.VERSION_NAME}", style = MixTheme.type.bodyStrong)
            MxText("Open source. Liquid Glass by Kyant0's AndroidLiquidGlass.", color = c.body, style = MixTheme.type.meta)
            if (BuildConfig.DEBUG) MxButton("Design gallery", actions.onOpenGallery, style = MxButtonStyle.Ghost, small = true)
        }
    }
}
