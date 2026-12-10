package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.studio.Progress
import io.github.linuxkernel44.mixledger.data.studio.SongStatus
import io.github.linuxkernel44.mixledger.data.studio.StudioRepository
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxIcon
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.PillTone
import io.github.linuxkernel44.mixledger.ui.components.StatusPill
import io.github.linuxkernel44.mixledger.ui.components.tappable
import io.github.linuxkernel44.mixledger.ui.components.rememberPress
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** A confirmation the user must accept before something destructive happens. */
data class Confirm(val title: String, val message: String, val confirmText: String, val destructive: Boolean = true, val onConfirm: () -> Unit)

/** Where a back-stack entry leads. Stored as a string so it survives rotation and process death. */
sealed interface Route {
    data class Project(val id: Long) : Route
    data class Song(val id: Long) : Route
    data object Journal : Route
    data object Search : Route
    data object Settings : Route
    data object Links : Route

    fun encode() = when (this) { is Project -> "project:$id"; is Song -> "song:$id"; Journal -> "journal"; Search -> "search"; Settings -> "settings"; Links -> "links" }

    companion object {
        fun decode(s: String): Route? = when {
            s == "journal" -> Journal
            s == "search" -> Search
            s == "settings" -> Settings
            s == "links" -> Links
            s.startsWith("project:") -> s.removePrefix("project:").toLongOrNull()?.let(::Project)
            s.startsWith("song:") -> s.removePrefix("song:").toLongOrNull()?.let(::Song)
            else -> null
        }
    }
}

/** Shared services for every studio screen: the data, navigation, toasts, confirmations, the clipboard. */
@Stable
class StudioEnv(
    val repo: StudioRepository,
    val scope: CoroutineScope,
    val push: (Route) -> Unit,
    val pop: () -> Unit,
    val toast: (String) -> Unit,
    val confirm: (Confirm) -> Unit,
    val copy: (label: String, text: String) -> Unit,
    val openUrl: (String) -> Unit,
    val engine: io.github.linuxkernel44.mixledger.playback.MixEngine,
    /** Opens the full player (after loading a song into it with [play]). */
    val openPlayer: () -> Unit,
) {
    /** Loads a song's mix into the shared player and opens the full-screen player. */
    fun play(songId: Long, songName: String, subtitle: String, versionId: Long?, compareWith: String? = null) {
        engine.open(io.github.linuxkernel44.mixledger.playback.TrackInfo(songId, songName, subtitle, repo.playback), versionId, autoplay = compareWith == null, compareWith = compareWith)
        openPlayer()
    }

    /** Bumped after changes so every visible list reloads. */
    var tick by mutableIntStateOf(0)
        private set

    fun refresh() { tick++ }

    /** Runs a change in the background, toasts the server's message if it fails, and reloads the screens on success. */
    fun run(failure: String? = null, success: String? = null, block: suspend () -> Unit, after: () -> Unit = {}) {
        scope.launch {
            try {
                block()
                success?.let(toast)
                after()
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.kind != ApiErrorKind.Unauthorized) toast(e.message)
            } catch (e: Exception) {
                toast(failure ?: "That did not work.")
            }
        }
    }
}

val LocalStudio = staticCompositionLocalOf<StudioEnv> { error("StudioEnv not provided") }

/** Bumped by a shell to make every visible [rememberResource] load again (after a change, or on "Refresh"). */
val LocalReloadTick = compositionLocalOf { 0 }

/** What a screen shows while it loads its data. */
@Stable
class Resource<T>(val value: T?, val loading: Boolean, val error: String?, val reload: () -> Unit)

