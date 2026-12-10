package io.github.linuxkernel44.mixledger.ui.player

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.player.PlaySource
import io.github.linuxkernel44.mixledger.data.studio.CommentDto
import io.github.linuxkernel44.mixledger.playback.Ab
import io.github.linuxkernel44.mixledger.playback.EngineState
import io.github.linuxkernel44.mixledger.playback.MixEngine
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.GlassScaffold
import io.github.linuxkernel44.mixledger.ui.components.GlassTopBar
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxIconButton
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxSwitch
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.glass.GlassRole
import io.github.linuxkernel44.mixledger.ui.glass.glass
import io.github.linuxkernel44.mixledger.ui.glass.glassPanel
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.clock
import kotlinx.coroutines.launch

/** The full-screen player: waveform, transport, A/B comparison and the timestamped comments. */
@Composable
fun FullPlayer(engine: MixEngine, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val st by engine.state.collectAsState()
    val pos = rememberPositionMs(engine, st.playing, st.main?.key, st.durationMs)
    GlassScaffold(
        modifier,
        topBar = {
            GlassTopBar(
                title = st.track?.songName ?: "Player",
                subtitle = st.track?.subtitle,
                onBack = onClose,
                actions = { MxIconButton(MxIcons.Close, "Stop and close", { engine.stop(); onClose() }, filled = false) },
            )
        },
        bottomBar = { Dock(engine, st, pos.longValue) },
    ) { pad ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth >= 840.dp) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pane(pad, Modifier.weight(1.05f)) { Listening(engine, st, pos) }
                    Pane(pad, Modifier.weight(1f)) { Comments(engine, st, pos.longValue) }
                }
            } else {
                Pane(pad, Modifier.fillMaxSize()) {
                    Listening(engine, st, pos)
                    Comments(engine, st, pos.longValue)
                }
            }
        }
    }
}

@Composable
private fun Pane(pad: PaddingValues, modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.verticalScroll(rememberScrollState())
            .padding(top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 24.dp)
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) { content() }
}

// ---- listening -------------------------------------------------------------------------------------------------------

@Composable
private fun Listening(engine: MixEngine, st: EngineState, pos: androidx.compose.runtime.LongState) {
    val c = MixTheme.colors
    val roots = st.comments.filter { it.parentId == null }
    MxCard {
        WaveformView(st.waveform, st.durationMs, roots.map { it.at }, pos, onSeek = engine::seekTo)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MxText(clock(pos.longValue / 1000.0), style = MixTheme.type.mono, color = c.ink)
            MxText(
                when {
                    st.error != null -> st.error
                    st.notice != null -> st.notice
                    st.loading -> "Loading..."
                    st.waveformPending -> "Preparing waveform... you can already press play."
                    st.fromCache -> "Playing from this device"
                    st.buffering -> "Buffering..."
                    else -> ""
                },
                style = MixTheme.type.meta, color = if (st.error != null || st.notice != null) c.accent else c.muted, modifier = Modifier.weight(1f, fill = false).padding(horizontal = 8.dp),
            )
            MxText(clock(st.durationMs / 1000.0), style = MixTheme.type.mono, color = c.muted)
        }
    }
    val sources = st.sources
    if (sources != null && sources.all.size > 1) CompareCard(engine, st, sources.versions, sources.references)
}

@Composable
private fun CompareCard(engine: MixEngine, st: EngineState, versions: List<PlaySource>, references: List<PlaySource>) {
    val c = MixTheme.colors
    MxCard {
        Eyebrow("Listening to (A)")
        ChipScroller {
            versions.forEach { v -> MxChip(v.label, st.main?.key == v.key, { engine.setMain(v) }) }
        }
        Eyebrow("Compare with (B)")
        ChipScroller {
            MxChip("None", st.compare == null, { engine.setCompare(null) })
            versions.filter { it.key != st.main?.key }.forEach { v -> MxChip(v.label, st.compare?.key == v.key, { engine.setCompare(v) }) }
            references.forEach { r -> MxChip(r.label, st.compare?.key == r.key, { engine.setCompare(r) }, icon = MxIcons.Music) }
        }
        if (st.compare != null) {
            MxText("Both play in step. Switch A and B while it plays to hear the difference.", style = MixTheme.type.meta, color = c.muted)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    MxText("Match loudness", style = MixTheme.type.bodyStrong)
                    MxText(
                        if (st.canMatch) "Lowers the louder one to the level of the quieter." else "Needs a measured loudness on both.",
                        style = MixTheme.type.meta, color = c.muted,
                    )
                }
                MxSwitch(st.match && st.canMatch, engine::setMatch, enabled = st.canMatch)
            }
        }
    }
}

