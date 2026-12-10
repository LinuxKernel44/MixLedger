package io.github.linuxkernel44.mixledger.ui.studio

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.studio.LinkDto
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxChip
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.dateLabel

// ---- what the screens decide, kept free of Compose so it can be tested --------------------------------------------

/** The filters of the Links screen. */
enum class LinkFilter(val label: String) {
    All("All"),
    Active("Active"),
    NotOpened("Not opened yet"),
    Inactive("Off or expired"),
    ;

    fun matches(l: LinkDto) = when (this) {
        All -> true
        Active -> l.active
        NotOpened -> l.active && l.lastUsedAt == null
        Inactive -> !l.active
    }
}

/** The text that goes with a shared link: one line a client can act on without an account. */
fun shareMessage(label: String, url: String) =
    "Hi ${label.trim().ifEmpty { "there" }}, here is your private link to listen to the mixes and leave comments. No account needed:\n$url"

/** Pieces of the Edit form: what to send to the server for the name and the expiry chosen. */
class LinkEdit(val label: String?, val expiresDays: Int?, val neverExpires: Boolean) {
    val isNoop get() = label == null && expiresDays == null && !neverExpires
}

const val KEEP_EXPIRY = -1

/** [choice] is [KEEP_EXPIRY], 0 for never, or a number of days from now. A name equal to the current one is not sent. */
fun linkEdit(current: LinkDto, name: String, choice: Int): LinkEdit {
    val trimmed = name.trim()
    return LinkEdit(
        label = trimmed.takeIf { it.isNotEmpty() && it != current.label },
        expiresDays = choice.takeIf { it > 0 },
        neverExpires = choice == 0,
    )
}

fun shareLink(context: Context, label: String, url: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Your MixLedger link")
        .putExtra(Intent.EXTRA_TEXT, shareMessage(label, url))
    context.startActivity(Intent.createChooser(send, "Share link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

// ---- one link, everywhere ------------------------------------------------------------------------------------------

/** A client link with all its actions. Used in a project and on the Links screen. */
@Composable
fun LinkRow(l: LinkDto, first: Boolean, showProject: Boolean = false) {
    val env = LocalStudio.current
    val context = LocalContext.current
    var editing by rememberSaveable(l.id) { mutableStateOf(false) }
    val where = if (showProject && l.project.isNotEmpty()) l.project + (if (l.projectArchived) " (archived)" else "") + "\n" else ""
    ListRow(
        l.label,
        sub = where + linkState(l),
        first = first,
        trailing = {},
        below = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MxButton("Copy", { env.copy("Client link", l.url); env.toast("Link copied.") }, style = MxButtonStyle.Ghost, small = true, icon = MxIcons.Link)
                    if (l.active) MxButton("Share", { shareLink(context, l.label, l.url) }, style = MxButtonStyle.Ghost, small = true, icon = MxIcons.Share)
                    MxButton(if (editing) "Close" else "Edit", { editing = !editing }, style = MxButtonStyle.Ghost, small = true, icon = MxIcons.Edit)
                    if (l.revoked) MxButton("Turn on", {
                        if (l.expired) {
                            env.toast("This link has expired. Give it a new expiry first.")
                            editing = true
                        } else env.run(success = "Link turned on.", block = { env.repo.restoreLink(l.id) })
                    }, style = MxButtonStyle.Ghost, small = true)
                    if (l.active) MxButton("Turn off", {
                        env.confirm(Confirm("Turn this link off?", "It stops working immediately. You can turn it back on later.", "Turn off") { env.run(block = { env.repo.revokeLink(l.id) }) })
                    }, style = MxButtonStyle.Ghost, small = true)
                    MxButton("Delete", {
                        env.confirm(Confirm("Delete this link?", "This also deletes its visitors' names, comments and approvals. This cannot be undone.", "Delete") { env.run(block = { env.repo.deleteLink(l.id) }) })
                    }, style = MxButtonStyle.Ghost, small = true)
                    if (showProject && l.projectId != 0L) MxButton("Open project", { env.push(Route.Project(l.projectId)) }, style = MxButtonStyle.Ghost, small = true)
                }
                if (editing) LinkEditor(l, onDone = { editing = false })
            }
        },
    )
}

