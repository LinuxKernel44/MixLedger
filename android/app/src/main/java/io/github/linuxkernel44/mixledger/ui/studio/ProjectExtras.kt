package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.studio.DeliveryDto
import io.github.linuxkernel44.mixledger.data.studio.LinkDto
import io.github.linuxkernel44.mixledger.data.studio.NewDelivery
import io.github.linuxkernel44.mixledger.data.studio.NewDeliveryItem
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
import io.github.linuxkernel44.mixledger.ui.util.plural
import io.github.linuxkernel44.mixledger.ui.util.relativeTime
import io.github.linuxkernel44.mixledger.ui.util.sizeLabel

// ---- client links ------------------------------------------------------------------------------------------------

fun linkState(l: LinkDto): String = when {
    l.revoked -> "turned off"
    l.expired -> "expired"
    else -> (l.lastUsedAt?.let { "last opened ${relativeTime(it)}" } ?: "not opened yet") +
        " · ${plural(l.visitors, "visitor")}" + (l.expiresAt?.let { " · expires ${dateLabel(it)}" } ?: "")
}

@Composable
fun LinksSection(projectId: Long) {
    val env = LocalStudio.current
    val links = rememberResource("links", projectId) { env.repo.links(projectId) }
    var label by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableStateOf(30) } // 0 = never

    Section("Client links") {
        Muted("One private link per person. Clients need no account: they open the link, listen and comment.")
        val list = links.value.orEmpty()
        if (list.isNotEmpty()) FlushCard {
            list.forEachIndexed { i, l ->
                ListRow(l.label, sub = linkState(l), first = i == 0, trailing = {}, below = { LinkActions(l) })
            }
        }
        MxCard {
            Eyebrow("New client link")
            MxTextField(label, { label = it }, placeholder = "Who is it for? (e.g. Nora)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpiryChoices.forEach { (name, d) -> MxChip("Expires: $name".takeIf { d != null } ?: "Never expires", days == (d ?: 0), { days = d ?: 0 }) }
            }
            MxButton("Create link", {
                val name = label.trim()
                if (name.isEmpty()) env.toast("Enter who this link is for.")
                else env.scope.launchCatching(env) {
                    val url = env.repo.createLink(projectId, name, days.takeIf { it > 0 })
                    env.copy("Client link", url)
                    env.toast("Link created and copied.")
                    label = ""
                    env.refresh()
                }
            }, icon = MxIcons.Link)
        }
    }
}

@Composable
private fun LinkActions(l: LinkDto) {
    val env = LocalStudio.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (l.active) MxButton("Copy link", { env.copy("Client link", l.url); env.toast("Link copied.") }, style = MxButtonStyle.Ghost, small = true)
        if (l.active) MxButton("Turn off", {
            env.confirm(Confirm("Turn this link off?", "It stops working immediately. You can create a new one later.", "Turn off") { env.run(block = { env.repo.revokeLink(l.id) }) })
        }, style = MxButtonStyle.Ghost, small = true)
        MxButton("Delete", {
            env.confirm(Confirm("Delete this link?", "This also deletes its visitors' names, comments and approvals. This cannot be undone.", "Delete") { env.run(block = { env.repo.deleteLink(l.id) }) })
        }, style = MxButtonStyle.Ghost, small = true)
    }
}

// ---- visitors ----------------------------------------------------------------------------------------------------

