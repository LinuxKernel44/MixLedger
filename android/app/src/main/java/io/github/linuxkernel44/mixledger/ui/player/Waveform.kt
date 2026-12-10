package io.github.linuxkernel44.mixledger.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.player.Waveform
import io.github.linuxkernel44.mixledger.playback.MixEngine
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min

/** The playhead, refreshed about 30 times a second while playing (and once whenever something else changes). */
@Composable
fun rememberPositionMs(engine: MixEngine, playing: Boolean, vararg keys: Any?): LongState {
    val state = remember { mutableLongStateOf(engine.positionMs()) }
    LaunchedEffect(engine, playing, *keys) {
        state.longValue = engine.positionMs()
        while (playing) {
            delay(33)
            state.longValue = engine.positionMs()
        }
    }
    return state
}

/**
 * The web player's waveform: bars with the played part in ink, a vermilion playhead, and a dot for each comment. Tap or
 * drag to seek. Until the server has the peaks, a flat line stands in and playback still works.
 */
@Composable
fun WaveformView(
    waveform: Waveform,
    durationMs: Long,
    markersSeconds: List<Double>,
    position: LongState,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 132.dp,
) {
    val c = MixTheme.colors
    var scrub by remember { mutableStateOf<Long?>(null) }
    var widthPx by remember { mutableStateOf(1f) }
    fun at(x: Float) = ((x / widthPx).coerceIn(0f, 1f) * durationMs).toLong()
    val total = max(durationMs, 1L)
    Canvas(
        modifier.fillMaxWidth().height(height)
            .semantics { contentDescription = "Waveform. Tap or drag to seek." }
            .pointerInput(durationMs) {
                detectTapGestures { if (durationMs > 0) onSeek(at(it.x)) }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { if (durationMs > 0) scrub = at(it.x) },
                    onDragEnd = { scrub?.let(onSeek); scrub = null },
                    onDragCancel = { scrub = null },
                ) { change, _ -> if (durationMs > 0) { scrub = at(change.position.x); change.consume() } }
            },
    ) {
        widthPx = size.width
        val w = size.width
        val h = size.height
        val mid = h / 2f + 4.dp.toPx()
        val progress = ((scrub ?: position.longValue).toFloat() / total).coerceIn(0f, 1f)
        val pitch = 3.dp.toPx()
        val barW = 2.dp.toPx()
        val n = max(1, (w / pitch).toInt())
        val peaks = waveform.peaks
        if (waveform.ready && peaks.isNotEmpty()) {
            for (i in 0 until n) {
                val lo = (i.toLong() * peaks.size / n).toInt()
                val hi = max(lo + 1, ((i + 1).toLong() * peaks.size / n).toInt())
                var p = 0f
                for (j in lo until min(hi, peaks.size)) p = max(p, peaks[j])
                val amp = max(1.5.dp.toPx(), p * h * 0.4f)
                drawRoundRect(
                    if ((i + 0.5f) / n <= progress) c.primary else c.ink.copy(alpha = 0.30f),
                    Offset(i * pitch, mid - amp), Size(barW, amp * 2), CornerRadius(1.dp.toPx()),
                )
            }
        } else {
            drawRect(c.ink.copy(alpha = 0.30f), Offset(0f, mid - 1.dp.toPx()), Size(w, 2.dp.toPx()))
            drawRect(c.primary, Offset(0f, mid - 1.dp.toPx()), Size(w * progress, 2.dp.toPx()))
        }
        if (durationMs > 0) {
            for (m in markersSeconds) {
                val x = (m * 1000.0 / total * w).toFloat().coerceIn(5.dp.toPx(), w - 5.dp.toPx())
                drawCircle(c.accent, 4.5.dp.toPx(), Offset(x, 5.dp.toPx()))
            }
            drawRect(c.accent, Offset((progress * w).coerceIn(0f, w - 2.dp.toPx()), 10.dp.toPx()), Size(2.dp.toPx(), h - 10.dp.toPx()))
        }
    }
}
