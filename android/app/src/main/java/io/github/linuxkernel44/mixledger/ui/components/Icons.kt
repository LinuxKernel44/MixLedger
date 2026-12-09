package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/**
 * Hand-drawn icon set on a 24 x 24 grid, drawn as round-capped strokes (or fills) so the app needs no icon library.
 * Each icon is a list of SVG path strings.
 */
@Immutable
class MxIconData(val paths: List<String>, val filled: Boolean = false) {
    constructor(vararg paths: String, filled: Boolean = false) : this(paths.toList(), filled)
}

object MxIcons {
    val Back = MxIconData("M15 5l-7 7 7 7")
    val ChevronRight = MxIconData("M9 5l7 7-7 7")
    val ChevronDown = MxIconData("M5 9l7 7 7-7")
    val Close = MxIconData("M6 6l12 12M18 6L6 18")
    val Check = MxIconData("M5 12.5l4.5 4.5L19 7.5")
    val Plus = MxIconData("M12 5v14M5 12h14")
    val Home = MxIconData("M4 11l8-7 8 7", "M6 10v9.5h4.5V15h3v4.5H18V10")
    val Folder = MxIconData("M3.5 7.5A1.5 1.5 0 015 6h4l2 2.5h8a1.5 1.5 0 011.5 1.5v8a1.5 1.5 0 01-1.5 1.5H5A1.5 1.5 0 013.5 18z")
    val Music = MxIconData("M9 18V6l10-2v12", "M9 18a3 3 0 11-6 0 3 3 0 016 0z", "M19 16a3 3 0 11-6 0 3 3 0 016 0z")
    val Bell = MxIconData("M6 16v-5a6 6 0 1112 0v5l1.5 2h-15z", "M10 20.5a2 2 0 004 0")
    val Search = MxIconData("M4 10.5a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0z", "M15.5 15.5L20 20")
    val Sliders = MxIconData("M4 7h9M17 7h3M4 17h3M11 17h9M15 4.5v5M9 14.5v5")
    val User = MxIconData("M12 12a4 4 0 100-8 4 4 0 000 8z", "M4.5 20a7.5 7.5 0 0115 0")
    val Play = MxIconData("M8 5.2v13.6a.6.6 0 00.9.5l11-6.8a.6.6 0 000-1l-11-6.8a.6.6 0 00-.9.5z", filled = true)
    val Pause = MxIconData("M7.5 5h3v14h-3z", "M13.5 5h3v14h-3z", filled = true)
    val SkipNext = MxIconData("M6 6l9 6-9 6z", "M18 6v12")
    val SkipPrev = MxIconData("M18 6l-9 6 9 6z", "M6 6v12")
    val Link = MxIconData("M10 14a4 4 0 005.7 0l3-3a4 4 0 00-5.7-5.7l-1 1", "M14 10a4 4 0 00-5.7 0l-3 3A4 4 0 0010 18.7l1-1")
    val Download = MxIconData("M12 4v11", "M7.5 11l4.5 4.5 4.5-4.5", "M5 19.5h14")
    val Comment = MxIconData("M5 5h14a1.5 1.5 0 011.5 1.5v9A1.5 1.5 0 0119 17h-7l-4.5 3.5V17H5a1.5 1.5 0 01-1.5-1.5v-9A1.5 1.5 0 015 5z")
    val Share = MxIconData("M12 15V4", "M8 8l4-4 4 4", "M5 13v6h14v-6")
    val More = MxIconData("M5 12h.01M12 12h.01M19 12h.01")
    val Eye = MxIconData("M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z", "M12 15a3 3 0 100-6 3 3 0 000 6z")
    val Trash = MxIconData("M5 7h14", "M9 7V4.5h6V7", "M7 7l1 12.5h8L17 7", "M10 11v5M14 11v5")
    val Refresh = MxIconData("M19.5 12a7.5 7.5 0 11-2.2-5.3", "M19.5 4.5V9H15")
    val Lock = MxIconData("M6.5 11h11v9h-11z", "M8.5 11V8a3.5 3.5 0 017 0v3")
    val Waveform = MxIconData("M4 10v4M8 6v12M12 8.5v7M16 4v16M20 10v4")
    val Clock = MxIconData("M12 20.5a8.5 8.5 0 100-17 8.5 8.5 0 000 17z", "M12 7.5V12l3 2")
    val Compare = MxIconData("M8 5L4 9h16", "M16 19l4-4H4")
    val Mail = MxIconData("M4 6h16v12H4z", "M4 7l8 6 8-6")
    val Moon = MxIconData("M20 14.5A8 8 0 019.5 4 8 8 0 1020 14.5z")
    val Sparkle = MxIconData("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z", "M19 16v4M17 18h4")
    val List = MxIconData("M5 6h14M5 12h14M5 18h9")
    val Warning = MxIconData("M12 4l9 16H3z", "M12 10v4M12 17h.01")
    val Edit = MxIconData("M4 20l1-4L16 5l3 3L8 19z", "M14 7l3 3")
    val Volume = MxIconData("M4 9.5h3.5L12 6v12l-4.5-3.5H4z", "M15.5 9a4 4 0 010 6")
    val Archive = MxIconData("M4 5h16v4H4z", "M5.5 9v10h13V9", "M10 13h4")
    val Info = MxIconData("M12 20.5a8.5 8.5 0 100-17 8.5 8.5 0 000 17z", "M12 11v5M12 8h.01")
    val Cloud = MxIconData("M7 18a4 4 0 01-.5-7.97A5.5 5.5 0 0117 9.5a4 4 0 01.5 8.5z")
    val Globe = MxIconData("M12 20.5a8.5 8.5 0 100-17 8.5 8.5 0 000 17z", "M3.5 12h17", "M12 3.5c2.5 2.5 3.5 5.5 3.5 8.5s-1 6-3.5 8.5C9.5 18 8.5 15 8.5 12S9.5 6 12 3.5z")
    val Shield = MxIconData("M12 3.5l7 2.5v5.5c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9V6z", "M9 12l2.2 2.2L15.5 10")
    val Qr = MxIconData("M4 4h6v6H4z", "M14 4h6v6h-6z", "M4 14h6v6H4z", "M14 14h2v2h-2zM18 14h2v2h-2zM14 18h2v2h-2zM18 18h2v2h-2z")
}

private val parser = PathParser()

/** Draws an [MxIconData] scaled to [size]. */
@Composable
fun MxIcon(
    icon: MxIconData,
    modifier: Modifier = Modifier,
    tint: Color = MixTheme.colors.ink,
    size: Dp = 22.dp,
    strokeWidth: Float = 1.8f,
) {
    val paths = remember(icon) { icon.paths.map { PathParser().parsePathString(it).toPath() } }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            val style = if (icon.filled) Fill else Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            paths.forEach { p: Path -> drawPath(p, tint, style = style) }
        }
    }
}
