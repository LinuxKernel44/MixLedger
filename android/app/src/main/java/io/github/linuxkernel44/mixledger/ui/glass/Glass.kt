package io.github.linuxkernel44.mixledger.ui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropRendering
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.isRuntimeShaderSupported
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import io.github.linuxkernel44.mixledger.data.GLASS_RESOLUTIONS
import io.github.linuxkernel44.mixledger.data.GlassSettings
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/**
 * Liquid Glass needs AGSL runtime shaders, which exist on Android 13 (API 33) and newer. Older devices get the flat,
 * web-faithful design: every glass surface falls back to a solid panel with a hairline border.
 */
object GlassSupport {
    val available: Boolean get() = isRuntimeShaderSupported()
}

/** What a glass surface is, which decides how clear it is and how much shape/shadow it draws. */
enum class GlassRole {
    /** Floating chrome: top bar, tab bar, mini player. Wide, calm, readable. */
    Chrome,

    /** Small interactive controls: buttons, chips, toggle thumbs. The "droplet" setting applies to these. */
    Control,

    /** Big surfaces: sheets, dialogs, menus. */
    Surface,

    /** Cards and list groups that sit on the wallpaper: nearly clear, a light blur, a bright rim, no refraction. */
    Card,
}

/** Ambient glass state: the user's settings plus the backdrop that glass surfaces below this point should sample. */
@Immutable
class GlassEnv(val settings: GlassSettings, val backdrop: Backdrop?) {
    /** True when surfaces in this scope render real Liquid Glass; false means the flat fallback. */
    val active: Boolean get() = GlassSupport.available && settings.enabled && backdrop != null

    companion object {
        val Off = GlassEnv(GlassSettings(enabled = false), null)
    }
}

val LocalGlass = compositionLocalOf { GlassEnv.Off }

/** Root provider: publishes the settings and applies the render-resolution scale of the glass. */
@Composable
fun ProvideGlassSettings(settings: GlassSettings, content: @Composable () -> Unit) {
    val env = remember(settings) { GlassEnv(settings, null) }
    SideEffect { BackdropRendering.scale = GLASS_RESOLUTIONS[settings.resolution.coerceIn(0, GLASS_RESOLUTIONS.lastIndex)] }
    CompositionLocalProvider(LocalGlass provides env, content = content)
}

/** Tells every glass surface below to sample [backdrop]. Use one per container that holds glass over its own layer. */
@Composable
fun ProvideBackdrop(backdrop: Backdrop?, content: @Composable () -> Unit) {
    val settings = LocalGlass.current.settings
    val env = remember(settings, backdrop) { GlassEnv(settings, backdrop) }
    CompositionLocalProvider(LocalGlass provides env, content = content)
}

/**
 * Corner shape of a glass element. [basePercent] is the reference corner (percent of the shorter side, 50 = capsule);
 * the Roundness setting scales it and the Droplet setting pushes small elements further toward a capsule.
 */
fun GlassSettings.round(basePercent: Int, small: Boolean = false): RoundedCornerShape {
    val r = roundness
    var p = if (r <= 0.5f) basePercent * (r / 0.5f) else basePercent + (50 - basePercent) * ((r - 0.5f) / 0.5f)
    if (small) p += (50f - p) * droplet
    return RoundedCornerShape(percent = p.toInt().coerceIn(0, 50))
}

/** Corner shape for big containers sized in dp (cards, sheets): 0 -> nearly square, 0.5 -> [base], 1 -> twice [base]. */
fun GlassSettings.roundDp(base: Dp): RoundedCornerShape = RoundedCornerShape((base * 2f * roundness).coerceAtLeast(2.dp))

/** The glass shape a component should use, derived from the ambient settings. */
@Composable
fun glassCapsule(small: Boolean = true): RoundedCornerShape = LocalGlass.current.settings.round(50, small)

@Composable
fun glassPanel(base: Dp = 22.dp): RoundedCornerShape = LocalGlass.current.settings.roundDp(base)

/**
 * The core modifier of the app's look. With glass active it draws the backdrop through a blurred, refracting,
 * highlighted layer (Kyant0's AndroidLiquidGlass). Otherwise it draws the flat web-style panel, so layouts are identical.
 */
