package io.github.linuxkernel44.mixledger.ui.client

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.linuxkernel44.mixledger.data.client.DeliveryItemDto
import io.github.linuxkernel44.mixledger.data.client.DeliveryRepository
import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.GlassScaffold
import io.github.linuxkernel44.mixledger.ui.components.GlassTopBar
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.studio.FlushCard
import io.github.linuxkernel44.mixledger.ui.studio.ListRow
import io.github.linuxkernel44.mixledger.ui.studio.Loaded
import io.github.linuxkernel44.mixledger.ui.studio.LocalReloadTick
import io.github.linuxkernel44.mixledger.ui.studio.Muted
import io.github.linuxkernel44.mixledger.ui.studio.Page
import io.github.linuxkernel44.mixledger.ui.studio.ToastHost
import io.github.linuxkernel44.mixledger.ui.studio.rememberResource
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.dateLabel
import io.github.linuxkernel44.mixledger.ui.util.sizeLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A file name that is safe on every file system and still recognizable. */
fun safeFileName(title: String, fallback: String = "MixLedger file"): String {
    val cleaned = title.map { if (it in "\\/:*?\"<>|" || it.isISOControl()) ' ' else it }.joinToString("").replace(Regex("\\s+"), " ").trim { it == '.' || it.isWhitespace() }
    return cleaned.take(120).ifEmpty { fallback }
}

/** The extra, not-yet-granted storage permission that Android 9 and older need to write into Downloads. */
private fun needsStoragePermission(context: Context) =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

/** Hands one file to the system's download manager: it shows progress, survives the app closing and lands in Downloads. */
private fun enqueue(context: Context, url: String, title: String) {
    val request = DownloadManager.Request(Uri.parse(url))
        .setTitle(title)
        .setDescription("MixLedger delivery")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "MixLedger/" + safeFileName(title))
    (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
}

/** The final delivery: the approved mixes and files, each with a Download button. */
@Composable
fun DeliveryShell(host: String?, repo: DeliveryRepository, privacyUrl: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var toast by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<DeliveryItemDto?>(null) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(toast) { if (toast != null) { delay(3500); toast = null } }
    BackHandler { onClose() }

    fun download(item: DeliveryItemDto) {
        scope.launch {
            try {
                val target = repo.prepareDownload(item.id, item.title)
                enqueue(context, target.url, target.fileName)
                toast = "Downloading ${target.fileName}. Follow it in your notifications."
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                toast = if (e.kind == ApiErrorKind.Network) "Could not reach the server. Check your connection." else e.message
            } catch (e: Exception) {
                toast = "That download could not start."
            }
        }
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val item = pending
        pending = null
        if (granted && item != null) download(item) else if (item != null) toast = "Allow storage access to save files, or try again."
    }
    val onDownload: (DeliveryItemDto) -> Unit = { item ->
        if (needsStoragePermission(context)) { pending = item; askPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) } else download(item)
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalReloadTick provides tick) {
        GlassScaffold(
            topBar = { GlassTopBar(title = "Delivery", subtitle = if (repo.isDemo) "Demo mode" else host, onBack = onClose) },
            overlay = { ToastHost(toast) },
        ) { pad ->
            val info = rememberResource(repo) { repo.info() }
            Page(pad) {
                Loaded(info) { d ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Eyebrow(d.project, Modifier.padding(bottom = 6.dp))
                        MxText("Hi ${d.label},", style = MixTheme.type.display)
                        MxText("your files are ready.", style = MixTheme.type.display.copy(fontStyle = FontStyle.Italic), color = MixTheme.colors.primary)
                    }
                    MxText(
                        d.message.ifBlank { "Everything below is final. Download what you need and keep a copy somewhere safe." },
                        color = MixTheme.colors.body,
                    )
                    FlushCard {
                        d.items.forEachIndexed { i, item ->
                            ListRow(
                                item.title, first = i == 0,
                                sub = listOf(if (item.approvedMix) "Approved mix" else "Extra file", sizeLabel(item.size)).filter { it.isNotEmpty() }.joinToString(" · "),
                                trailing = { MxButton("Download", { onDownload(item) }, small = true, icon = MxIcons.Download) },
                            )
                        }
                    }
                    Muted(
                        (d.expiresAt?.let { "This link works until ${dateLabel(it)}." } ?: "This link has no expiry date.") +
                            " Each download opens a fresh private link, so you can come back any time before then.",
                    )
                    MxCard {
                        Muted("No tracking, no ads. We only count how many files were downloaded.")
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (privacyUrl != null) MxButton("Privacy notice", { uriHandler.openUri(privacyUrl) }, style = MxButtonStyle.Ghost, small = true)
                            MxButton("Close this link", onClose, style = MxButtonStyle.Ghost, small = true)
                        }
                    }
                }
            }
        }
    }
}

/** What a client sees when the link was turned off or has expired. */
@Composable
fun LinkEndedScreen(message: String, onBack: () -> Unit) {
    GlassScaffold { _ ->
        Page(WindowInsets.safeDrawing.asPaddingValues()) {
            Eyebrow("Private link")
            MxText("This link", style = MixTheme.type.display)
            MxText("is not valid.", style = MixTheme.type.display.copy(fontStyle = FontStyle.Italic), color = MixTheme.colors.primary)
            MxText(message, color = MixTheme.colors.body)
            MxButton("Back", onBack, fullWidth = true)
        }
    }
}
