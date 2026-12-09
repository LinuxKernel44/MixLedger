package io.github.linuxkernel44.mixledger.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Design tokens, copied from the web app's `:root` variables (backend/app/static/assets/app.css) so both clients
 * look the same. The dark palette is the Android-only twin: same warm hue, same vermilion accent, lifted for contrast.
 */
@Immutable
data class MixColors(
    val isDark: Boolean,
    val bg: Color,
    val panel: Color,
    val panel2: Color,
    val line: Color,
    val line2: Color,
    val ink: Color,
    val body: Color,
    val muted: Color,
    val accent: Color,
    val accentBg: Color,
    val accentInk: Color,
    val good: Color,
    val goodBg: Color,
    val goodInk: Color,
    val warn: Color,
    val soft: Color,
    val rest: Color,
    /** Text/icon color on top of [ink]-filled surfaces (primary buttons, selected chips). */
    val onInk: Color,
    /** Text/icon color on top of [accent]-filled surfaces. */
    val onAccent: Color,
)

val LightColors = MixColors(
    isDark = false,
    bg = Color(0xFFF5F4EF),
    panel = Color(0xFFFFFFFF),
    panel2 = Color(0xFFFBFAF6),
    line = Color(0xFFE3E0D6),
    line2 = Color(0xFFD9D5C8),
    ink = Color(0xFF14130F),
    body = Color(0xFF4A473F),
    muted = Color(0xFF6B685F),
    accent = Color(0xFFB5340F),
    accentBg = Color(0xFFFBE3DC),
    accentInk = Color(0xFF7A220A),
    good = Color(0xFF2E7D3A),
    goodBg = Color(0xFFDCEFD9),
    goodInk = Color(0xFF1F5A2B),
    warn = Color(0xFFE0A92B),
    soft = Color(0xFFEEEBE1),
    rest = Color(0xFFCFCABB),
    onInk = Color(0xFFFFFFFF),
    onAccent = Color(0xFFFFFFFF),
)

val DarkColors = MixColors(
    isDark = true,
    bg = Color(0xFF12110E),
    panel = Color(0xFF1C1B17),
    panel2 = Color(0xFF181713),
    line = Color(0xFF2E2C26),
    line2 = Color(0xFF3A3830),
    ink = Color(0xFFF3F1EA),
    body = Color(0xFFCAC6BA),
    muted = Color(0xFF9A978B),
    accent = Color(0xFFE0562F),
    accentBg = Color(0xFF3A1B11),
    accentInk = Color(0xFFFFB9A3),
    good = Color(0xFF6CC27A),
    goodBg = Color(0xFF1C2E1F),
    goodInk = Color(0xFFA9E3B2),
    warn = Color(0xFFE0A92B),
    soft = Color(0xFF24231E),
    rest = Color(0xFF4A473F),
    onInk = Color(0xFF14130F),
    onAccent = Color(0xFFFFFFFF),
)
