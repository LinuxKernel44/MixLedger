package io.github.linuxkernel44.mixledger.ui.studio

import io.github.linuxkernel44.mixledger.data.studio.Dashboard
import io.github.linuxkernel44.mixledger.data.studio.JournalEvent
import io.github.linuxkernel44.mixledger.data.studio.SongStatus
import io.github.linuxkernel44.mixledger.ui.util.parseInstant
import io.github.linuxkernel44.mixledger.ui.util.plural
import io.github.linuxkernel44.mixledger.ui.util.relativeTime
import io.github.linuxkernel44.mixledger.ui.util.shortAge
import java.time.Duration
import java.time.Instant

enum class NeedTone { Good, Accent, Ink }

/** One line of the dashboard's "Needs you" list. */
data class Need(val tone: NeedTone, val title: String, val sub: String, val route: Route)

/**
 * What needs the engineer, in the web's order: recent client decisions, then songs waiting on the engineer
 * (changes requested first), then unseen file changes.
 */
fun buildNeeds(d: Dashboard, decisions: List<JournalEvent>, now: Instant = Instant.now()): List<Need> {
    val fresh = decisions.filter { e -> parseInstant(e.at)?.let { Duration.between(it, now) < Duration.ofDays(7) } == true && e.songId != null }
    return buildList {
        fresh.forEach { e ->
            add(
                Need(
                    if (e.tone == "accent") NeedTone.Accent else NeedTone.Good,
                    "${e.who} ${e.text}",
                    "${e.project} · ${relativeTime(e.at, now)}" + (e.detail?.takeIf { it.isNotBlank() }?.let { " · “$it”" } ?: ""),
                    Route.Song(e.songId!!),
                ),
            )
        }
        d.nextUp.forEach { s ->
            val revision = s.status == SongStatus.Revision.wire
            add(
                Need(
                    if (revision) NeedTone.Accent else NeedTone.Ink,
                    (if (revision) "Changes requested" else "Ready to mix") + " · ${s.name}",
                    "${s.project} · since ${shortAge(s.statusChangedAt, now)}",
                    Route.Song(s.id),
                ),
            )
        }
        d.changes.forEach { c ->
            val n = c.added + c.modified + c.deleted
            add(
                Need(
                    NeedTone.Good,
                    "${plural(n, "change")} in ${c.project}",
                    "${c.added} new · ${c.modified} modified · ${c.deleted} removed · ${relativeTime(c.latest, now)}",
                    Route.Project(c.projectId),
                ),
            )
        }
    }
}

fun greeting(hour: Int) = when {
    hour < 12 -> "Good morning"
    hour < 18 -> "Good afternoon"
    else -> "Good evening"
}

fun needsLead(count: Int) = when (count) {
    0 -> "Nothing needs you right now. Everything is on track."
    1 -> "1 thing needs you. Everything else is on track."
    else -> "$count things need you. Everything else is on track."
}
