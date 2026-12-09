package io.github.linuxkernel44.mixledger.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Render-resolution steps of the glass (the "Effects resolution" setting). */
val GLASS_RESOLUTIONS = floatArrayOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f)

/** Index of 100 % in [GLASS_RESOLUTIONS]. */
const val GLASS_RESOLUTION_DEFAULT = 3

/** Quality ladder: 0 Minimum, 1 Low, 2 Current, 3 High, 4 Maximum. */
const val GLASS_QUALITY_DEFAULT = 2

/**
 * User-tunable Liquid Glass parameters. They mirror the OpenLiquidLauncher settings so the two apps feel the same.
 * Defaults are the "Reset" values.
 */
data class GlassSettings(
    /** Master switch. Ignored (always off) on devices that cannot run the shaders. */
    val enabled: Boolean = true,
    val blur: Float = 4f,
    val refractionHeight: Float = 14f,
    val refractionAmount: Float = 24f,
    val surfaceAlpha: Float = 0.12f,
    val dispersion: Boolean = false,
    /** 0..1 corner roundness of every glass element; 0.5 = the reference look, 0 = nearly square, 1 = capsule. */
    val roundness: Float = 0.5f,
    /** 0..1: how much small controls look like a clear drop of water. 0 = reference look. */
    val droplet: Float = 0.35f,
    /** 0 Minimum . 1 Low . 2 Current . 3 High . 4 Maximum. */
    val quality: Int = GLASS_QUALITY_DEFAULT,
    /** Index into [GLASS_RESOLUTIONS]. */
    val resolution: Int = GLASS_RESOLUTION_DEFAULT,
    /** 0 = automatic (the system decides), -1 = highest available, otherwise a fixed rate in Hz. */
    val refreshRate: Float = 0f,
) {
    /** Copy of these settings with only the performance group reset. */
    fun resetPerformance() = copy(quality = GLASS_QUALITY_DEFAULT, resolution = GLASS_RESOLUTION_DEFAULT, refreshRate = 0f)

    /** Copy with only the look group reset (blur, refraction, roundness...). */
    fun resetLook(): GlassSettings {
        val d = GlassSettings()
        return copy(
            blur = d.blur, refractionHeight = d.refractionHeight, refractionAmount = d.refractionAmount,
            surfaceAlpha = d.surfaceAlpha, dispersion = d.dispersion, roundness = d.roundness, droplet = d.droplet,
        )
    }
}

/** SharedPreferences-backed store exposed as a [StateFlow] so Compose and the activity can both observe it. */
class GlassSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("glass", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<GlassSettings> = _state.asStateFlow()
    val current: GlassSettings get() = _state.value

    fun update(block: GlassSettings.() -> GlassSettings) {
        val next = _state.value.block()
        _state.value = next
        write(next)
    }

    private fun read(): GlassSettings {
        val d = GlassSettings()
        return GlassSettings(
            enabled = prefs.getBoolean("enabled", d.enabled),
            blur = prefs.getFloat("blur", d.blur),
            refractionHeight = prefs.getFloat("refractionHeight", d.refractionHeight),
            refractionAmount = prefs.getFloat("refractionAmount", d.refractionAmount),
            surfaceAlpha = prefs.getFloat("surfaceAlpha", d.surfaceAlpha),
            dispersion = prefs.getBoolean("dispersion", d.dispersion),
            roundness = prefs.getFloat("roundness", d.roundness).coerceIn(0f, 1f),
            droplet = prefs.getFloat("droplet", d.droplet).coerceIn(0f, 1f),
            quality = prefs.getInt("quality", d.quality).coerceIn(0, 4),
            resolution = prefs.getInt("resolution", d.resolution).coerceIn(0, GLASS_RESOLUTIONS.lastIndex),
            refreshRate = prefs.getFloat("refreshRate", d.refreshRate),
        )
    }

    private fun write(s: GlassSettings) {
        prefs.edit()
            .putBoolean("enabled", s.enabled)
            .putFloat("blur", s.blur)
            .putFloat("refractionHeight", s.refractionHeight)
            .putFloat("refractionAmount", s.refractionAmount)
            .putFloat("surfaceAlpha", s.surfaceAlpha)
            .putBoolean("dispersion", s.dispersion)
            .putFloat("roundness", s.roundness)
            .putFloat("droplet", s.droplet)
            .putInt("quality", s.quality)
            .putInt("resolution", s.resolution)
            .putFloat("refreshRate", s.refreshRate)
            .apply()
    }
}
