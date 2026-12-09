package io.github.linuxkernel44.mixledger

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.linuxkernel44.mixledger.data.applyRefreshRate
import io.github.linuxkernel44.mixledger.ui.app.AppRoot
import io.github.linuxkernel44.mixledger.ui.app.AppViewModel
import io.github.linuxkernel44.mixledger.ui.glass.ProvideGlassSettings
import io.github.linuxkernel44.mixledger.ui.theme.LocalMixColors
import io.github.linuxkernel44.mixledger.ui.theme.MixLedgerTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    /** A tapped https link to a project or a delivery (the manifest only lets matching links through). */
    private fun handleLink(intent: android.content.Intent?) {
        if (intent?.action != android.content.Intent.ACTION_VIEW) return
        intent.data?.let { vm.openLinkFromSystem(it.toString()) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as MixLedgerApp).container
        val glassStore = container.glassSettings
        val ui = container.uiSettings

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                glassStore.state.map { it.refreshRate }.distinctUntilChanged().collect { applyRefreshRate(it) }
            }
        }

        if (savedInstanceState == null) handleLink(intent)

        setContent {
            val glass by glassStore.state.collectAsStateWithLifecycle()
            val themeMode by ui.theme.collectAsStateWithLifecycle()
            MixLedgerTheme(themeMode) {
                val dark = LocalMixColors.current.isDark
                LaunchedEffect(dark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                ProvideGlassSettings(glass) {
                    AppRoot(
                        vm = vm,
                        glass = glass,
                        onGlassChange = { f -> glassStore.update { f(this) } },
                        themeMode = themeMode,
                        onThemeMode = ui::setTheme,
                    )
                }
            }
        }
    }
}
