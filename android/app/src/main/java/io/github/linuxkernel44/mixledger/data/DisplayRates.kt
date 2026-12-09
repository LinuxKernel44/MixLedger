package io.github.linuxkernel44.mixledger.data

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import kotlin.math.abs

/** Display modes at the current resolution (changing resolution would be a bigger surprise than changing the rate). */
private fun Context.displayModes(): List<Display.Mode> {
    val d = getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return emptyList()
    val cur = d.mode
    return d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
}

/** Distinct refresh rates (Hz) the screen supports, ascending. */
fun Context.supportedRefreshRates(): List<Int> = displayModes().map { Math.round(it.refreshRate) }.distinct().sorted()

/** 0 = automatic (the system picks), -1 = highest available, otherwise the closest mode to that rate. */
fun Activity.applyRefreshRate(rate: Float) {
    val modes = displayModes()
    val id = when {
        rate == 0f || modes.isEmpty() -> 0
        rate < 0f -> modes.maxByOrNull { it.refreshRate }?.modeId ?: 0
        else -> modes.minByOrNull { abs(it.refreshRate - rate) }?.modeId ?: 0
    }
    window.attributes = window.attributes.also { it.preferredDisplayModeId = id }
}
