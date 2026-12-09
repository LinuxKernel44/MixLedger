package io.github.linuxkernel44.mixledger.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.mixledger.data.GLASS_QUALITY_DEFAULT
import io.github.linuxkernel44.mixledger.data.GLASS_RESOLUTIONS
import io.github.linuxkernel44.mixledger.data.GLASS_RESOLUTION_DEFAULT
import io.github.linuxkernel44.mixledger.data.GlassSettings
import io.github.linuxkernel44.mixledger.data.supportedRefreshRates
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.GlassScaffold
import io.github.linuxkernel44.mixledger.ui.components.GlassTopBar
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxIconButton
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxSlider
import io.github.linuxkernel44.mixledger.ui.components.MxStepSlider
import io.github.linuxkernel44.mixledger.ui.components.MxSwitch
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.glass.GlassSupport
import io.github.linuxkernel44.mixledger.ui.glass.GlassRole
import io.github.linuxkernel44.mixledger.ui.glass.ProvideBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.glass
import io.github.linuxkernel44.mixledger.ui.glass.glassCapsule
import io.github.linuxkernel44.mixledger.ui.glass.glassPanel
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

private val QualityLabels = listOf("Minimum", "Low", "Current", "High", "Maximum")

/**
 * Liquid Glass preferences. Mirrors the OpenLiquidLauncher screen: Performance (quality, resolution, refresh rate)
 * and Liquid glass (look), applied live. A preview card on top shows the effect on a colorful scene.
 */
