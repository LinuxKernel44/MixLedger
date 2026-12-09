package io.github.linuxkernel44.mixledger.studio

import io.github.linuxkernel44.mixledger.data.studio.Awaiting
import io.github.linuxkernel44.mixledger.data.studio.ChangeGroup
import io.github.linuxkernel44.mixledger.data.studio.Dashboard
import io.github.linuxkernel44.mixledger.data.studio.JournalEvent
import io.github.linuxkernel44.mixledger.data.studio.NextUp
import io.github.linuxkernel44.mixledger.ui.studio.NeedTone
import io.github.linuxkernel44.mixledger.ui.studio.Route
import io.github.linuxkernel44.mixledger.ui.studio.buildNeeds
import io.github.linuxkernel44.mixledger.ui.studio.greeting
import io.github.linuxkernel44.mixledger.ui.studio.needsLead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class NeedsTest {
    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private fun ago(h: Long) = now.minusSeconds(h * 3600).toString()

    @Test fun `needs come in the web's order and tones`() {
        val d = Dashboard(
            changes = listOf(ChangeGroup(2, "Wolves", 3, 2, 1, 0, ago(9))),
            nextUp = listOf(NextUp(12, "Glass Houses", "revision", ago(30), "Nora EP"), NextUp(21, "Hollow Crown", "mixing", ago(9), "Wolves")),
            awaitingClient = listOf(Awaiting(11, "Night Drive", ago(20), "Nora EP")),
        )
        val decisions = listOf(
            JournalEvent("decision", ago(3), "Nora", "requested changes on Glass Houses v2", "Too bright", "accent", "Nora EP", 1, "Glass Houses", 12),
            JournalEvent("decision", ago(24 * 9), "Nora", "approved Old Song v1", null, "good", "Nora EP", 1, "Old Song", 9),
        )
        val needs = buildNeeds(d, decisions, now)
        assertEquals(4, needs.size) // the 9-day-old decision is dropped
        assertEquals(NeedTone.Accent, needs[0].tone)
        assertEquals("Nora requested changes on Glass Houses v2", needs[0].title)
        assertEquals("Nora EP · 3 h ago · “Too bright”", needs[0].sub)
        assertEquals(Route.Song(12), needs[0].route)
        assertEquals("Changes requested · Glass Houses".replace("·", "·"), needs[1].title)
        assertEquals(NeedTone.Accent, needs[1].tone)
        assertEquals("Ready to mix · Hollow Crown", needs[2].title)
        assertEquals(NeedTone.Ink, needs[2].tone)
        assertEquals("3 changes in Wolves", needs[3].title)
        assertEquals(Route.Project(2), needs[3].route)
    }

    @Test fun `nothing needed`() {
        assertEquals(0, buildNeeds(Dashboard(), emptyList(), now).size)
        assertEquals("Nothing needs you right now. Everything is on track.", needsLead(0))
        assertEquals("1 thing needs you. Everything else is on track.", needsLead(1))
        assertEquals("3 things need you. Everything else is on track.", needsLead(3))
    }

    @Test fun `greetings`() {
        assertEquals("Good morning", greeting(8)); assertEquals("Good afternoon", greeting(12)); assertEquals("Good evening", greeting(19))
    }

    @Test fun `routes survive a round trip through their saved text`() {
        listOf(Route.Project(3), Route.Song(77), Route.Journal, Route.Search).forEach { assertEquals(it, Route.decode(it.encode())) }
        assertNull(Route.decode("nonsense")); assertNull(Route.decode("song:abc"))
    }
}
