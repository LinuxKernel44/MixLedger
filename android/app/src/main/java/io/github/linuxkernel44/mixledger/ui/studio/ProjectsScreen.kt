package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.studio.ArchivedProject
import io.github.linuxkernel44.mixledger.data.studio.ProjectSummary
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.plural
import io.github.linuxkernel44.mixledger.ui.util.relativeTime

@Composable
fun ProjectsScreen(pad: PaddingValues) {
    val env = LocalStudio.current
    val c = MixTheme.colors
    val dropbox = rememberResource("dropbox") { env.repo.dropboxStatus() }
    val projects = rememberResource("projects") { env.repo.projects() }
    val archived = rememberResource("archived") { env.repo.archivedProjects() }
    var picking by rememberSaveable { mutableStateOf(false) }

    Page(pad) {
        Section("Studio") {
            MxText("Projects", style = MixTheme.type.display)
        }
        Loaded(dropbox) { d ->
            when {
                !d.configured -> MxText("Dropbox app credentials are not configured on the server.", color = c.accent)
                d.connected -> Muted("Dropbox connected as ${d.account}.")
                else -> MxCard {
                    if (d.needsReauth) MxText("Dropbox access expired or was revoked.", color = c.accent, style = MixTheme.type.bodyStrong)
                    MxText("Connect Dropbox to watch your clients' shared folders.", color = c.body)
                    MxButton(if (d.needsReauth) "Reconnect Dropbox" else "Connect Dropbox", {
                        env.scope.launchCatching(env) { env.openUrl(env.repo.dropboxConnectUrl()) }
                    })
                }
            }
            if (d.connected) {
                Loaded(projects) { list ->
                    Section("Watching ${plural(list.size, "Dropbox folder")}") {
                        if (list.isEmpty()) Muted("No projects yet.") else list.forEach { ProjectCard(it) }
                        if (picking) FolderPicker(onClose = { picking = false }) else {
                            MxButton("Add a shared folder", { picking = true }, icon = MxIcons.Plus)
                        }
                    }
                }
                archived.value?.takeIf { it.isNotEmpty() }?.let { list ->
                    Section("Archived") {
                        Muted("When a project ends, archive it. Client links stop working at once. Names, comments and approvals are deleted 12 months later, after a warning to you. Keep them if you need to.")
                        list.forEach { ArchivedCard(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(p: ProjectSummary) {
    val env = LocalStudio.current
    val c = MixTheme.colors
    MxCard(Modifier.tapCard { env.push(Route.Project(p.id)) }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MxText(p.name, style = MixTheme.type.bodyStrong, modifier = Modifier.weight(1f))
            if (p.unseen > 0) io.github.linuxkernel44.mixledger.ui.components.CountBadge(p.unseen)
        }
        Muted(p.dropboxPath)
        if (p.lastError != null) MxText(p.lastError, color = c.accent, style = MixTheme.type.meta)
        else Muted(if (p.baselined) "${plural(p.fileCount, "file")} · synced ${relativeTime(p.lastSyncedAt)}" else "First sync pending...")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MxButton("Sync", { env.run(success = "Sync queued.", block = { env.repo.syncProject(p.id) }) }, style = MxButtonStyle.Ghost, small = true)
            MxButton("Archive", {
                env.confirm(Confirm("Archive “${p.name}”?", "Syncing stops and client links stop working. Client names, comments and approvals are deleted automatically 12 months later (you get a warning first; you can keep them). You can restore it before then.", "Archive", destructive = false) {
                    env.run(block = { env.repo.archiveProject(p.id, true) })
                })
            }, style = MxButtonStyle.Ghost, small = true)
            MxButton("Remove", {
                env.confirm(Confirm("Stop watching “${p.name}”?", "Its songs, notes and history in MixLedger are deleted. Dropbox is untouched.", "Remove") {
                    env.run(block = { env.repo.removeProject(p.id) })
                })
            }, style = MxButtonStyle.Ghost, small = true)
        }
    }
}

@Composable
private fun ArchivedCard(a: ArchivedProject) {
    val env = LocalStudio.current
    MxCard {
        MxText(a.name, style = MixTheme.type.bodyStrong)
        Muted(
            when {
                a.purgedAt != null -> "Client data deleted."
                a.hold -> "Kept: client data will not be deleted (${plural(a.visitors, "visitor")})."
                else -> "Client data will be deleted on ${a.purgeOn}."
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (a.purgedAt == null) MxButton(if (a.hold) "Stop keeping" else "Keep client data", { env.run(block = { env.repo.holdProject(a.id, !a.hold) }) }, style = MxButtonStyle.Ghost, small = true)
            MxButton("Restore", { env.run(block = { env.repo.archiveProject(a.id, false) }) }, style = MxButtonStyle.Ghost, small = true)
        }
    }
}

/** Inline Dropbox folder picker, like the web's: browse down, then "Watch this folder". */
@Composable
private fun FolderPicker(onClose: () -> Unit) {
    val env = LocalStudio.current
    var path by rememberSaveable { mutableStateOf("") }
    val folders = rememberResource("folders", path) { env.repo.dropboxFolders(path) }
    MxCard {
        Eyebrow("Pick the client's shared folder")
        MxText(path.ifEmpty { "/" }, style = MixTheme.type.mono)
        Loaded(folders) { list ->
            if (list.isEmpty()) Muted("No subfolders.")
            else FlushCardInline { list.forEachIndexed { i, f -> ListRow(f.name, first = i == 0, onClick = { path = f.path }) } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MxButton("Up", { path = path.substringBeforeLast('/', "") }, style = MxButtonStyle.Ghost, small = true, enabled = path.isNotEmpty())
            MxButton("Watch this folder", {
                env.run(success = "Now watching this folder. The first sync indexes existing files without flagging them as new.", block = { env.repo.addProject(path, null) }, after = onClose)
            }, small = true, enabled = path.isNotEmpty())
            MxButton("Cancel", onClose, style = MxButtonStyle.Ghost, small = true)
        }
    }
}
