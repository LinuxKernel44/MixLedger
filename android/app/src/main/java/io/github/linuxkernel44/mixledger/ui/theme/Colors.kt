package io.github.linuxkernel44.mixledger.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * The Fern theme: the app's one and only palette. A light theme in the spirit of the web's warm paper, but green and
 * lit from above, drawn over a fern wallpaper. Surfaces are translucent whites so the wallpaper shows through; the
 * brick red of the logo stays as the colour of attention (unread, recording, alerts).
 */
@Immutable
data class MixColors(
    /** Plain colour behind the wallpaper (shown for a frame while it loads). */
    val bg: Color,
    /** Translucent white surface for cards, fields and flat controls. */
    val panel: Color,
    val panel2: Color,
    /** Opaque cream for chrome that content scrolls under when glass is off (tab bar, sheets). */
    val panelSolid: Color,
    /** Hairline between rows. */
    val line: Color,
    /** Border of fields and outlined controls. */
    val line2: Color,
    val ink: Color,
    val body: Color,
    val muted: Color,
    /** Brick red: things that need attention. */
    val accent: Color,
    val accentBg: Color,
    val accentInk: Color,
    /** Leaf green: primary actions, selected states, progress. */
    val primary: Color,
    val good: Color,
    val goodBg: Color,
    val goodInk: Color,
    val warn: Color,
    val soft: Color,
    val rest: Color,
    /** Text/icon color on top of [primary]-filled surfaces. */
    val onPrimary: Color,
    /** Text/icon color on top of [accent]-filled surfaces. */
    val onAccent: Color,
)

val FernColors = MixColors(
    bg = Color(0xFFF4F3CD),
    panel = Color(0x9EFFFFFF),
    panel2 = Color(0x70FFFFFF),
    panelSolid = Color(0xFFF7F8E6),
    line = Color(0x2614301A),
    line2 = Color(0x5214301A),
    ink = Color(0xFF14301A),
    body = Color(0xFF2D4B2F),
    muted = Color(0xFF3F5929),
    accent = Color(0xFFB5340F),
    accentBg = Color(0xFFFBE3DC),
    accentInk = Color(0xFF7A220A),
    primary = Color(0xFF2F7A2C),
    good = Color(0xFF2F7A2C),
    goodBg = Color(0xFFDDEFC9),
    goodInk = Color(0xFF1D4F1C),
    warn = Color(0xFFD9A21F),
    soft = Color(0x66FFFFFF),
    rest = Color(0xFF9FB47A),
    onPrimary = Color(0xFFFFFFFF),
    onAccent = Color(0xFFFFFFFF),
)
