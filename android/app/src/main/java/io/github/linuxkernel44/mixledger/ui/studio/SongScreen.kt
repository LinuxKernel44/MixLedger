package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.studio.ApprovalDto
import io.github.linuxkernel44.mixledger.data.studio.CommentDto
import io.github.linuxkernel44.mixledger.data.studio.SongDetail
import io.github.linuxkernel44.mixledger.data.studio.SongStatus
import io.github.linuxkernel44.mixledger.data.studio.VersionDto
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxIconButton
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.components.PillTone
import io.github.linuxkernel44.mixledger.ui.components.StatusPill
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.clock
import io.github.linuxkernel44.mixledger.ui.util.plural
import io.github.linuxkernel44.mixledger.ui.util.relativeTime
import io.github.linuxkernel44.mixledger.ui.util.sizeLabel

@Composable
fun SongScreen(pad: PaddingValues, id: Long) {
    val env = LocalStudio.current
    val song = rememberResource("song", id) { env.repo.song(id) }
    val versions = rememberResource("versions", id) { env.repo.versions(id) }
    Page(pad) {
        Loaded(song) { s ->
            SongHeader(s)
            ChecklistSection(s)
            VersionsSection(s, versions.value, versions.error, versions.reload)
            ReferencesSection(s)
            FilesSection(s)
            SongNotes(s)
            SongDanger(s)
        }
    }
}

@Composable
private fun SongHeader(s: SongDetail) {
    val env = LocalStudio.current
    val status = SongStatus.of(s.status)
    Section("Song") {
        MxText(s.name, style = MixTheme.type.title)
        MxButton(s.project.name, { env.push(Route.Project(s.project.id)) }, style = MxButtonStyle.Ghost, small = true, icon = MxIcons.Folder)
        Muted("${status.label} since ${relativeTime(s.statusChangedAt).removeSuffix(" ago")}")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SongStatus.entries.forEach { st ->
                MxChip(st.label, st == status, { if (st != status) env.run(block = { env.repo.setSongStatus(s.id, st) }) })
            }
        }
    }
}

@Composable
private fun ChecklistSection(s: SongDetail) {
    val env = LocalStudio.current
    var newItem by rememberSaveable { mutableStateOf("") }
    Section("Checklist" + if (s.checklist.isNotEmpty()) " (${s.checklist.count { it.done }}/${s.checklist.size})" else "") {
        if (s.checklist.isNotEmpty()) FlushCard {
            s.checklist.forEachIndexed { i, item ->
                CheckRow(item.label, null, item.done, { env.run(block = { env.repo.setChecklistDone(item.id, !item.done) }) }, first = i == 0, trailing = {
                    MxIconButton(MxIcons.Close, "Remove ${item.label}", { env.run(block = { env.repo.deleteChecklistItem(item.id) }) }, size = 40.dp, filled = false, tint = MixTheme.colors.muted)
                })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            MxTextField(newItem, { newItem = it }, Modifier.weight(1f), placeholder = "Add a checklist item")
            MxButton("Add", {
                val label = newItem.trim()
                if (label.isNotEmpty()) env.run(block = { env.repo.addChecklistItem(s.id, label) }, after = { newItem = "" })
            }, small = true, enabled = newItem.isNotBlank())
        }
    }
}

@Composable
private fun VersionsSection(song: SongDetail, list: List<VersionDto>?, error: String?, reload: () -> Unit) {
    val env = LocalStudio.current
    var adding by rememberSaveable { mutableStateOf(false) }
    Section("Mix versions") {
        when {
            list == null && error != null -> ErrorNote(error, reload)
            list == null -> LoadingNote()
            list.isEmpty() -> Muted("No mix versions yet. Versions appear when you add an audio file from Dropbox.")
            else -> list.asReversed().forEach { VersionCard(song, it) }
        }
        if (adding) DropboxFilePicker("Add a mix from Dropbox", "Add as a version", labelRequired = false, onClose = { adding = false }, onConfirm = { path, label ->
            env.run(success = "Version added. Its waveform is prepared in the background.", block = { env.repo.attachVersion(song.id, path, label) }, after = { adding = false })
        }) else MxButton("Add a version from Dropbox", { adding = true }, style = MxButtonStyle.Ghost, small = true, icon = MxIcons.Plus)
    }
}

@Composable
private fun ReferencesSection(song: SongDetail) {
    val env = LocalStudio.current
    val refs = rememberResource("references", song.id) { env.repo.references(song.id) }
    var adding by rememberSaveable { mutableStateOf(false) }
    Section("Reference tracks") {
        Muted("Other songs to compare your mix against. They are private until you share one, and clients can then use it in A/B.")
        refs.value?.forEach { r ->
            MxCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    MxText(r.label, style = MixTheme.type.bodyStrong, modifier = Modifier.weight(1f))
                    if (r.published) StatusPill("Shared with clients", PillTone.InReview) else Muted("Private")
                }
                Muted(listOfNotNull(r.file.ifEmpty { null }, sizeLabel(r.size).ifEmpty { null }, r.duration?.let { clock(it) }, if (!r.analyzed) "Measuring loudness..." else null).joinToString(" · "))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MxButton("Compare", { env.play(song.id, song.name, song.project.name, null, compareWith = "r${r.id}") }, small = true, icon = MxIcons.Compare)
                    MxButton(if (r.published) "Stop sharing" else "Share with clients", {
                        env.run(success = if (r.published) "No longer shared." else "Shared with clients.", block = { env.repo.publishReference(r.id, !r.published) })
                    }, style = MxButtonStyle.Ghost, small = true)
                    MxButton("Remove", {
                        env.confirm(Confirm("Remove “${r.label}”?", "The file stays in Dropbox.", "Remove") { env.run(block = { env.repo.deleteReference(r.id) }) })
                    }, style = MxButtonStyle.Ghost, small = true)
                }
            }
        }
        if (refs.value == null && refs.error != null) ErrorNote(refs.error, refs.reload)
        if (adding) DropboxFilePicker("Add a reference from Dropbox", "Add reference", labelRequired = true, onClose = { adding = false }, onConfirm = { path, label ->
            env.run(success = "Reference added.", block = { env.repo.addReference(song.id, path, label) }, after = { adding = false })
        }) else MxButton("Add a reference track", { adding = true }, style = MxButtonStyle.Ghost, small = true, icon = MxIcons.Plus)
    }
}

