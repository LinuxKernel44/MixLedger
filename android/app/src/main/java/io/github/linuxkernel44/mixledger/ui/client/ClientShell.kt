package io.github.linuxkernel44.mixledger.ui.client

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.client.ClientRepository
import io.github.linuxkernel44.mixledger.data.client.ClientSongDetail
import io.github.linuxkernel44.mixledger.data.client.ClientVersion
import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.playback.MixEngine
import io.github.linuxkernel44.mixledger.playback.TrackInfo
import io.github.linuxkernel44.mixledger.ui.components.GlassDialog
import io.github.linuxkernel44.mixledger.ui.components.GlassScaffold
import io.github.linuxkernel44.mixledger.ui.components.GlassTopBar
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.player.AskForNotifications
import io.github.linuxkernel44.mixledger.ui.player.FullPlayer
import io.github.linuxkernel44.mixledger.ui.player.MiniPlayer
import io.github.linuxkernel44.mixledger.ui.studio.Confirm
import io.github.linuxkernel44.mixledger.ui.studio.LocalReloadTick
import io.github.linuxkernel44.mixledger.ui.studio.Muted
import io.github.linuxkernel44.mixledger.ui.studio.ToastHost
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Shared services for the client screens (the counterpart of the studio's environment, with far fewer powers). */
@Stable
class ClientEnv(
    val repo: ClientRepository,
    val engine: MixEngine,
    private val scope: CoroutineScope,
    val openSong: (Long) -> Unit,
    val toast: (String) -> Unit,
    val confirm: (Confirm) -> Unit,
    val openPlayer: () -> Unit,
    val refresh: () -> Unit,
) {
    /** Loads the song into the shared player and opens it, optionally with a comparison already set (a source key like `r12`). */
    fun play(songId: Long, songName: String, versionId: Long, compareWith: String?) {
        engine.open(TrackInfo(songId, songName, repo.project, repo.playback), versionId, autoplay = compareWith == null, compareWith = compareWith)
        openPlayer()
    }

    /** Asks first (it is recorded and the engineer is told), then sends the decision on the latest version. */
    fun decide(song: ClientSongDetail, version: ClientVersion, approve: Boolean, note: String, done: () -> Unit) {
        confirm(
            Confirm(
                if (approve) "Approve this mix?" else "Send this mix back?",
                if (approve) "Your engineer will be told that ${song.name} (${version.title}) is right." else "Your engineer will be told that ${song.name} (${version.title}) needs changes.",
                if (approve) "Approve" else "Request changes", destructive = false,
            ) {
                scope.launch {
                    try {
                        repo.decide(song.id, version.id, approve, note)
                        toast(if (approve) "Thank you! The mix is approved." else "Thanks, your request was sent.")
                        done()
                        refresh()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiException) {
                        if (e.kind != ApiErrorKind.Unauthorized) toast(e.message)
                    } catch (e: Exception) {
                        toast("Could not save your decision.")
                    }
                }
            },
        )
    }
}

/** The client's frame: project page, song pages and the shared player. */
@Composable
fun ClientShell(
    host: String?,
    repo: ClientRepository,
    engine: MixEngine,
    privacyUrl: String?,
    onClose: () -> Unit,
    onForget: ((String?) -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val name by repo.name.collectAsState()
    var songId by rememberSaveable { mutableStateOf<Long?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    val playerState by engine.state.collectAsState()

    LaunchedEffect(toast) { if (toast != null) { delay(3200); toast = null } }
    LaunchedEffect(playerState.hasTrack) { if (!playerState.hasTrack) playerOpen = false }
    AskForNotifications(playerState.hasTrack)
    BackHandler(enabled = songId != null && !playerOpen) { songId = null }

    val env = remember(repo, engine) {
        ClientEnv(repo, engine, scope, openSong = { songId = it }, toast = { toast = it }, confirm = { confirm = it }, openPlayer = { playerOpen = true }, refresh = { tick++ })
    }

    CompositionLocalProvider(LocalReloadTick provides tick) {
        Box(Modifier.fillMaxSize()) {
            GlassScaffold(
                topBar = {
                    GlassTopBar(
                        title = if (songId != null) "Song" else repo.project,
                        subtitle = if (repo.isDemo) "Demo mode: client view" else host,
                        onBack = if (songId != null) ({ songId = null }) else onClose,
                    )
                },
                bottomBar = { MiniPlayer(engine, onOpen = { playerOpen = true }) },
                overlay = {
                    ToastHost(toast)
                    val c = confirm
                    GlassDialog(
                        visible = c != null, onDismiss = { confirm = null },
                        title = c?.title.orEmpty(), message = c?.message, confirmText = c?.confirmText ?: "OK",
                        destructive = c?.destructive ?: false,
                        onConfirm = { c?.onConfirm?.invoke(); confirm = null },
                    )
                },
            ) { pad ->
                val id = songId
                when {
                    name == null -> {
                        var busy by remember { mutableStateOf(false) }
                        var error by remember { mutableStateOf<String?>(null) }
                        WelcomeContent(
                            pad, repo.project, busy, error,
                            onSubmit = { n ->
                                busy = true; error = null
                                scope.launch {
                                    try { repo.identify(n) } catch (e: CancellationException) { throw e } catch (e: ApiException) { error = e.message } catch (e: Exception) { error = "Could not save your name." }
                                    busy = false
                                }
                            },
                            onPrivacy = { privacyUrl?.let(uriHandler::openUri) },
                        )
                    }
                    id != null -> ClientSongScreen(pad, env, id)
                    else -> ClientHome(pad, env) {
                        ClientFooter(
                            privacyUrl = privacyUrl,
                            onPrivacy = { privacyUrl?.let(uriHandler::openUri) },
                            onForget = {
                                confirm = Confirm(
                                    "Delete your data?",
                                    "Your name, comments and approvals are deleted now. This cannot be undone and ends your access on this device.",
                                    "Delete my data",
                                ) { onForget { problem -> if (problem != null) toast = problem } }
                            },
                            onClose = onClose,
                        )
                    }
                }
            }
            AnimatedVisibility(playerOpen && playerState.hasTrack, Modifier.fillMaxSize(), enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                BackHandler { playerOpen = false }
                FullPlayer(engine, onClose = { playerOpen = false })
            }
        }
    }
}

@Composable
private fun ClientFooter(privacyUrl: String?, onPrivacy: () -> Unit, onForget: () -> Unit, onClose: () -> Unit) {
    MxCard {
        Muted("No tracking, no ads. One cookie keeps you signed in to this link.")
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (privacyUrl != null) MxButton("Privacy notice", onPrivacy, style = MxButtonStyle.Ghost, small = true)
            MxButton("Delete my data", onForget, style = MxButtonStyle.Ghost, small = true, icon = MxIcons.Trash)
            MxButton("Close this link", onClose, style = MxButtonStyle.Ghost, small = true)
        }
    }
}
