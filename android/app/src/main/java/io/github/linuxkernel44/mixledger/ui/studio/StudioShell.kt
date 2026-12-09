package io.github.linuxkernel44.mixledger.ui.studio

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import io.github.linuxkernel44.mixledger.playback.MixEngine
import io.github.linuxkernel44.mixledger.ui.player.AskForNotifications
import io.github.linuxkernel44.mixledger.ui.player.FullPlayer
import io.github.linuxkernel44.mixledger.ui.player.MiniPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.BuildConfig
import io.github.linuxkernel44.mixledger.data.studio.StudioRepository
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.GlassDialog
import io.github.linuxkernel44.mixledger.ui.components.GlassScaffold
import io.github.linuxkernel44.mixledger.ui.components.GlassSurface
import io.github.linuxkernel44.mixledger.ui.components.GlassTabBar
import io.github.linuxkernel44.mixledger.ui.components.GlassTopBar
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxIconButton
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.TabItem
import io.github.linuxkernel44.mixledger.ui.glass.glassPanel
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Everything the studio shell needs from the app. */
data class StudioActions(
    val onLogout: () -> Unit,
    val onChangeServer: () -> Unit,
    val onThemeMode: (ThemeMode) -> Unit,
    val onOpenGlassSettings: () -> Unit,
    val onOpenGallery: () -> Unit,
    val onPreviewClient: () -> Unit = {},
    val onPreviewDelivery: () -> Unit = {},
    val settings: io.github.linuxkernel44.mixledger.data.UiSettingsStore? = null,
    val onClearSaved: () -> Unit = {},
)

private val tabs = listOf(
    TabItem("Studio", MxIcons.Home),
    TabItem("Projects", MxIcons.Folder),
    TabItem("Alerts", MxIcons.Bell),
    TabItem("More", MxIcons.List),
)

