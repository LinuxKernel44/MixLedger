package io.github.linuxkernel44.mixledger

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.linuxkernel44.mixledger.data.applyRefreshRate
import io.github.linuxkernel44.mixledger.ui.gallery.DesignGallery
import io.github.linuxkernel44.mixledger.ui.glass.ProvideGlassSettings
import io.github.linuxkernel44.mixledger.ui.settings.GlassSettingsScreen
import io.github.linuxkernel44.mixledger.ui.theme.LocalMixColors
import io.github.linuxkernel44.mixledger.ui.theme.MixLedgerTheme
import io.github.linuxkernel44.mixledger.ui.theme.ThemeMode
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = (application as MixLedgerApp).glassSettings

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                store.state.map { it.refreshRate }.distinctUntilChanged().collect { applyRefreshRate(it) }
            }
        }

        setContent {
            val glass by store.state.collectAsStateWithLifecycle()
            var themeMode by rememberSaveable { mutableStateOf(ThemeMode.System) }
            var showGlassSettings by rememberSaveable { mutableStateOf(false) }
            MixLedgerTheme(themeMode) {
                val dark = LocalMixColors.current.isDark
                LaunchedEffect(dark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                ProvideGlassSettings(glass) {
                    if (showGlassSettings) {
                        androidx.activity.compose.BackHandler { showGlassSettings = false }
                        GlassSettingsScreen(glass, onChange = { f -> store.update { f(this) } }, onBack = { showGlassSettings = false })
                    } else {
                        DesignGallery(themeMode, { themeMode = it }, onOpenGlassSettings = { showGlassSettings = true })
                    }
                }
            }
        }
    }
}