@Composable
fun VisitorsSection(projectId: Long) {
    val env = LocalStudio.current
    val visitors = rememberResource("visitors", projectId) { env.repo.visitors(projectId) }
    Section("Visitors") {
        val list = visitors.value.orEmpty()
        if (list.isEmpty()) Muted("Nobody has opened a client link yet.") else FlushCard {
            list.forEachIndexed { i, v ->
                ListRow(
                    v.displayName,
                    sub = "${v.link} · ${plural(v.comments, "comment")} · last seen ${relativeTime(v.lastSeenAt)}",
                    first = i == 0,
                    trailing = {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        MxButton("Export", {
                            env.run(block = {
                                val text = env.repo.exportVisitor(v.id)
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                                    .setType("text/plain").putExtra(android.content.Intent.EXTRA_SUBJECT, "Data for ${v.displayName}").putExtra(android.content.Intent.EXTRA_TEXT, text)
                                context.startActivity(android.content.Intent.createChooser(send, "Share data export").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            })
                        }, style = MxButtonStyle.Ghost, small = true)
                        MxButton("Erase", {
                            env.confirm(Confirm("Erase ${v.displayName}?", "Deletes this visitor's name, comments and approvals. Use it to answer a data deletion request.", "Erase") { env.run(block = { env.repo.deleteVisitor(v.id) }) })
                        }, style = MxButtonStyle.Ghost, small = true)
                    },
                )
            }
        }
    }
}

// ---- final delivery ----------------------------------------------------------------------------------------------

fun deliveryState(d: DeliveryDto): String = when (d.status) {
    "waiting" -> "not opened yet"
    "opened" -> "opened ${relativeTime(d.lastOpenedAt)} · ${plural(d.downloads, "download")}"
    "revoked" -> "turned off"
    else -> "expired"
}

@Composable
fun DeliverySection(projectId: Long) {
    val env = LocalStudio.current
    val list = rememberResource("deliveries", projectId) { env.repo.deliveries(projectId) }
    val candidates = rememberResource("deliverables", projectId) { env.repo.deliverables(projectId) }

    Section("Final delivery") {
        Muted("Give each client their own link with the approved mixes, plus any other files from the project folder. Files stay in your Dropbox; the client gets short-lived private download links.")
        val deliveries = list.value.orEmpty()
        if (deliveries.isNotEmpty()) FlushCard {
            deliveries.forEachIndexed { i, d ->
                ListRow(d.label, sub = "${plural(d.items.size, "file")} · ${deliveryState(d)}", first = i == 0, trailing = {}, below = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (d.url != null) MxButton("Copy link", { env.copy("Delivery link", d.url); env.toast("Delivery link copied.") }, style = MxButtonStyle.Ghost, small = true)
                        if (d.url != null) MxButton("Turn off", {
                            env.confirm(Confirm("Turn this delivery off?", "The link stops working immediately.", "Turn off") { env.run(block = { env.repo.revokeDelivery(d.id) }) })
                        }, style = MxButtonStyle.Ghost, small = true)
                        MxButton("Delete", {
                            env.confirm(Confirm("Delete this delivery record?", "The link stops working and its history is removed.", "Delete") { env.run(block = { env.repo.deleteDelivery(d.id) }) })
                        }, style = MxButtonStyle.Ghost, small = true)
                    }
                })
            }
        }
        candidates.value?.let { DeliveryBuilder(projectId, it) }
    }
}

@Composable
private fun DeliveryBuilder(projectId: Long, cand: io.github.linuxkernel44.mixledger.data.studio.Deliverables) {
    val env = LocalStudio.current
    val pickedMixes = remember(cand) { mutableStateListOf<Long>().apply { addAll(cand.approved.map { it.versionId }) } }
    val pickedFiles = remember(cand) { mutableStateListOf<Long>() }
    var filter by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableStateOf(30) }
    val shown = cand.files.filter { filter.isBlank() || it.path.contains(filter.trim(), ignoreCase = true) }.take(60)

    MxCard {
        MxText("Prepare a delivery", style = MixTheme.type.name)
        Eyebrow("Approved mixes")
        if (cand.approved.isEmpty()) Muted("No approved songs yet. You can still send other files.") else FlushCardInline {
            cand.approved.forEachIndexed { i, a ->
                CheckRow(a.song, "v${a.versionNo}" + (a.label?.let { " · $it" } ?: "") + " · ${sizeLabel(a.size)}", a.versionId in pickedMixes, {
                    if (a.versionId in pickedMixes) pickedMixes.remove(a.versionId) else pickedMixes.add(a.versionId)
                }, first = i == 0)
            }
        }
        Eyebrow("Other files from the project")
        MxTextField(filter, { filter = it }, placeholder = "Filter other project files")
        if (shown.isEmpty()) Muted("No matching files.") else FlushCardInline {
            shown.forEachIndexed { i, f ->
                CheckRow(f.path.split("/").takeLast(2).joinToString(" / "), sizeLabel(f.size), f.id in pickedFiles, {
                    if (f.id in pickedFiles) pickedFiles.remove(f.id) else pickedFiles.add(f.id)
                }, first = i == 0)
            }
        }
        MxTextField(label, { label = it }, label = "Recipient", placeholder = "Who is this for? (e.g. Nora)")
        MxTextField(message, { message = it }, label = "Message", placeholder = "Optional message shown on the page", singleLine = false, minLines = 2)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExpiryChoices.forEach { (name, d) -> MxChip(if (d != null) "Expires: $name" else "Never expires", days == (d ?: 0), { days = d ?: 0 }) }
        }
        MxButton("Create delivery", {
            val items = pickedMixes.map { NewDeliveryItem(versionId = it) } + pickedFiles.map { NewDeliveryItem(fileId = it) }
            when {
                label.isBlank() -> env.toast("Enter who this delivery is for.")
                items.isEmpty() -> env.toast("Pick at least one file.")
                else -> env.scope.launchCatching(env) {
                    val url = env.repo.createDelivery(projectId, NewDelivery(label.trim(), message.trim(), days.takeIf { it > 0 }, items))
                    env.copy("Delivery link", url)
                    env.toast("Delivery link created and copied.")
                    label = ""; message = ""; pickedFiles.clear()
                    env.refresh()
                }
            }
        }, icon = MxIcons.Download)
    }
}
