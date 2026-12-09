package io.github.linuxkernel44.mixledger.ui.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.linuxkernel44.mixledger.data.GlassSettings
import io.github.linuxkernel44.mixledger.ui.gallery.DesignGallery
import io.github.linuxkernel44.mixledger.ui.onboarding.LoginScreen
import io.github.linuxkernel44.mixledger.ui.onboarding.SetupScreen
import io.github.linuxkernel44.mixledger.ui.settings.GlassSettingsScreen
import io.github.linuxkernel44.mixledger.ui.studio.StudioActions
import io.github.linuxkernel44.mixledger.ui.studio.StudioShell
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.theme.ThemeMode

private enum class Overlay { None, GlassSettings, Gallery }

/** Chooses the screen from the sign-in state. */
@Composable
fun AppRoot(
    vm: AppViewModel,
    glass: GlassSettings,
    onGlassChange: ((GlassSettings) -> GlassSettings) -> Unit,
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
) {
    val screen by vm.screen.collectAsState()
    val form by vm.form.collectAsState()
    var overlay by rememberSaveable { mutableStateOf(Overlay.None) }

    Box(Modifier.fillMaxSize()) {
        when (val s = screen) {
            Screen.Loading -> Box(Modifier.fillMaxSize().background(MixTheme.colors.bg))
            Screen.Setup -> SetupScreen(form, onSubmit = vm::submitServer, onDemo = vm::startDemo, onEdit = vm::clearError)
            is Screen.Login -> LoginScreen(s.host, form, onSubmit = vm::login, onChangeServer = vm::changeServer, onEdit = vm::clearError)
            is Screen.Studio -> StudioShell(
                username = s.username,
                host = s.host,
                demo = s.demo,
                repo = checkNotNull(vm.studio),
                engine = vm.engine,
                themeMode = themeMode,
                actions = StudioActions(
                    onLogout = vm::logout,
                    onChangeServer = vm::changeServer,
                    onThemeMode = onThemeMode,
                    onOpenGlassSettings = { overlay = Overlay.GlassSettings },
                    onOpenGallery = { overlay = Overlay.Gallery },
                ),
            )
        }
        when (overlay) {
            Overlay.None -> Unit
            Overlay.GlassSettings -> {
                BackHandler { overlay = Overlay.None }
                Box(Modifier.fillMaxSize()) { GlassSettingsScreen(glass, onGlassChange, onBack = { overlay = Overlay.None }) }
            }
            Overlay.Gallery -> {
                BackHandler { overlay = Overlay.None }
                Box(Modifier.fillMaxSize()) {
                    DesignGallery(themeMode, onThemeMode, onOpenGlassSettings = { overlay = Overlay.GlassSettings })
                }
            }
        }
    }
}