/** The signed-in frame: floating tab bar over the four studio areas, with a back stack for projects, songs, the journal and search. */
@Composable
fun StudioShell(
    username: String,
    host: String?,
    demo: Boolean,
    repo: StudioRepository,
    engine: MixEngine,
    themeMode: ThemeMode,
    actions: StudioActions,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val uriHandler = LocalUriHandler.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val stackState = rememberSaveable { mutableStateOf("") }
    var toast by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var unread by remember { mutableIntStateOf(0) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    val playerState by engine.state.collectAsState()

    fun stackOf(raw: String) = raw.split("|").filter { it.isNotEmpty() }.mapNotNull(Route::decode)
    fun setStack(list: List<Route>) { stackState.value = list.joinToString("|") { it.encode() } }
    val stack = stackOf(stackState.value)

    // The env outlives recompositions, so its callbacks read the current stack when they run, not when they were made.
    val env = remember(repo, engine) {
        StudioEnv(
            repo = repo, scope = scope,
            push = { setStack(stackOf(stackState.value) + it) },
            pop = { setStack(stackOf(stackState.value).dropLast(1)) },
            toast = { toast = it }, confirm = { confirm = it },
            copy = { label, text -> scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, text))) } },
            openUrl = { uriHandler.openUri(it) },
            engine = engine,
            openPlayer = { playerOpen = true },
        )
    }

    LaunchedEffect(toast) { if (toast != null) { delay(3200); toast = null } }
    // Unread count for the Alerts badge: now and then while the app is open.
    LaunchedEffect(repo, env.tick) {
        while (true) {
            runCatching { unread = repo.notifications().unread }
            delay(60_000)
        }
    }
    BackHandler(enabled = stack.isNotEmpty()) { env.pop() }

    val route = stack.lastOrNull()
    val title = when (route) {
        is Route.Project -> "Project"
        is Route.Song -> "Song"
        Route.Journal -> "Journal"
        Route.Search -> "Search"
        Route.Settings -> "Settings"
        null -> tabs[tab].label
    }

    // The player only exists while something is loaded.
    LaunchedEffect(playerState.hasTrack) { if (!playerState.hasTrack) playerOpen = false }
    AskForNotifications(playerState.hasTrack)

    CompositionLocalProvider(LocalStudio provides env, LocalReloadTick provides env.tick) {
      Box(Modifier.fillMaxSize()) {
        GlassScaffold(
            topBar = {
                GlassTopBar(
                    title = title,
                    subtitle = if (demo) "Demo mode" else host,
                    onBack = if (route != null) ({ env.pop() }) else null,
                    actions = {
                        if (route != Route.Search) MxIconButton(MxIcons.Search, "Search", { env.push(Route.Search) }, filled = false)
                        MxIconButton(MxIcons.Refresh, "Refresh", { env.refresh() }, filled = false)
                    },
                )
            },
            bottomBar = {
                Column {
                    MiniPlayer(engine, onOpen = { playerOpen = true })
                    GlassTabBar(tabs.mapIndexed { i, t -> if (i == 2) t.copy(badge = unread) else t }, tab, { tab = it; setStack(emptyList()) })
                }
            },
            overlay = {
                ToastHost(toast)
                val c = confirm
                GlassDialog(
                    visible = c != null, onDismiss = { confirm = null },
                    title = c?.title.orEmpty(), message = c?.message, confirmText = c?.confirmText ?: "OK",
                    destructive = c?.destructive ?: false,
                    onConfirm = { c?.onConfirm?.invoke(); confirm = null },
                )
            },
        ) { pad ->
            key(route?.encode() ?: "tab$tab") {
                when (route) {
                    is Route.Project -> ProjectScreen(pad, route.id)
                    is Route.Song -> SongScreen(pad, route.id)
                    Route.Journal -> JournalScreen(pad)
                    Route.Search -> SearchScreen(pad)
                    Route.Settings -> actions.settings?.let { StudioSettingsScreen(pad, it, demo, actions.onClearSaved) }
                    null -> when (tab) {
                        0 -> DashboardScreen(pad, username)
                        1 -> ProjectsScreen(pad)
                        2 -> AlertsScreen(pad)
                        else -> MoreTab(pad, username, host, demo, themeMode, actions)
                    }
                }
            }
        }
        AnimatedVisibility(playerOpen && playerState.hasTrack, Modifier.fillMaxSize(), enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            BackHandler { playerOpen = false }
            FullPlayer(engine, onClose = { playerOpen = false })
        }
      }
    }
}

@Composable
internal fun BoxScope.ToastHost(message: String?) {
    if (message == null) return
    Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 92.dp, start = 24.dp, end = 24.dp)) {
        GlassSurface(glassPanel(22.dp)) {
            MxText(message, Modifier.padding(horizontal = 18.dp, vertical = 12.dp), style = MixTheme.type.bodyStrong)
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
    val env = LocalStudio.current
    val c = MixTheme.colors
    Page(pad) {
        MxCard {
            Eyebrow("Account")
            MxText(username, style = MixTheme.type.title)
            MxText(if (demo) "Demo mode: sample data, no server." else "Signed in to $host", color = c.body)
            MxButton("Sign out", actions.onLogout, style = MxButtonStyle.Ghost, fullWidth = true)
            if (!demo) MxButton("Change server", actions.onChangeServer, style = MxButtonStyle.Ghost, fullWidth = true)
        }
        MxCard {
            Eyebrow("Studio")
            MxButton("Session journal", { env.push(Route.Journal) }, style = MxButtonStyle.Ghost, icon = MxIcons.List, fullWidth = true)
            if (actions.settings != null) MxButton("Settings", { env.push(Route.Settings) }, style = MxButtonStyle.Ghost, icon = MxIcons.Sparkle, fullWidth = true)
        }
        if (demo) {
            MxCard {
                Eyebrow("See what your clients see")
                MxText("Preview the private pages a client opens from the link you send.", color = c.body, style = MixTheme.type.meta)
                MxButton("Client view", actions.onPreviewClient, style = MxButtonStyle.Ghost, icon = MxIcons.Link, fullWidth = true)
                MxButton("Final delivery", actions.onPreviewDelivery, style = MxButtonStyle.Ghost, icon = MxIcons.Download, fullWidth = true)
            }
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
