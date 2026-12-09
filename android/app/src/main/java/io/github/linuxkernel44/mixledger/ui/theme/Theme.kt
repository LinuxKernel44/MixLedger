package io.github.linuxkernel44.mixledger.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/** How the app picks its palette. */
enum class ThemeMode { System, Light, Dark }

val LocalMixColors = staticCompositionLocalOf { LightColors }
val LocalMixType = staticCompositionLocalOf { MixTypography() }

/** Shorthand accessors: `MixTheme.colors.ink`, `MixTheme.type.body`. */
object MixTheme {
    val colors: MixColors @Composable @ReadOnlyComposable get() = LocalMixColors.current
    val type: MixTypography @Composable @ReadOnlyComposable get() = LocalMixType.current
}

/** Radii and sizes shared by every component (values from the web CSS: cards 16, fields 10, pills fully round). */
object MixDims {
    val cardRadius = 16.dp
    val fieldRadius = 10.dp
    val minTouch = 44.dp
    val screenPad = 20.dp
}

@Composable
fun MixLedgerTheme(mode: ThemeMode = ThemeMode.System, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    CompositionLocalProvider(
        LocalMixColors provides (if (dark) DarkColors else LightColors),
        LocalMixType provides MixTypography(),
        content = content,
    )
}
