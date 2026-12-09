package io.github.linuxkernel44.mixledger.studio

import io.github.linuxkernel44.mixledger.data.studio.DemoStudioRepository
import io.github.linuxkernel44.mixledger.data.studio.NotificationDto
import io.github.linuxkernel44.mixledger.notify.NotificationPlanner
import io.github.linuxkernel44.mixledger.ui.studio.formatBytes
import io.github.linuxkernel44.mixledger.ui.studio.parseChecklist
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPlannerTest {
    private fun n(id: Long, count: Int = 1, unread: Boolean = true) = NotificationDto(id, "comment", "Title $id", "Body", count = count, unread = unread)

    @Test fun `the first check announces nothing, so installing never floods the phone`() {
        assertEquals(emptyList<NotificationDto>(), NotificationPlanner.news(listOf(n(1), n(2)), seen = null))
        assertEquals(setOf("1:1", "2:1"), NotificationPlanner.remember(listOf(n(1), n(2)), null))
    }

    @Test fun `only unread items not announced before are news, oldest first`() {
        val seen = setOf("1:1")
        val news = NotificationPlanner.news(listOf(n(3), n(2), n(1), n(0, unread = false)), seen)
        assertEquals(listOf(2L, 3L), news.map { it.id })
    }

    @Test fun `a notification that grows is announced again`() {
        val seen = setOf("5:1")
        assertEquals(listOf(5L), NotificationPlanner.news(listOf(n(5, count = 3)), seen).map { it.id })
        assertEquals(emptyList<NotificationDto>(), NotificationPlanner.news(listOf(n(5)), seen))
    }

    @Test fun `memory is capped and keeps the newest`() {
        val many = (1L..400L).map { n(it) }
        val kept = NotificationPlanner.remember(many, emptySet())
        assertEquals(300, kept.size)
        assertTrue("400:1" in kept && "1:1" !in kept)
    }
}

class SettingsHelpersTest {
    @Test fun `checklist text becomes clean items`() {
        assertEquals(listOf("A", "B"), parseChecklist("  A \n\n B\n   \n"))
        assertEquals(30, parseChecklist((1..50).joinToString("\n") { "item $it" }).size)
        assertEquals(120, parseChecklist("x".repeat(300)).single().length)
    }

    @Test fun `sizes read naturally`() {
        assertEquals("0 KB", formatBytes(0))
        assertEquals("512 KB", formatBytes(512 * 1024))
        assertEquals("300 MB", formatBytes(300L * 1024 * 1024))
        assertEquals("1.5 GB", formatBytes(1536L * 1024 * 1024))
    }

    @Test fun `the demo keeps settings in memory and trims them like the server`() = runBlocking {
        val repo = DemoStudioRepository()
        assertEquals("new@x.example", repo.setPrivacyContact(" new@x.example "))
        assertEquals("new@x.example", repo.privacyContact())
        assertEquals(listOf("One", "Two"), repo.setChecklistTemplate(listOf(" One ", "", "Two")))
        assertEquals(listOf("One", "Two"), repo.checklistTemplate())
        assertTrue(repo.exportVisitor(repo.visitors(1).first().id).contains("display_name"))
    }
}
