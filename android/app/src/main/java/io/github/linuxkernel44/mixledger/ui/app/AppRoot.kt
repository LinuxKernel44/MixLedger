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
import io.github.linuxkernel44.mixledger.ui.client.ClientShell
import io.github.linuxkernel44.mixledger.ui.client.DeliveryShell
import io.github.linuxkernel44.mixledger.ui.client.LinkEndedScreen
import io.github.linuxkernel44.mixledger.ui.gallery.DesignGallery
import io.github.linuxkernel44.mixledger.ui.onboarding.LoginScreen
import io.github.linuxkernel44.mixledger.ui.onboarding.SetupScreen
import io.github.linuxkernel44.mixledger.ui.settings.GlassSettingsScreen
import io.github.linuxkernel44.mixledger.ui.studio.StudioActions
import io.github.linuxkernel44.mixledger.ui.studio.StudioShell
import io.github.linuxkernel44.mixledger.ui.studio.ToastHost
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
    val linkForm by vm.linkForm.collectAsState()
    val links by vm.links.collectAsState()
    val message by vm.message.collectAsState()
    androidx.compose.runtime.LaunchedEffect(message) {
        if (message != null) { kotlinx.coroutines.delay(4000); vm.messageShown() }
    }
    var overlay by rememberSaveable { mutableStateOf(Overlay.None) }

    // The privacy notice is a web page on the engineer's server (nothing to open in the demo).
    fun privacyUrl(host: String?, demo: Boolean): String? = if (demo || host == null) null else vm.privacyUrlFor(host)

    val offline by vm.offline.collectAsState()
    androidx.compose.runtime.CompositionLocalProvider(io.github.linuxkernel44.mixledger.ui.studio.LocalOffline provides offline) {
    Box(Modifier.fillMaxSize()) {
        when (val s = screen) {
            Screen.Loading -> Box(Modifier.fillMaxSize().background(MixTheme.colors.bg))
            Screen.Setup -> SetupScreen(
                form, onSubmit = vm::submitServer, onDemo = vm::startDemo, onEdit = vm::clearError,
                linkForm = linkForm, links = links, onOpenLink = vm::openLink, onOpenSaved = vm::openSavedLink,
                onForgetSaved = vm::removeLink, onLinkEdit = vm::clearLinkError,
            )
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
                    onPreviewClient = vm::previewClient,
                    onPreviewDelivery = vm::previewDelivery,
                    settings = vm.uiSettings,
                    onClearSaved = vm::clearSavedAnswers,
                ),
            )
            is Screen.Client -> ClientShell(
                host = s.host, repo = checkNotNull(vm.client), engine = vm.engine,
                privacyUrl = privacyUrl(s.host, s.demo), onClose = vm::closeLink, onForget = vm::forgetClientData,
            )
            is Screen.Delivery -> DeliveryShell(
                host = s.host, repo = checkNotNull(vm.delivery), privacyUrl = privacyUrl(s.host, s.demo), onClose = vm::closeLink,
            )
            is Screen.LinkEnded -> LinkEndedScreen(s.message, onBack = vm::closeLink)
        }
        ToastHost(message)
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
}