@Composable
private fun LinkEditor(l: LinkDto, onDone: () -> Unit) {
    val env = LocalStudio.current
    var name by rememberSaveable(l.id) { mutableStateOf(l.label) }
    // An expired link has nothing to keep: start on 30 days.
    var choice by rememberSaveable(l.id) { mutableStateOf(if (l.expired) 30 else KEEP_EXPIRY) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MxTextField(name, { name = it }, placeholder = "Who is it for?")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!l.expired) MxChip(l.expiresAt?.let { "Keep: expires ${dateLabel(it)}" } ?: "Keep: never expires", choice == KEEP_EXPIRY, { choice = KEEP_EXPIRY })
            ExpiryChoices.forEach { (label, days) -> MxChip(if (days != null) "Expires in $label" else "Never expires", choice == (days ?: 0), { choice = days ?: 0 }) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MxButton("Save", {
                val edit = linkEdit(l, name, choice)
                when {
                    name.isBlank() -> env.toast("Enter who this link is for.")
                    edit.isNoop -> onDone()
                    else -> env.run(
                        success = if (l.revoked) "Link updated. It is still turned off." else "Link updated.",
                        block = { env.repo.updateLink(l.id, edit.label, edit.expiresDays, edit.neverExpires) },
                        after = onDone,
                    )
                }
            }, small = true)
            MxButton("Cancel", onDone, style = MxButtonStyle.Ghost, small = true)
        }
    }
}

// ---- the Links screen -----------------------------------------------------------------------------------------------

@Composable
fun LinksScreen(pad: PaddingValues) {
    val env = LocalStudio.current
    var filter by rememberSaveable { mutableStateOf(LinkFilter.All) }
    val all = rememberResource("all-links") { env.repo.allLinks() }
    val projects = rememberResource("link-projects") { env.repo.projects() }
    var projectId by rememberSaveable { mutableStateOf(0L) }
    var name by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableStateOf(30) } // 0 = never

    Page(pad) {
        Section("Studio") { MxText("Client links", style = MixTheme.type.display) }
        Muted("Every private link you gave out, across your projects. Clients need no account: they open the link, listen and comment.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LinkFilter.entries.forEach { f -> MxChip(f.label, filter == f, { filter = f }) }
        }
        Loaded(all) { links ->
            val shown = links.filter(filter::matches)
            when {
                links.isEmpty() -> Muted("No client link yet. Create the first one below.")
                shown.isEmpty() -> Muted("No link matches this filter.")
                else -> FlushCard { shown.forEachIndexed { i, l -> LinkRow(l, first = i == 0, showProject = true) } }
            }
        }

        val choices = projects.value.orEmpty()
        MxCard {
            Eyebrow("New client link")
            if (choices.isEmpty()) Muted("Add a project first.") else {
                Muted("Project")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val selected = projectId.takeIf { id -> choices.any { it.id == id } } ?: choices.first().id
                    choices.forEach { p -> MxChip(p.name, selected == p.id, { projectId = p.id }) }
                }
                MxTextField(name, { name = it }, placeholder = "Who is it for? (e.g. Nora)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpiryChoices.forEach { (label, d) -> MxChip(if (d != null) "Expires: $label" else "Never expires", days == (d ?: 0), { days = d ?: 0 }) }
                }
                MxButton("Create link", {
                    val who = name.trim()
                    val target = projectId.takeIf { id -> choices.any { it.id == id } } ?: choices.first().id
                    if (who.isEmpty()) env.toast("Enter who this link is for.")
                    else env.scope.launchCatching(env) {
                        val url = env.repo.createLink(target, who, days.takeIf { it > 0 })
                        env.copy("Client link", url)
                        env.toast("Link created and copied.")
                        name = ""
                        env.refresh()
                    }
                }, icon = MxIcons.Link)
            }
        }
    }
}