@Composable
fun <T> rememberResource(vararg keys: Any?, block: suspend () -> T): Resource<T> {
    val tick = LocalReloadTick.current
    var value by remember(*keys) { mutableStateOf<T?>(null) }
    var error by remember(*keys) { mutableStateOf<String?>(null) }
    var loading by remember(*keys) { mutableStateOf(true) }
    var local by remember(*keys) { mutableIntStateOf(0) }
    LaunchedEffect(*keys, tick, local) {
        loading = true
        try {
            value = block()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            error = e.message
        } catch (e: Exception) {
            android.util.Log.w("StudioResource", "Load failed: ${e::class.java.simpleName}: ${e.message?.take(160)}")
            error = "Could not load this."
        }
        loading = false
    }
    return Resource(value, loading, error) { local++ }
}

/** True while the shell is showing answers saved on this device (the server could not be reached). */
val LocalOffline = compositionLocalOf { false }

/** The widest a page body gets: on tablets and unfolded foldables the content stays a comfortable column. */
val PageMaxWidth = 720.dp

/** Scrolling page body that leaves room for the floating bars. */
@Composable
fun Page(pad: PaddingValues, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.fillMaxSize().widthIn(max = PageMaxWidth).verticalScroll(rememberScrollState())
                .padding(top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 28.dp)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (LocalOffline.current) OfflineNote()
            content()
        }
    }
}

@Composable
fun OfflineNote() {
    val c = MixTheme.colors
    MxCard {
        MxText("Offline", style = MixTheme.type.bodyStrong)
        MxText("Showing what this device saved the last time. Changes need a connection, except comments: those are sent as soon as you are back online.", style = MixTheme.type.meta, color = c.muted)
    }
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Eyebrow(title)
        content()
    }
}

@Composable
fun LoadingNote() = MxText("Loading...", color = MixTheme.colors.muted)

@Composable
fun ErrorNote(message: String, onRetry: () -> Unit) {
    MxCard {
        MxText(message, color = MixTheme.colors.accent, style = MixTheme.type.bodyStrong)
        MxButton("Try again", onRetry, style = MxButtonStyle.Ghost, small = true)
    }
}

/** Shows [res]: a loading note, the error, or the content once it has arrived. Keeps old content while refreshing. */
@Composable
fun <T> Loaded(res: Resource<T>, content: @Composable (T) -> Unit) {
    val v = res.value
    when {
        v != null -> content(v)
        res.error != null -> ErrorNote(res.error, res.reload)
        else -> LoadingNote()
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) = MxText(text, modifier, MixTheme.type.meta, MixTheme.colors.muted)

/** One row of a flush list card: a title block and an optional trailing element, with a hairline above all but the first. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    first: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
) {
    val c = MixTheme.colors
    val press = rememberPress(enabled = onClick != null, pressedScale = 0.985f)
    Column(modifier.fillMaxWidth()) {
        if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        Row(
            Modifier.fillMaxWidth().let { if (onClick != null) it.tappable(press, onClick = onClick) else it }.padding(horizontal = 18.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MxText(title, style = MixTheme.type.bodyStrong)
                if (sub != null) MxText(sub, style = MixTheme.type.meta, color = c.muted)
                if (below != null) Box(Modifier.padding(top = 8.dp)) { below() }
            }
            trailing?.invoke()
            if (trailing == null && onClick != null && below == null) MxIcon(MxIcons.ChevronRight, tint = c.muted, size = 18.dp)
        }
    }
}

/** A card whose rows run edge to edge (the web's `.card.flush`). */
@Composable
fun FlushCard(content: @Composable ColumnScope.() -> Unit) = MxCard(padding = PaddingValues(0.dp), content = {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(0.dp), content = content)
})

fun SongStatus.tone() = when (this) {
    SongStatus.ToMix -> PillTone.ToMix
    SongStatus.Mixing -> PillTone.Mixing
    SongStatus.InReview -> PillTone.InReview
    SongStatus.Revision -> PillTone.Revision
    SongStatus.Approved -> PillTone.Approved
}

@Composable
fun SongStatusPill(wire: String) {
    val s = SongStatus.of(wire)
    StatusPill(s.label, s.tone())
}