@Composable
fun Modifier.glass(
    shape: Shape,
    role: GlassRole = GlassRole.Control,
    tint: Color = Color.Unspecified,
    /** Rim light and drop shadow. Turn off for full-bleed sheets where they would trace the screen edge. */
    edges: Boolean = true,
    /** 0 = no blur at all (for lenses that magnify crisp content, like the tab selection), 1 = the user's setting. */
    blurScale: Float = 1f,
    /** Scales the lens (refraction height and strength). Small values keep magnified content, like tab icons, legible. */
    lensScale: Float = 1f,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier {
    val env = LocalGlass.current
    val c = MixTheme.colors
    if (!env.active) return flatFallback(shape, role, tint, edges, layerBlock)

    val s = env.settings
    val small = role == GlassRole.Control
    val d = if (small) s.droplet else 0f
    val q = s.quality
    val base = when (role) {
        GlassRole.Chrome -> 0.46f
        GlassRole.Control -> 0.30f
        GlassRole.Surface -> 0.62f
        GlassRole.Card -> 0.20f
    }
    val isCard = role == GlassRole.Card
    val alpha = (base + s.surfaceAlpha * (if (isCard) 0.5f else 0.6f)).coerceAtMost(0.92f) * (1f - 0.45f * d)
    val panel = Color.White
    return drawBackdrop(
        backdrop = env.backdrop!!,
        shape = { shape },
        effects = {
            // Quality ladder: Minimum = blur only; Low adds the colour boost and refraction; Current is the reference look;
            // High adds the depth effect and an inner shadow; Maximum adds chromatic dispersion and a softer blur.
            if (q >= 1) vibrancy()
            val blurK = (if (q >= 4) 1.25f else 1f) * (1f - 0.7f * d) * blurScale * (if (isCard) 0.5f else 1f)
            if (s.blur * blurK > 0f) blur((s.blur * blurK).dp.toPx())
            if (q >= 1 && !isCard) {
                // The lens ring is capped to a third of the shorter side, otherwise the ends of wide capsules smear.
                val maxH = minOf(size.width, size.height) * 0.30f
                val h = minOf((s.refractionHeight * (1f + 0.8f * d) * lensScale).dp.toPx(), maxH)
                val amount = minOf((s.refractionAmount * (1f + 0.5f * d) * lensScale).dp.toPx(), h * 1.9f)
                lens(
                    h, amount,
                    depthEffect = lensScale >= 1f && small && (q >= 3 || d > 0.5f) && size.width <= size.height * 1.6f,
                    chromaticAberration = s.dispersion || q >= 4,
                )
            }
        },
        highlight = if (edges && q >= 1) ({ if (d > 0f) Highlight(width = (0.5f + 1.5f * d).dp, alpha = 1f) else Highlight.Default }) else null,
        shadow = if (edges && q >= 2) ({
            val shade = if (small) 0.17f else 0.10f
            if (d > 0f) Shadow(radius = (24f + 10f * d).dp, color = Color.Black.copy(alpha = shade + 0.08f * d)) else Shadow(color = Color.Black.copy(alpha = shade))
        }) else null,
        innerShadow = if (small && (q >= 3 || d > 0f)) ({
            val radius = (10f + 8f * d).dp
            InnerShadow(radius = radius, offset = DpOffset(0.dp, radius), color = Color.Black.copy(alpha = 0.07f + 0.08f * d))
        }) else null,
        layerBlock = layerBlock,
        onDrawSurface = {
            drawRect(panel.copy(alpha = alpha))
            if (tint != Color.Unspecified) drawRect(tint)
        },
    )
}

@Composable
private fun Modifier.flatFallback(
    shape: Shape,
    role: GlassRole,
    tint: Color,
    edges: Boolean,
    layerBlock: (GraphicsLayerScope.() -> Unit)?,
): Modifier {
    val c = MixTheme.colors
    val fill = when (role) {
        GlassRole.Chrome, GlassRole.Surface -> c.panelSolid
        GlassRole.Control -> c.panel
        GlassRole.Card -> Color.White.copy(alpha = 0.62f)
    }
    var m: Modifier = this
    if (layerBlock != null) m = m.graphicsLayer(layerBlock)
    if (edges && role != GlassRole.Control) m = m.shadow(if (role == GlassRole.Chrome) 6.dp else 10.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
    m = m.background(fill, shape)
    if (tint != Color.Unspecified) m = m.background(tint, shape)
    return m.border(1.dp, if (role == GlassRole.Card) Color.White.copy(alpha = 0.85f) else c.line, shape)
}
