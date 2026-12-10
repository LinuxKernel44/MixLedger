package io.github.linuxkernel44.mixledger.ui.client

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.client.ClientSong
import io.github.linuxkernel44.mixledger.data.client.ClientSongDetail
import io.github.linuxkernel44.mixledger.data.client.ClientVersion
import io.github.linuxkernel44.mixledger.data.studio.SongStatus
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.components.StatusPill
import io.github.linuxkernel44.mixledger.ui.studio.FlushCard
import io.github.linuxkernel44.mixledger.ui.studio.ListRow
import io.github.linuxkernel44.mixledger.ui.studio.Loaded
import io.github.linuxkernel44.mixledger.ui.studio.Muted
import io.github.linuxkernel44.mixledger.ui.studio.Page
import io.github.linuxkernel44.mixledger.ui.studio.Section
import io.github.linuxkernel44.mixledger.ui.studio.rememberResource
import io.github.linuxkernel44.mixledger.ui.studio.tone
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.relativeTime

private fun ClientSong.meta(withProject: Boolean = false) =
    listOf(project.takeIf { withProject }.orEmpty(), versionTag, sentAt?.let { "sent ${relativeTime(it)}" }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")

@Composable
fun ClientStatusPill(label: String, state: String) = StatusPill(label, SongStatus.of(state).tone())

/** The song list: what is waiting for the client, then every shared song. */
@Composable
fun ClientHome(pad: PaddingValues, env: ClientEnv, onFooter: @Composable () -> Unit) {
    val name by env.repo.name.collectAsState()
    val songs = rememberResource(env.repo) { env.repo.songs() }
    Page(pad) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Eyebrow(env.repo.project, Modifier.padding(bottom = 6.dp))
            MxText("Hi ${name.orEmpty()},", style = MixTheme.type.display)
            MxText("your mixes are here.", style = MixTheme.type.display.copy(fontStyle = FontStyle.Italic), color = MixTheme.colors.primary)
            MxText(
                "Listen, leave a comment at the exact second that matters, and tell your engineer when a mix is right.",
                color = MixTheme.colors.body,
            )
        }
        Loaded(songs) { list ->
            val several = list.map { it.project }.distinct().size > 1
            // One card for every song waiting on the client, not just the first.
            list.filter { it.state == "in_review" }.forEach { waiting -> WaitingCard(waiting, several) { env.openSong(waiting.id) } }
            Section("Your songs") {
                if (list.isEmpty()) Muted("Nothing has been shared with you yet. Check back soon.")
                else FlushCard {
                    list.forEachIndexed { i, s ->
                        ListRow(s.name, sub = s.meta(several).ifEmpty { null }, first = i == 0, onClick = { env.openSong(s.id) }, trailing = { ClientStatusPill(s.status, s.state) })
                    }
                }
            }
        }
        Section("How it works") {
            MxCard {
                Step("1", "Listen", "Press play. Compare with another version or a reference whenever you like.")
                Step("2", "Comment on a moment", "Your note attaches to the exact second you were listening to.")
                Step("3", "Approve or ask for changes", "One tap tells your engineer where you stand. It is recorded.")
            }
        }
        onFooter()
    }
}

@Composable
private fun WaitingCard(song: ClientSong, withProject: Boolean, onOpen: () -> Unit) {
    val c = MixTheme.colors
    MxCard {
        Eyebrow("Waiting for you", color = c.accent)
        MxText("${song.name} is ready for your review", style = MixTheme.type.name)
        Muted(song.meta(withProject))
        MxButton("Listen and review", onOpen, icon = MxIcons.Play)
    }
}

@Composable
private fun Step(number: String, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        MxText(number, Modifier.width(18.dp), style = MixTheme.type.title, color = MixTheme.colors.accent)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MxText(title, style = MixTheme.type.bodyStrong)
            MxText(body, style = MixTheme.type.meta, color = MixTheme.colors.body)
        }
    }
}

/** One song: the versions, how to listen, and the decision. The comments live in the player, next to the waveform. */
@Composable
fun ClientSongScreen(pad: PaddingValues, env: ClientEnv, songId: Long) {
    val song = rememberResource(env.repo, songId) { env.repo.song(songId) }
    Page(pad) {
        Loaded(song) { s -> SongBody(env, s) }
    }
}

