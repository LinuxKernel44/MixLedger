package io.github.linuxkernel44.mixledger.data

import android.content.Context
import io.github.linuxkernel44.mixledger.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Non-sensitive interface preferences (theme). */
class UiSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val _theme = MutableStateFlow(read())
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()

    fun setTheme(mode: ThemeMode) {
        _theme.value = mode
        prefs.edit().putString("theme", mode.name).apply()
    }

    /** Whether the studio is checked in the background for new client activity. */
    private val _notify = MutableStateFlow(prefs.getBoolean("notify", true))
    val notify: StateFlow<Boolean> = _notify.asStateFlow()
    fun setNotify(on: Boolean) { _notify.value = on; prefs.edit().putBoolean("notify", on).apply() }

    /** How often, in minutes (Android never runs background work more often than every 15). */
    private val _notifyEvery = MutableStateFlow(prefs.getInt("notify_every", 30).coerceAtLeast(15))
    val notifyEvery: StateFlow<Int> = _notifyEvery.asStateFlow()
    fun setNotifyEvery(minutes: Int) { _notifyEvery.value = minutes.coerceAtLeast(15); prefs.edit().putInt("notify_every", minutes.coerceAtLeast(15)).apply() }

    /** Size limit of the offline audio cache, in MB. It applies the next time the app starts. */
    private val _cacheMb = MutableStateFlow(prefs.getInt("cache_mb", 768))
    val cacheMb: StateFlow<Int> = _cacheMb.asStateFlow()
    fun setCacheMb(mb: Int) { _cacheMb.value = mb; prefs.edit().putInt("cache_mb", mb).apply() }

    private fun read(): ThemeMode = runCatching { ThemeMode.valueOf(prefs.getString("theme", null) ?: "") }.getOrDefault(ThemeMode.System)
}
