package io.github.linuxkernel44.mixledger.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.linuxkernel44.mixledger.playback.MixEngine
import io.github.linuxkernel44.mixledger.ui.components.MxIconButton
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.glass.GlassRole
import io.github.linuxkernel44.mixledger.ui.glass.glass
import io.github.linuxkernel44.mixledger.ui.glass.glassPanel
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import kotlin.math.max

/** The pill above the tab bar while something is loaded: tap it to open the full player. */
@Composable
fun MiniPlayer(engine: MixEngine, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val st by engine.state.collectAsState()
    val track = st.track ?: return
    val c = MixTheme.colors
    val pos = rememberPositionMs(engine, st.playing, st.main?.key)
    Box(modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
        Box(Modifier.fillMaxWidth().glass(glassPanel(24.dp), GlassRole.Chrome)) {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MxIconButton(
                    if (st.playing) MxIcons.Pause else MxIcons.Play,
                    if (st.playing) "Pause" else "Play",
                    { engine.toggle() }, size = 44.dp, enabled = st.error == null, primary = true,
                )
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    MxText(track.songName, style = MixTheme.type.bodyStrong, maxLines = 1)
                    MxText(
                        st.error ?: if (st.loading) "Loading..." else listOfNotNull(st.main?.label, st.compare?.let { "vs ${it.label}" }).joinToString(" · "),
                        style = MixTheme.type.meta.copy(lineHeight = 15.sp), color = if (st.error != null) c.accent else c.muted, maxLines = 1,
                    )
                }
                MxIconButton(MxIcons.Close, "Close player", { engine.stop() }, filled = false, size = 40.dp, tint = c.muted)
            }
            Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).padding(horizontal = 18.dp)) {
                drawRect(c.line2, Offset.Zero, Size(size.width, size.height))
                val total = max(st.durationMs, 1L)
                drawRect(c.primary, Offset.Zero, Size(size.width * (pos.longValue.toFloat() / total).coerceIn(0f, 1f), size.height))
            }
        }
    }
}

