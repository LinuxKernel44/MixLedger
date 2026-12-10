package io.github.linuxkernel44.mixledger.ui.studio

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.linuxkernel44.mixledger.BuildConfig
import io.github.linuxkernel44.mixledger.data.UiSettingsStore
import io.github.linuxkernel44.mixledger.notify.StudioAlerts
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxSwitch
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/** Splits the checklist editor's text into items: one per line, trimmed, blanks dropped, 30 at most (what the server accepts). */
fun parseChecklist(text: String): List<String> = text.lines().map { it.trim().take(120) }.filter { it.isNotEmpty() }.take(30)

fun formatBytes(bytes: Long): String = when {
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> "%.0f MB".format(bytes / 1048576.0)
    else -> "%.1f GB".format(bytes / 1073741824.0)
}

/** App settings that are not about looks: alerts, offline storage, the privacy contact, the checklist, links. */
@Composable
fun StudioSettingsScreen(pad: PaddingValues, ui: UiSettingsStore, demo: Boolean, serverHost: String?, onClearSaved: () -> Unit) {
    val env = LocalStudio.current
    val context = LocalContext.current
    val c = MixTheme.colors
    val notify by ui.notify.collectAsState()
    val every by ui.notifyEvery.collectAsState()
    val cacheMb by ui.cacheMb.collectAsState()
    var cacheSize by remember { mutableStateOf(env.engine.cacheSizeBytes()) }

    fun apply(on: Boolean, minutes: Int) = StudioAlerts.schedule(context, on, minutes)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) env.toast("Alerts are on, but Android is blocking notifications for this app.")
    }

    Page(pad) {
        Section("Settings") { MxText("Settings", style = MixTheme.type.display) }

        MxCard {
            Eyebrow("Alerts")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                MxText("Notify me about client activity", Modifier.weight(1f), style = MixTheme.type.bodyStrong)
                MxSwitch(notify, { on ->
                    ui.setNotify(on); apply(on, every)
                    if (on && Build.VERSION.SDK_INT >= 33 && !StudioAlerts.canPost(context)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                })
            }
            Muted("Comments, decisions, downloads and file changes. The app checks in the background, so it can take a little longer than the interval below. No Google services are involved.")
            if (notify) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(15, 30, 60, 180).forEach { m ->
                        MxChip(if (m < 60) "$m min" else "${m / 60} h", every == m, { ui.setNotifyEvery(m); apply(true, m) })
                    }
                }
            }
            if (demo) Muted("Demo mode has no server, so nothing will arrive.")
        }

        MxCard {
            Eyebrow("Offline storage")
            MxText("Audio saved on this device: ${formatBytes(cacheSize)}", style = MixTheme.type.bodyStrong)
            Muted("Mixes you played stay available without a connection, along with the last lists you opened. Comments you write offline are sent when you are back online.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(256, 512, 1024, 2048).forEach { mb ->
                    MxChip(if (mb < 1024) "$mb MB" else "${mb / 1024} GB", cacheMb == mb, { ui.setCacheMb(mb) })
                }
            }
            Muted("The limit applies the next time the app starts.")
            MxButton("Clear saved audio and lists", {
                env.confirm(Confirm("Clear saved data?", "Saved audio and lists are removed from this device. Comments still waiting to be sent are kept.", "Clear") {
                    env.engine.clearCache()
                    onClearSaved()
                    cacheSize = env.engine.cacheSizeBytes()
                    env.toast("Saved data cleared.")
                })
            }, style = MxButtonStyle.Ghost, fullWidth = true)
        }

        PrivacyContactCard()
        ChecklistCard()

        LinksCard(serverHost)
    }
}

/** Which domain this build opens links for, whether it matches the server, and what Android says about it. */
@Composable
private fun LinksCard(serverHost: String?) {
    val context = LocalContext.current
    val c = MixTheme.colors
    var refresh by remember { mutableStateOf(0) }
    // The person comes back from Android's own settings: read the state again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val state = remember(refresh) { readLinkState(context) }
    val advice = linkAdvice(BuildConfig.APP_LINK_HOST, serverHost, state.domain, state.allowed)
    MxCard {
        Eyebrow("Links")
        Muted("Client and delivery links open in this app when Android has verified it for the server's domain.")
        MxText("Domain built into this app: ${BuildConfig.APP_LINK_HOST}", color = c.ink)
        if (serverHost != null) MxText("Your server: ${normalizeHost(serverHost)}", color = c.ink)
        MxText(advice.headline, color = if (advice.ok) c.primary else c.accent)
        Muted(advice.detail)
        if (Build.VERSION.SDK_INT >= 31) {
            MxButton("Open by default settings", {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, android.net.Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }, style = MxButtonStyle.Ghost, fullWidth = true)
        }
        Muted("You can always paste a link on the first screen instead.")
    }
}

@Composable
private fun PrivacyContactCard() {
    val env = LocalStudio.current
    var contact by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(env.tick) {
        try { contact = env.repo.privacyContact() } catch (e: io.github.linuxkernel44.mixledger.data.net.ApiException) { failed = e.message }
    }
    MxCard {
        Eyebrow("Privacy contact")
        Muted("Shown on your clients' private pages so people know who to ask about their data.")
        val value = contact
        if (value == null) { if (failed != null) Muted(failed!!) else LoadingNote(); return@MxCard }
        MxTextField(value, { contact = it }, placeholder = "privacy@yourstudio.example")
        MxButton("Save contact", { env.run(block = { contact = env.repo.setPrivacyContact(value) }, success = "Saved.") }, style = MxButtonStyle.Ghost, fullWidth = true)
    }
}

@Composable
private fun ChecklistCard() {
    val env = LocalStudio.current
    var text by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(env.tick) {
        try { text = env.repo.checklistTemplate().joinToString("\n") } catch (e: io.github.linuxkernel44.mixledger.data.net.ApiException) { failed = e.message }
    }
    MxCard {
        Eyebrow("Song checklist")
        Muted("What every new song starts with. One item per line. Songs that already exist keep their own checklist.")
        val value = text
        if (value == null) { if (failed != null) Muted(failed!!) else LoadingNote(); return@MxCard }
        MxTextField(value, { text = it }, singleLine = false, minLines = 4)
        MxButton("Save checklist", { env.run(block = { text = env.repo.setChecklistTemplate(parseChecklist(value)).joinToString("\n") }, success = "Saved.") }, style = MxButtonStyle.Ghost, fullWidth = true)
    }
}