@Composable
private fun ChipScroller(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

// ---- transport -------------------------------------------------------------------------------------------------------

@Composable
private fun Dock(engine: MixEngine, st: EngineState, positionMs: Long) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Column(Modifier.fillMaxWidth().glass(glassPanel(28.dp), GlassRole.Chrome).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (st.compare != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MxButton("A · ${st.main?.shortLabel.orEmpty()}", { engine.setActive(Ab.A) }, Modifier.weight(1f), style = if (st.active == Ab.A) MxButtonStyle.Primary else MxButtonStyle.Ghost, small = true)
                    MxButton("B · ${st.compare.shortLabel}", { engine.setActive(Ab.B) }, Modifier.weight(1f), style = if (st.active == Ab.B) MxButtonStyle.Primary else MxButtonStyle.Ghost, small = true)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                MxButton("-10s", { engine.seekBy(-10_000) }, style = MxButtonStyle.Ghost, small = true, enabled = st.main != null)
                MxIconButton(
                    if (st.playing) MxIcons.Pause else MxIcons.Play, if (st.playing) "Pause" else "Play", { engine.toggle() },
                    Modifier.padding(horizontal = 20.dp), size = 64.dp, enabled = st.main != null && st.error == null, primary = true,
                )
                MxButton("+10s", { engine.seekBy(10_000) }, style = MxButtonStyle.Ghost, small = true, enabled = st.main != null)
            }
        }
    }
}

// ---- comments --------------------------------------------------------------------------------------------------------

@Composable
private fun Comments(engine: MixEngine, st: EngineState, positionMs: Long) {
    val c = MixTheme.colors
    val track = st.track ?: return
    val backend = track.backend
    val scope = rememberCoroutineScope()
    var text by rememberSaveable(st.main?.key) { mutableStateOf("") }
    var failure by remember { mutableStateOf<String?>(null) }
    val roots = st.comments.filter { it.parentId == null }
    val version = st.main?.takeIf { it.kind == io.github.linuxkernel44.mixledger.data.player.SourceKind.Version }

    MxCard {
        Eyebrow("Comments" + if (roots.isNotEmpty()) " (${roots.size})" else "")
        if (version == null) {
            MxText("Reference tracks have no comments. Switch A to one of your mixes to comment on it.", style = MixTheme.type.meta, color = c.muted)
        } else if (backend.canComment) {
            MxTextField(text, { text = it }, placeholder = "Comment at ${clock(positionMs / 1000.0)}", singleLine = false, minLines = 2)
            failure?.let { MxText(it, style = MixTheme.type.meta, color = c.accent) }
            MxButton("Comment at ${clock(positionMs / 1000.0)}", {
                val body = text.trim()
                if (body.isNotEmpty()) scope.launch {
                    runCatching { engine.addComment(body) }
                        .onSuccess { text = ""; failure = null }
                        .onFailure { failure = (it as? io.github.linuxkernel44.mixledger.data.net.ApiException)?.message ?: "The comment could not be sent." }
                }
            }, small = true, enabled = text.isNotBlank(), icon = MxIcons.Comment)
        } else {
            MxText("Enter your name on the project page to leave comments.", style = MixTheme.type.meta, color = c.muted)
        }
    }
    if (version != null && roots.isEmpty()) MxText("No comments on this version yet.", style = MixTheme.type.meta, color = c.muted)
    roots.forEach { root ->
        CommentCard(engine, st, root, st.comments.filter { it.parentId == root.id }, positionMs)
    }
}

@Composable
private fun CommentCard(engine: MixEngine, st: EngineState, root: CommentDto, replies: List<CommentDto>, positionMs: Long) {
    val c = MixTheme.colors
    val backend = st.track!!.backend
    val scope = rememberCoroutineScope()
    var replying by rememberSaveable(root.id) { mutableStateOf(false) }
    var reply by rememberSaveable(root.id) { mutableStateOf("") }
    val now = positionMs / 1000.0
    val current = now >= root.at && now < root.at + 8 && st.playing
    MxCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            MxButton(clock(root.at), { engine.seekTo((root.at * 1000).toLong()) }, style = if (current) MxButtonStyle.Accent else MxButtonStyle.Ghost, small = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MxText(root.author + if (root.pending) " · waiting to send" else if (root.resolved) " · resolved" else "", style = MixTheme.type.meta, color = c.muted)
                MxText(root.body, color = if (root.resolved) c.muted else c.ink)
                replies.forEach { r ->
                    MxText((if (r.engineer) "Engineer" else r.author) + ": " + r.body, style = MixTheme.type.meta, color = c.body, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
        val canReply = backend.canComment && backend.isEngineer && !root.pending
        val canDelete = backend.isEngineer || root.mine
        if (canReply || canDelete || backend.isEngineer) {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (canReply) MxButton(if (replying) "Cancel" else "Reply", { replying = !replying }, style = MxButtonStyle.Ghost, small = true)
                if (backend.isEngineer && !root.pending) MxButton(if (root.resolved) "Reopen" else "Resolve", { scope.launch { runCatching { engine.resolveComment(root.id, !root.resolved) } } }, style = MxButtonStyle.Ghost, small = true)
                if (canDelete) MxButton("Delete", { scope.launch { runCatching { engine.deleteComment(root.id) } } }, style = MxButtonStyle.Ghost, small = true)
            }
        }
        if (replying) {
            MxTextField(reply, { reply = it }, placeholder = "Reply to ${root.author}", singleLine = false, minLines = 2)
            MxButton("Send reply", {
                val body = reply.trim()
                if (body.isNotEmpty()) scope.launch { runCatching { engine.addComment(body, (root.at * 1000).toLong(), root.id) }.onSuccess { reply = ""; replying = false } }
            }, small = true, enabled = reply.isNotBlank())
        }
    }
}
