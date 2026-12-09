package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.studio.ProjectDetail
import io.github.linuxkernel44.mixledger.data.studio.SongStatus
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.plural
import io.github.linuxkernel44.mixledger.ui.util.relativeTime

@Composable
fun ProjectScreen(pad: PaddingValues, id: Long) {
    val env = LocalStudio.current
    val res = rememberResource("project", id) { env.repo.project(id) }
    Page(pad) {
        Loaded(res) { p -> ProjectBody(p) }
    }
}

@Composable
private fun ProjectBody(p: ProjectDetail) {
    val env = LocalStudio.current
    val c = MixTheme.colors
    var showIgnored by rememberSaveable { mutableStateOf(false) }
    var newSong by rememberSaveable { mutableStateOf("") }
    val songs = p.songs.filter { showIgnored || !it.ignored }
    val counts = SongStatus.entries.associateWith { s -> p.songs.count { !it.ignored && it.status == s.wire } }

    Section("Project") {
        AutoSaveField(value = p.name, label = "Project name", singleLine = true, onSave = { env.run(success = "Renamed.", block = { env.repo.renameProject(p.id, it) }) }, key = p.id)
        Muted(buildString {
            append(p.dropboxPath).append(" · synced ").append(relativeTime(p.lastSyncedAt))
        })
        if (p.lastError != null) MxText(p.lastError, color = c.accent, style = MixTheme.type.meta)
        StatusBar(counts)
        Muted(legend(counts).ifEmpty { "No songs yet" })
    }

    Section("Songs") {
        if (songs.isEmpty()) Muted("No songs yet. Songs appear when a subfolder contains audio files.") else FlushCard {
            songs.forEachIndexed { i, s ->
                ListRow(
                    s.name + if (s.ignored) " (ignored)" else "",
                    sub = "${s.audioFiles} audio · ${s.checklistDone}/${s.checklistTotal} done" + if (s.unseenChanges > 0) " · ${plural(s.unseenChanges, "new change")}" else "",
                    first = i == 0,
                    onClick = { env.push(Route.Song(s.id)) },
                    trailing = { SongStatusPill(s.status) },
                )
            }
        }
        if (p.songs.any { it.ignored }) MxButton(if (showIgnored) "Hide ignored songs" else "Show ignored songs", { showIgnored = !showIgnored }, style = MxButtonStyle.Ghost, small = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            MxTextField(newSong, { newSong = it }, Modifier.weight(1f), placeholder = "Add a song manually")
            MxButton("Add", {
                val name = newSong.trim()
                if (name.isNotEmpty()) env.run(block = { env.repo.addSong(p.id, name) }, after = { newSong = "" })
            }, small = true, enabled = newSong.isNotBlank())
        }
    }

    DeliverySection(p.id)
    LinksSection(p.id)
    VisitorsSection(p.id)

    Section("Project notes") {
        AutoSaveField(value = p.notes, placeholder = "Private notes about this client or project (never visible to clients)", singleLine = false, minLines = 4, onSave = {
            env.run(success = "Notes saved.", block = { env.repo.saveProjectNotes(p.id, it) })
        }, key = p.id)
    }
}

/**
 * A text field that saves when it loses focus (like the web's `blur` and `change` handlers) and only if the text
 * changed. The server's value is shown again after a reload.
 */
@Composable
fun AutoSaveField(
    value: String,
    onSave: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    key: Any? = null,
) {
    var text by remember(key, value) { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        // Saved on blur: the effect runs when focus is lost (focused turns false) and the text differs from the server's.
        if (!focused && text != value && (!singleLine || text.isNotBlank())) onSave(text)
    }
    MxTextField(
        text, { text = it }, modifier.onFocusChanged { focused = it.isFocused },
        label = label, placeholder = placeholder, singleLine = singleLine, minLines = minLines,
    )
}