@Composable
fun GlassSettingsScreen(
    settings: GlassSettings,
    onChange: (GlassSettings.() -> GlassSettings) -> Unit,
    onBack: () -> Unit,
) {
    val supported = GlassSupport.available
    val active = supported && settings.enabled
    val context = LocalContext.current
    val rates = remember { context.supportedRefreshRates() }

    GlassScaffold(
        topBar = { GlassTopBar("Liquid Glass", onBack = onBack, subtitle = if (active) "On" else if (supported) "Off" else "Not supported on this device") },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(top = pad.calculateTopPadding() + 8.dp, bottom = pad.calculateBottomPadding() + 40.dp)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            GlassPreview()

            MxCard {
                SwitchRow(
                    label = "Liquid Glass",
                    checked = settings.enabled && supported,
                    enabled = supported,
                    onChange = { v -> onChange { copy(enabled = v) } },
                )
                Hint(
                    if (supported) "Refracting glass for the tab bar, player, buttons, sheets and dialogs. Turn it off for the flat design, which also saves battery."
                    else "Liquid Glass needs Android 13 or newer. This device uses the flat design, which looks like the MixLedger web app.",
                )
            }

            if (active) {
                MxCard {
                    Eyebrow("Performance")
                    Hint("Lower these if the app feels less smooth; raise them for the richest glass. Applied live. Double-tap any slider to reset it.")
                    RowLabel("Effects quality", QualityLabels[settings.quality] + if (settings.quality == GLASS_QUALITY_DEFAULT) " (default)" else "")
                    MxStepSlider(settings.quality, QualityLabels.size, { v -> onChange { copy(quality = v) } }, defaultIndex = GLASS_QUALITY_DEFAULT, description = "Effects quality")
                    val resolutionLabel = "${(GLASS_RESOLUTIONS[settings.resolution] * 100).toInt()}%" + if (settings.resolution == GLASS_RESOLUTION_DEFAULT) " (default)" else ""
                    RowLabel("Effects resolution", resolutionLabel)
                    MxStepSlider(settings.resolution, GLASS_RESOLUTIONS.size, { v -> onChange { copy(resolution = v) } }, defaultIndex = GLASS_RESOLUTION_DEFAULT, description = "Effects resolution")
                    MxText("Refresh rate", style = MixTheme.type.label, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MxChip("Auto", settings.refreshRate == 0f, { onChange { copy(refreshRate = 0f) } })
                        if (rates.size > 1) MxChip("Max", settings.refreshRate == -1f, { onChange { copy(refreshRate = -1f) } })
                        rates.forEach { hz -> MxChip("$hz", settings.refreshRate == hz.toFloat(), { onChange { copy(refreshRate = hz.toFloat()) } }) }
                    }
                    Hint("Auto lets the system decide. A fixed value asks for it; some phones may still override it.")
                    MxButton("Reset performance", { onChange { resetPerformance() } }, style = MxButtonStyle.Ghost, fullWidth = true)
                }

                MxCard {
                    Eyebrow("Look")
                    SliderRow("Roundness", settings.roundness * 100f, 0f..100f, "%.0f", GlassSettings().roundness * 100f) { v -> onChange { copy(roundness = v / 100f) } }
                    Hint("Corner roundness of the bars, cards and sheets. 50 = the reference look.")
                    SliderRow("Droplet look", settings.droplet * 100f, 0f..100f, "%.0f", GlassSettings().droplet * 100f) { v -> onChange { copy(droplet = v / 100f) } }
                    Hint("Makes buttons, chips and toggles clearer, rounder and more refractive, like a drop of water. 0 = the reference look.")
                    SliderRow("Blur", settings.blur, 0f..30f, "%.1f", GlassSettings().blur) { v -> onChange { copy(blur = v) } }
                    SliderRow("Refraction height", settings.refractionHeight, 0f..40f, "%.0f", GlassSettings().refractionHeight) { v -> onChange { copy(refractionHeight = v) } }
                    SliderRow("Refraction strength", settings.refractionAmount, 0f..60f, "%.0f", GlassSettings().refractionAmount) { v -> onChange { copy(refractionAmount = v) } }
                    SliderRow("Surface opacity", settings.surfaceAlpha, 0f..0.6f, "%.2f", GlassSettings().surfaceAlpha) { v -> onChange { copy(surfaceAlpha = v) } }
                    SwitchRow("Chromatic dispersion", settings.dispersion, true) { v -> onChange { copy(dispersion = v) } }
                    MxButton("Reset glass", { onChange { resetLook() } }, style = MxButtonStyle.Ghost, fullWidth = true)
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) = MxText(text, style = MixTheme.type.meta, color = MixTheme.colors.muted)

@Composable
private fun RowLabel(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        MxText(label, Modifier.weight(1f), MixTheme.type.label)
        MxText(value, style = MixTheme.type.mono, color = MixTheme.colors.muted)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, format: String, default: Float, onChange: (Float) -> Unit) {
    Column(Modifier.padding(top = 4.dp)) {
        RowLabel(label, format.format(value))
        MxSlider(value, onChange, range, default = default, description = label)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        MxText(label, Modifier.weight(1f), MixTheme.type.bodyStrong)
        MxSwitch(checked, onChange, enabled = enabled)
    }
}

/** A colorful scene with real glass elements on it, so every slider above visibly changes something. */
@Composable
private fun GlassPreview() {
    val c = MixTheme.colors
    val backdrop = rememberLayerBackdrop()
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxWidth().height(210.dp).clip(shape)) {
        Canvas(Modifier.matchParentSize().layerBackdrop(backdrop)) {
            drawRect(Brush.linearGradient(listOf(Color(0xFFB5340F), Color(0xFF6E1F3C), Color(0xFF1E2A4A)), Offset.Zero, Offset(size.width, size.height)))
            drawCircle(Color(0xFFF0A63B).copy(alpha = 0.85f), radius = size.height * 0.34f, center = Offset(size.width * 0.82f, size.height * 0.28f))
            drawCircle(Color(0xFF3FA37A).copy(alpha = 0.75f), radius = size.height * 0.26f, center = Offset(size.width * 0.16f, size.height * 0.72f))
            // A waveform, so the lens has fine detail to bend.
            val bars = 46
            val gap = size.width / bars
            for (i in 0 until bars) {
                val h = size.height * (0.12f + 0.34f * kotlin.math.abs(kotlin.math.sin(i * 0.55f)) * (0.55f + 0.45f * kotlin.math.cos(i * 0.21f)))
                drawRoundRect(Color.White.copy(alpha = 0.9f), Offset(i * gap + gap * 0.22f, size.height * 0.5f - h / 2), Size(gap * 0.56f, h), CornerRadius(gap * 0.28f))
            }
        }
        ProvideBackdrop(backdrop) {
            Row(Modifier.align(Alignment.TopStart).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                MxIconButton(MxIcons.Play, "Play", {}, tint = c.ink)
                MxButton("Approve", {}, small = true)
                MxChip("A/B", true, {})
            }
            Row(
                Modifier.align(Alignment.BottomCenter).padding(14.dp).fillMaxWidth().glass(glassCapsule(small = false), GlassRole.Chrome).padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MxText("Night Drive EP", style = MixTheme.type.name.copy(fontSize = 19.sp), maxLines = 1)
                MxSwitch(true, {})
            }
        }
    }
}