@Composable
private fun SongBody(env: ClientEnv, song: ClientSongDetail) {
    val latest = song.latest ?: return Muted("This song is not available.")
    var version by rememberSaveable(song.id) { mutableStateOf<Long?>(null) }
    var compare by rememberSaveable(song.id) { mutableStateOf<String?>(null) }
    val chosen = song.versions.firstOrNull { it.id == version } ?: latest
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Eyebrow("${env.repo.project} · ${latest.title}")
        MxText(song.name, style = MixTheme.type.title)
        ClientStatusPill(song.status, song.state)
    }
    MxCard {
        Eyebrow("Version")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            song.versions.forEach { v -> MxChip(v.title, chosen.id == v.id, { version = v.id; if (compare == "v${v.id}") compare = null }) }
        }
        chosen.note?.takeIf { it.isNotBlank() }?.let { VersionNote(it) }
        if (song.references.isNotEmpty() || song.versions.size > 1) {
            Eyebrow("Compare with")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MxChip("No comparison", compare == null, { compare = null })
                song.versions.filter { it.id != chosen.id }.forEach { v -> MxChip(v.title, compare == "v${v.id}", { compare = "v${v.id}" }) }
                song.references.forEach { r -> MxChip("Reference: ${r.label}", compare == "r${r.id}", { compare = "r${r.id}" }, icon = MxIcons.Music) }
            }
        }
        MxButton(if (compare == null) "Listen" else "Listen and compare", { env.play(song.id, song.name, chosen.id, compare) }, icon = MxIcons.Play)
        Muted("Comments are in the player, next to the waveform, so they attach to the exact second.")
    }
    DecisionCard(env, song, latest)
}

@Composable
private fun VersionNote(text: String) {
    val c = MixTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Eyebrow("Note from your engineer")
        MxText(text, color = c.body)
    }
}

@Composable
private fun DecisionCard(env: ClientEnv, song: ClientSongDetail, latest: ClientVersion) {
    val approved = song.state == "approved"
    var changing by rememberSaveable(song.id, song.state) { mutableStateOf(false) }
    var note by rememberSaveable(song.id) { mutableStateOf("") }
    MxCard {
        MxText(if (approved) "Approved. Thank you." else "Your decision", style = MixTheme.type.name)
        if (approved && !changing) {
            Muted("Your engineer has been told. Changed your mind?")
            MxButton("Change my answer", { changing = true }, style = MxButtonStyle.Ghost, small = true)
        } else {
            Muted("Tell your engineer where you stand on the latest version (${latest.title}). You can add a note.")
            MxTextField(note, { note = it.take(1000) }, placeholder = "Optional note with your decision", singleLine = false, minLines = 2)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MxButton("Approve this mix", { env.decide(song, latest, approve = true, note = note) { note = "" } }, style = MxButtonStyle.Good, small = true)
                MxButton("Request changes", { env.decide(song, latest, approve = false, note = note) { note = "" } }, style = MxButtonStyle.Ghost, small = true)
            }
        }
    }
}

/** First visit: the name that labels the client's comments. */
@Composable
fun WelcomeContent(pad: PaddingValues, project: String, busy: Boolean, error: String?, onSubmit: (String) -> Unit, onPrivacy: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    Page(pad) {
        Eyebrow(project)
        MxText("Welcome.", style = MixTheme.type.display)
        MxText("What should we call you?", style = MixTheme.type.display.copy(fontStyle = FontStyle.Italic), color = MixTheme.colors.primary)
        MxText(
            "Your engineer invited you to listen to your mixes and say what you think. Your name labels your comments.",
            color = MixTheme.colors.body,
        )
        MxCard {
            MxTextField(
                name, { name = it.take(40) }, label = "Your name", placeholder = "Your first name",
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { if (name.isNotBlank()) onSubmit(name) }),
            )
            if (error != null) MxText(error, color = MixTheme.colors.accent, style = MixTheme.type.bodyStrong)
            MxButton(if (busy) "Saving..." else "Continue", { onSubmit(name) }, enabled = name.isNotBlank() && !busy, fullWidth = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Muted("Only your engineer sees your name and comments.")
        }
        MxButton("Privacy notice", onPrivacy, style = MxButtonStyle.Ghost, small = true)
    }
}
