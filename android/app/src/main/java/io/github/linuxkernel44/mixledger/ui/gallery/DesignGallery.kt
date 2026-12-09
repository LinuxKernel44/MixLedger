package io.github.linuxkernel44.mixledger.ui.gallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.ui.components.CountBadge
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.GlassDialog
import io.github.linuxkernel44.mixledger.ui.components.GlassScaffold
import io.github.linuxkernel44.mixledger.ui.components.GlassSheet
import io.github.linuxkernel44.mixledger.ui.components.GlassTabBar
import io.github.linuxkernel44.mixledger.ui.components.GlassTopBar
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxIcon
import io.github.linuxkernel44.mixledger.ui.components.MxIconButton
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxSlider
import io.github.linuxkernel44.mixledger.ui.components.MxSwitch
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.components.PillTone
import io.github.linuxkernel44.mixledger.ui.components.StatusPill
import io.github.linuxkernel44.mixledger.ui.components.TabItem
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.theme.ThemeMode

/**
 * Every component of the design system in one scrolling screen. It doubles as the visual test bed
 * for the Liquid Glass engine: flip the theme or open the glass settings and watch everything react.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesignGallery(
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    onOpenGlassSettings: () -> Unit,
) {
    val c = MixTheme.colors
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var dialog by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    var toggle by rememberSaveable { mutableStateOf(true) }
    var toggle2 by rememberSaveable { mutableStateOf(false) }
    var slider by rememberSaveable { mutableFloatStateOf(0.4f) }
    var chip by rememberSaveable { mutableIntStateOf(0) }
    var text by rememberSaveable { mutableStateOf("") }

    GlassScaffold(
        topBar = {
            GlassTopBar(
                title = "Design gallery",
                subtitle = "MixLedger for Android",
                actions = {
                    MxIconButton(MxIcons.Moon, "Toggle dark theme", {
                        onThemeMode(if (c.isDark) ThemeMode.Light else ThemeMode.Dark)
                    }, filled = false)
                    MxIconButton(MxIcons.Sparkle, "Liquid Glass settings", onOpenGlassSettings, filled = false)
                },
            )
        },
        bottomBar = {
            GlassTabBar(
                items = listOf(
                    TabItem("Studio", MxIcons.Home),
                    TabItem("Projects", MxIcons.Folder),
                    TabItem("Alerts", MxIcons.Bell, badge = 3),
                    TabItem("More", MxIcons.List),
                ),
                selectedIndex = tab,
                onSelect = { tab = it },
            )
        },
        overlay = {
            GlassDialog(
                visible = dialog,
                onDismiss = { dialog = false },
                title = "Request changes?",
                message = "Nora will be notified and the song moves back to revision.",
                confirmText = "Send request",
                onConfirm = { dialog = false },
            )
            GlassSheet(visible = sheet, onDismiss = { sheet = false }) {
                MxText("Share a client link", style = MixTheme.type.title)
                MxText("Anyone with the link can listen and comment on this project.", color = c.body, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
                MxButton("Copy link", { sheet = false }, fullWidth = true, icon = MxIcons.Link)
                Box(Modifier.size(8.dp))
                MxButton("Close", { sheet = false }, style = MxButtonStyle.Ghost, fullWidth = true)
            }
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 28.dp)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Eyebrow("Studio")
                MxText("Night Drive EP", style = MixTheme.type.display, modifier = Modifier.padding(top = 6.dp))
                MxText("Six songs, three waiting on the client.", color = c.body, modifier = Modifier.padding(top = 4.dp))
            }

            MxCard {
                Eyebrow("Buttons")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    MxButton("Approve", {}, style = MxButtonStyle.Primary)
                    MxButton("Request changes", {}, style = MxButtonStyle.Ghost)
                    MxButton("Publish", {}, style = MxButtonStyle.Accent, small = true, icon = MxIcons.Share)
                    MxButton("Delivered", {}, style = MxButtonStyle.Good, small = true, icon = MxIcons.Check)
                    MxButton("Disabled", {}, enabled = false, small = true)
                    MxIconButton(MxIcons.More, "More", {})
                    MxButton("Dialog", { dialog = true }, style = MxButtonStyle.Ghost, small = true)
                    MxButton("Sheet", { sheet = true }, style = MxButtonStyle.Ghost, small = true)
                }
            }

            MxCard {
                Eyebrow("Chips and status")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", "In review", "Revision").forEachIndexed { i, label -> MxChip(label, chip == i, { chip = i }) }
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill("To mix", PillTone.ToMix)
                    StatusPill("Mixing", PillTone.Mixing)
                    CountBadge(4)
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill("In review", PillTone.InReview)
                    StatusPill("Revision", PillTone.Revision)
                    StatusPill("Approved", PillTone.Approved)
                }
            }

            MxCard {
                Eyebrow("Controls")
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MxText("Notify me about comments", Modifier.weight(1f), MixTheme.type.bodyStrong)
                    MxSwitch(toggle, { toggle = it })
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MxText("Keep client data", Modifier.weight(1f), MixTheme.type.bodyStrong)
                    MxSwitch(toggle2, { toggle2 = it })
                }
                MxSlider(slider, { slider = it }, 0f..1f, modifier = Modifier.padding(top = 8.dp), default = 0.4f, description = "Volume")
            }

            MxCard {
                Eyebrow("Input")
                MxTextField(text, { text = it }, label = "Client name", placeholder = "Nora", modifier = Modifier.padding(top = 10.dp))
                MxTextField("MX7K-92QA", {}, label = "Recovery code", mono = true, modifier = Modifier.padding(top = 12.dp))
            }

            MxCard {
                Eyebrow("Type")
                MxText("Instrument Serif", style = MixTheme.type.title, modifier = Modifier.padding(top = 8.dp))
                MxText("Inter for everything you read, JetBrains Mono for timecodes like 01:42.7", color = c.body, modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(MxIcons.Play, MxIcons.Pause, MxIcons.Compare, MxIcons.Comment, MxIcons.Download, MxIcons.Link, MxIcons.Lock, MxIcons.Waveform).forEach { MxIcon(it, size = 24.dp) }
                }
            }
        }
    }
}
