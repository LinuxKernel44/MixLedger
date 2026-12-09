package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.GlassRole
import io.github.linuxkernel44.mixledger.ui.glass.LocalGlass
import io.github.linuxkernel44.mixledger.ui.glass.ProvideBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.glass
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import kotlin.math.roundToInt

/**
 * Slider with a glass thumb. Tap or drag to set; double-tap resets to [default] when given.
 * [ticks] are positions in 0..1 drawn under the track (the default position is drawn taller).
 */
@Composable
private fun SliderCore(
    fraction: Float,
    onFraction: (Float) -> Unit,
    modifier: Modifier,
    ticks: List<Float>,
    tallTick: Float?,
    onDoubleTap: (() -> Unit)?,
    describe: String,
) {
    val c = MixTheme.colors
    val env = LocalGlass.current
    val current by rememberUpdatedState(onFraction)
    val double by rememberUpdatedState(onDoubleTap)
    var widthPx by remember { mutableIntStateOf(1) }
    val thumb = 28.dp
    val thumbPx = with(LocalDensity.current) { thumb.toPx() }
    val backdrop = rememberLayerBackdrop()
    fun at(x: Float) = current(((x - thumbPx / 2) / (widthPx - thumbPx).coerceAtLeast(1f)).coerceIn(0f, 1f))
    val f = fraction.coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(40.dp).onSizeChanged { widthPx = it.width }
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(f, 0f..1f); contentDescription = describe }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { double?.invoke() }, onTap = { at(it.x) }) }
            .pointerInput(Unit) { detectHorizontalDragGestures(onDragStart = { at(it.x) }) { change, _ -> at(change.position.x); change.consume() } },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Everything the thumb should refract lives in this layer: the track, its fill and the tick marks.
        Box(Modifier.matchParentSize().layerBackdrop(backdrop), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(6.dp).background(c.line, CircleShape))
            Box(
                Modifier.height(6.dp).offset { IntOffset(0, 0) }
                    .then(Modifier.size(width = with(LocalDensity.current) { (thumbPx / 2 + (widthPx - thumbPx) * f).toDp() }, height = 6.dp))
                    .background(c.ink, CircleShape),
            )
            ticks.forEach { t ->
                val tall = tallTick != null && kotlin.math.abs(t - tallTick) < 1e-4f
                val x = ((widthPx - thumbPx) * t + thumbPx / 2).roundToInt()
                Box(Modifier.offset { IntOffset(x - 2, if (tall) 11 else 16) }.size(4.dp, if (tall) 14.dp else 8.dp).background(c.muted.copy(alpha = if (tall) 0.9f else 0.5f), CircleShape))
            }
        }
        ProvideBackdrop(backdrop) {
            val thumbModifier = if (env.active) {
                Modifier.glass(CircleShape, GlassRole.Control, tint = Color.White.copy(alpha = if (c.isDark) 0.55f else 0.78f)).border(0.75.dp, c.line2, CircleShape)
            } else {
                Modifier.shadow(3.dp, CircleShape, clip = false).background(if (c.isDark) Color(0xFFEDEBE4) else Color.White, CircleShape).border(0.5.dp, c.line2, CircleShape)
            }
            Box(Modifier.offset { IntOffset(((widthPx - thumbPx) * f).roundToInt(), 0) }.size(thumb).then(thumbModifier))
        }
    }
}

@Composable
fun MxSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    default: Float? = null,
    description: String = "",
) {
    val span = valueRange.endInclusive - valueRange.start
    SliderCore(
        fraction = (value - valueRange.start) / span,
        onFraction = { onValueChange(valueRange.start + it * span) },
        modifier = modifier,
        ticks = emptyList(),
        tallTick = null,
        onDoubleTap = default?.let { d -> { onValueChange(d) } },
        describe = description,
    )
}

/** Slider that snaps to labelled steps. The default step is marked with a taller tick. */
@Composable
fun MxStepSlider(
    index: Int,
    count: Int,
    onIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    defaultIndex: Int? = null,
    description: String = "",
) {
    val last = (count - 1).coerceAtLeast(1)
    val latest by rememberUpdatedState(index)
    SliderCore(
        fraction = index.toFloat() / last,
        onFraction = { val i = (it * last).roundToInt(); if (i != latest) onIndexChange(i) },
        modifier = modifier,
        ticks = (0..last).map { it.toFloat() / last },
        tallTick = defaultIndex?.let { it.toFloat() / last },
        onDoubleTap = defaultIndex?.let { d -> { onIndexChange(d) } },
        describe = description,
    )
}