/** The web's segmented progress bar: one coloured piece per status, widest first as in the web. */
@Composable
fun StatusBar(counts: Map<SongStatus, Int>, modifier: Modifier = Modifier) {
    val c = MixTheme.colors
    val total = counts.values.sum()
    Row(modifier.fillMaxWidth().height(8.dp).background(c.line, RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        if (total > 0) for (s in listOf(SongStatus.Approved, SongStatus.InReview, SongStatus.Revision, SongStatus.Mixing, SongStatus.ToMix)) {
            val n = counts[s] ?: 0
            if (n == 0) continue
            val color = when (s) {
                SongStatus.Approved -> c.good
                SongStatus.InReview -> c.warn
                SongStatus.Revision -> c.accent
                SongStatus.Mixing -> androidx.compose.ui.graphics.Color(0xFF7FB35A)
                SongStatus.ToMix -> c.rest
            }
            Box(Modifier.weight(n.toFloat()).height(8.dp).background(color))
        }
    }
}

fun Progress.counts(): Map<SongStatus, Int> = SongStatus.entries.associateWith { count(it) }

fun legend(counts: Map<SongStatus, Int>): String =
    listOf(SongStatus.Approved, SongStatus.InReview, SongStatus.Revision, SongStatus.Mixing, SongStatus.ToMix)
        .filter { (counts[it] ?: 0) > 0 }.joinToString(" · ") { "${counts[it]} ${it.label.lowercase()}" }

/** Makes a whole card tappable with the app's press feedback. */
@Composable
fun Modifier.tapCard(onClick: () -> Unit): Modifier {
    val press = rememberPress(pressedScale = 0.985f)
    return this.graphicsLayer { scaleX = press.scale.value; scaleY = press.scale.value }.tappable(press, onClick = onClick)
}

/** A bordered group of rows inside another card (a folder list inside a form card). */
@Composable
fun FlushCardInline(content: @Composable ColumnScope.() -> Unit) {
    val c = MixTheme.colors
    Column(
        Modifier.fillMaxWidth().background(c.panel2, RoundedCornerShape(12.dp)),
        verticalArrangement = Arrangement.spacedBy(0.dp),
        content = content,
    )
}

/** Launches a call that can fail and toasts the failure. */
fun CoroutineScope.launchCatching(env: StudioEnv, block: suspend () -> Unit) {
    launch {
        try { block() } catch (e: CancellationException) { throw e } catch (e: ApiException) { env.toast(e.message) } catch (e: Exception) { env.toast("That did not work.") }
    }
}

/** A tick box row for choosing items (files in a delivery). */
@Composable
fun CheckRow(title: String, sub: String?, checked: Boolean, onToggle: () -> Unit, first: Boolean = false, trailing: (@Composable () -> Unit)? = null) {
    val c = MixTheme.colors
    val press = rememberPress(pressedScale = 0.99f)
    Column(Modifier.fillMaxWidth()) {
        if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        Row(
            Modifier.fillMaxWidth().tappable(press, role = androidx.compose.ui.semantics.Role.Checkbox, onClick = onToggle).padding(horizontal = 14.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(22.dp).background(if (checked) c.primary else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(6.dp))
                    .border(1.5.dp, if (checked) c.primary else c.line2, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) { if (checked) MxIcon(MxIcons.Check, tint = c.onPrimary, size = 14.dp, strokeWidth = 2.4f) }
            Column(Modifier.weight(1f)) {
                MxText(title, style = MixTheme.type.bodyStrong)
                if (sub != null) MxText(sub, style = MixTheme.type.meta, color = c.muted)
            }
            trailing?.invoke()
        }
    }
}

/** Expiry choices shared by links and deliveries. `null` means it never expires. */
val ExpiryChoices: List<Pair<String, Int?>> = listOf("7 days" to 7, "30 days" to 30, "90 days" to 90, "Never" to null)
