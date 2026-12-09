package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.studio.JournalEvent
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.plural
import io.github.linuxkernel44.mixledger.ui.util.relativeTime
import io.github.linuxkernel44.mixledger.ui.util.shortAge
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DashboardScreen(pad: PaddingValues, username: String) {
    val env = LocalStudio.current
    val c = MixTheme.colors
    val dash = rememberResource("dashboard") { env.repo.dashboard() }
    val decisions = rememberResource("decisions") { env.repo.journal("decision", "").take(5) }
    val activity = rememberResource("activity") { env.repo.journal(null, "").take(6) }

    Page(pad) {
        Loaded(dash) { d ->
            val needs = buildNeeds(d, decisions.value.orEmpty())
            val who = username.replaceFirstChar { it.uppercase() }
            Section(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US))) {
                MxText("${greeting(LocalTime.now().hour)}, $who.", style = MixTheme.type.display)
                MxText(needsLead(needs.size), color = c.body)
            }
            Section("Needs you") {
                if (needs.isEmpty()) Muted("You are all caught up.") else FlushCard {
                    needs.forEachIndexed { i, n ->
                        ListRow(n.title, sub = n.sub, first = i == 0, onClick = { env.push(n.route) }, trailing = null)
                    }
                }
                if (d.changes.isNotEmpty()) MxButton("Mark file changes as seen", { env.run(block = { env.repo.markChangesSeen() }) }, style = MxButtonStyle.Ghost, small = true)
            }
            Section("In progress") {
                if (d.progress.isEmpty()) Muted("Add a project to get started.") else d.progress.forEach { p ->
                    val counts = p.counts()
                    MxCard(Modifier.tapCard { env.push(Route.Project(p.id)) }) {
                        MxText(p.name, style = MixTheme.type.bodyStrong)
                        StatusBar(counts)
                        Muted(listOf(legend(counts), plural(p.songs, "song")).filter { it.isNotEmpty() }.joinToString(" · "))
                    }
                }
            }
            Section("Waiting on clients") {
                if (d.awaitingClient.isEmpty()) Muted("Nothing is waiting on a client.") else FlushCard {
                    d.awaitingClient.forEachIndexed { i, x ->
                        ListRow(x.name, sub = x.project, first = i == 0, onClick = { env.push(Route.Song(x.id)) }, trailing = { Muted(shortAge(x.statusChangedAt)) })
                    }
                }
            }
            Section("Latest activity") {
                val events = activity.value.orEmpty()
                if (events.isEmpty()) Muted("No activity yet.") else FlushCard {
                    events.forEachIndexed { i, e -> EventRow(e, first = i == 0) }
                }
                MxButton("Open the full journal", { env.push(Route.Journal) }, style = MxButtonStyle.Ghost, small = true)
            }
        }
    }
}

@Composable
fun EventRow(e: JournalEvent, first: Boolean) {
    val env = LocalStudio.current
    val c = MixTheme.colors
    val route = e.songId?.let { Route.Song(it) } ?: e.projectId?.let { Route.Project(it) }
    ListRow(
        title = "${e.who} ${e.text}",
        sub = listOfNotNull(relativeTime(e.at), e.detail?.takeIf { it.isNotBlank() }?.let { "“$it”" }).joinToString(" · "),
        first = first,
        onClick = route?.let { r -> { env.push(r) } },
        trailing = { Box(Modifier.size(8.dp).background(when (e.tone) { "good" -> c.good; "accent" -> c.accent; else -> c.rest }, CircleShape)) },
    )
}
