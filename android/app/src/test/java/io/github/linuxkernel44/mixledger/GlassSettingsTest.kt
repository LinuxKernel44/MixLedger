package io.github.linuxkernel44.mixledger

import io.github.linuxkernel44.mixledger.data.GLASS_QUALITY_DEFAULT
import io.github.linuxkernel44.mixledger.data.GLASS_RESOLUTIONS
import io.github.linuxkernel44.mixledger.data.GLASS_RESOLUTION_DEFAULT
import io.github.linuxkernel44.mixledger.data.GlassSettings
import io.github.linuxkernel44.mixledger.ui.glass.round
import io.github.linuxkernel44.mixledger.ui.glass.roundDp
import org.junit.Assert.assertEquals
import org.junit.Test

class GlassSettingsTest {
    @Test
    fun `default resolution step is 100 percent`() {
        assertEquals(1f, GLASS_RESOLUTIONS[GLASS_RESOLUTION_DEFAULT], 0f)
    }

    @Test
    fun `reset performance only touches the performance group`() {
        val changed = GlassSettings(blur = 9f, quality = 4, resolution = 5, refreshRate = 120f)
        val reset = changed.resetPerformance()
        assertEquals(GLASS_QUALITY_DEFAULT, reset.quality)
        assertEquals(GLASS_RESOLUTION_DEFAULT, reset.resolution)
        assertEquals(0f, reset.refreshRate, 0f)
        assertEquals(9f, reset.blur, 0f)
    }

    @Test
    fun `reset look keeps performance and the master switch`() {
        val changed = GlassSettings(enabled = false, blur = 9f, roundness = 1f, quality = 4)
        val reset = changed.resetLook()
        assertEquals(GlassSettings().blur, reset.blur, 0f)
        assertEquals(GlassSettings().roundness, reset.roundness, 0f)
        assertEquals(4, reset.quality)
        assertEquals(false, reset.enabled)
    }

    @Test
    fun `roundness maps to corner percent around the reference value`() {
        fun percent(r: Float, base: Int = 30, small: Boolean = false, droplet: Float = 0f): Float {
            val shape = GlassSettings(roundness = r, droplet = droplet).round(base, small)
            // CornerSize(percent) resolves against the shorter side; use a 100 px square to read it back.
            return shape.topStart.toPx(androidx.compose.ui.geometry.Size(100f, 100f), androidx.compose.ui.unit.Density(1f))
        }
        assertEquals(0f, percent(0f), 0.5f)
        assertEquals(30f, percent(0.5f), 0.5f)
        assertEquals(50f, percent(1f), 0.5f)
        // The droplet setting pushes small elements toward a capsule, and leaves big ones alone.
        assertEquals(40f, percent(0.5f, small = true, droplet = 0.5f), 0.5f)
        assertEquals(30f, percent(0.5f, small = false, droplet = 0.5f), 0.5f)
    }

    @Test
    fun `dp roundness never collapses to a square`() {
        val dims = androidx.compose.ui.unit.Density(1f)
        val tiny = GlassSettings(roundness = 0f).roundDp(androidx.compose.ui.unit.Dp(24f)).topStart.toPx(androidx.compose.ui.geometry.Size(500f, 500f), dims)
        val reference = GlassSettings(roundness = 0.5f).roundDp(androidx.compose.ui.unit.Dp(24f)).topStart.toPx(androidx.compose.ui.geometry.Size(500f, 500f), dims)
        assertEquals(2f, tiny, 0.01f)
        assertEquals(24f, reference, 0.01f)
    }
}