@Composable
private fun VersionCard(song: SongDetail, v: VersionDto) {
    val env = LocalStudio.current
    val c = MixTheme.colors
    MxCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            MxText("v${v.versionNo}" + (v.label?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), style = MixTheme.type.bodyStrong, modifier = Modifier.weight(1f))
            if (v.published) StatusPill("Sent to client", PillTone.InReview) else Muted("Hidden from clients")
        }
        Muted(listOfNotNull(v.file, sizeLabel(v.size).ifEmpty { null }, v.duration?.let { clock(it) }, v.lufs?.let { "${it} LUFS" }).joinToString(" · "))
        if (!v.available) MxText("This file is no longer in Dropbox.", color = c.accent, style = MixTheme.type.meta)
        v.approvals.forEach { a -> DecisionAnswer(v, a, v.comments.filter { it.approvalId == a.id }) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (v.available) MxButton("Listen", { env.play(song.id, song.name, song.project.name, v.id) }, small = true, icon = MxIcons.Play)
            if (v.available) MxButton(
                if (v.published) "Hide from clients" else "Send to client",
                { env.run(success = if (v.published) "Hidden from clients." else "Sent to the client. The song is now in review.", block = { env.repo.publishVersion(v.id, !v.published) }) },
                style = if (v.published) MxButtonStyle.Ghost else MxButtonStyle.Primary, small = true,
            )
            if (v.source == "manual") MxButton("Remove", {
                env.confirm(Confirm("Remove v${v.versionNo}?", "Its comments are removed too. The file stays in Dropbox.", "Remove") { env.run(block = { env.repo.deleteVersion(v.id) }) })
            }, style = MxButtonStyle.Ghost, small = true)
        }
        val roots = v.comments.filter { it.parentId == null && it.approvalId == null }
        if (roots.isNotEmpty()) {
            Eyebrow("Comments")
            roots.forEach { root -> CommentThread(v, root, v.comments.filter { it.parentId == root.id }) }
        }
    }
}

/** A client's decision with its note, your answers to it, and a way to answer (the client reads it in the player). */
@Composable
private fun DecisionAnswer(v: VersionDto, a: ApprovalDto, answers: List<CommentDto>) {
    val env = LocalStudio.current
    val c = MixTheme.colors
    var replying by rememberSaveable(a.id) { mutableStateOf(false) }
    var text by rememberSaveable(a.id) { mutableStateOf("") }
    MxText(
        "${a.displayName} " + (if (a.kind == "approved") "approved this mix" else "asked for changes") + (a.note.takeIf { it.isNotBlank() }?.let { ": “$it”" } ?: ""),
        color = if (a.kind == "approved") c.goodInk else c.accentInk, style = MixTheme.type.meta,
    )
    answers.forEach { r ->
        androidx.compose.foundation.layout.Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MxText("You: " + r.body, style = MixTheme.type.meta, color = c.body)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MxButton("Delete", {
                    env.confirm(Confirm("Delete this reply?", "${a.displayName} will no longer see it.", "Delete") { env.run(block = { env.repo.deleteComment(r.id) }) })
                }, style = MxButtonStyle.Ghost, small = true)
            }
        }
    }
    if (a.id > 0) {
        if (replying) {
            MxTextField(text, { text = it.take(2000) }, placeholder = "Reply to ${a.displayName}", singleLine = false, minLines = 2)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MxButton("Send reply", {
                    val body = text.trim()
                    if (body.isNotEmpty()) env.run(success = "Reply sent. ${a.displayName} sees it in the player.", block = { env.repo.answerDecision(v.id, a.id, body) }, after = { text = ""; replying = false })
                }, small = true, enabled = text.isNotBlank())
                MxButton("Cancel", { replying = false }, style = MxButtonStyle.Ghost, small = true)
            }
        } else MxButton("Reply", { replying = true }, style = MxButtonStyle.Ghost, small = true)
    }
}

