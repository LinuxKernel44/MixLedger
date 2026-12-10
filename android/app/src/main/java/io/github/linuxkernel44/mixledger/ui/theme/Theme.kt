package io.github.linuxkernel44.mixledger.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

val LocalMixColors = staticCompositionLocalOf { FernColors }
val LocalMixType = staticCompositionLocalOf { MixTypography() }

/** Shorthand accessors: `MixTheme.colors.ink`, `MixTheme.type.body`. */
object MixTheme {
    val colors: MixColors @Composable @ReadOnlyComposable get() = LocalMixColors.current
    val type: MixTypography @Composable @ReadOnlyComposable get() = LocalMixType.current
}

/** Radii and sizes shared by every component. Cards are 18 dp, fields 12, pills fully round. */
object MixDims {
    val cardRadius = 18.dp
    val fieldRadius = 12.dp
    val minTouch = 44.dp
    val screenPad = 20.dp
}

/** The app has a single theme (Fern): no light/dark switch, whatever the system setting is. */
@Composable
fun MixLedgerTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalMixColors provides FernColors,
        LocalMixType provides MixTypography(),
        content = content,
    )
}