@Composable
private fun CommentThread(v: VersionDto, root: CommentDto, replies: List<CommentDto>) {
    val env = LocalStudio.current
    val c = MixTheme.colors
    var replying by rememberSaveable(root.id) { mutableStateOf(false) }
    var text by rememberSaveable(root.id) { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MxText(clock(root.at), style = MixTheme.type.mono, color = c.accent, modifier = Modifier.padding(top = 2.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MxText(root.author + if (root.resolved) " · resolved" else "", style = MixTheme.type.meta, color = c.muted)
            MxText(root.body, color = if (root.resolved) c.muted else c.ink)
            replies.forEach { r ->
                MxText((if (r.engineer) "You" else r.author) + ": " + r.body, style = MixTheme.type.meta, color = c.body, modifier = Modifier.padding(start = 10.dp))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MxButton(if (replying) "Cancel" else "Reply", { replying = !replying }, style = MxButtonStyle.Ghost, small = true)
                MxButton(if (root.resolved) "Reopen" else "Resolve", { env.run(block = { env.repo.resolveComment(root.id, !root.resolved) }) }, style = MxButtonStyle.Ghost, small = true)
                MxButton("Delete", {
                    env.confirm(Confirm("Delete this comment?", "Its replies are deleted too.", "Delete") { env.run(block = { env.repo.deleteComment(root.id) }) })
                }, style = MxButtonStyle.Ghost, small = true)
            }
            if (replying) {
                MxTextField(text, { text = it }, placeholder = "Reply to ${root.author}", singleLine = false, minLines = 2)
                MxButton("Send reply", {
                    val body = text.trim()
                    if (body.isNotEmpty()) env.run(block = { env.repo.reply(v.id, root.id, root.at, body) }, after = { text = ""; replying = false })
                }, small = true, enabled = text.isNotBlank())
            }
        }
    }
}

@Composable
private fun FilesSection(s: SongDetail) {
    if (s.files.isEmpty() && s.events.isEmpty()) return
    Section("Files") {
        if (s.files.isNotEmpty()) FlushCard {
            s.files.forEachIndexed { i, f -> ListRow(f.path, sub = "${f.group} · ${sizeLabel(f.size)} · ${relativeTime(f.modified)}", first = i == 0, trailing = {}) }
        }
        if (s.events.isNotEmpty()) {
            Eyebrow("Recent changes")
            FlushCard {
                s.events.take(8).forEachIndexed { i, e -> ListRow(e.path.substringAfterLast('/'), sub = "${e.kind} · ${relativeTime(e.at)}", first = i == 0, trailing = {}) }
            }
        }
    }
}

@Composable
private fun SongNotes(s: SongDetail) {
    val env = LocalStudio.current
    Section("Notes") {
        AutoSaveField(s.notes, placeholder = "Private notes for this song (never visible to clients)", singleLine = false, minLines = 4, key = s.id, onSave = {
            env.run(success = "Notes saved.", block = { env.repo.saveSongNotes(s.id, it) })
        })
    }
}

@Composable
private fun SongDanger(s: SongDetail) {
    val env = LocalStudio.current
    Section("Song") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MxButton(if (s.ignored) "Stop ignoring" else "Ignore this song", { env.run(block = { env.repo.setSongIgnored(s.id, !s.ignored) }) }, style = MxButtonStyle.Ghost, small = true)
            MxButton("Delete", {
                env.confirm(Confirm("Delete “${s.name}”?", "Only songs you added by hand can be deleted. Detected songs are hidden with Ignore instead.", "Delete") {
                    env.run(failure = "Detected songs cannot be deleted; ignore them instead.", block = { env.repo.deleteSong(s.id) }, after = env.pop)
                })
            }, style = MxButtonStyle.Ghost, small = true)
        }
    }
}
