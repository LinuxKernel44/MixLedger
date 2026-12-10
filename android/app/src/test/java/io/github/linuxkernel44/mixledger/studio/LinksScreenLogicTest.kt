package io.github.linuxkernel44.mixledger.studio

import io.github.linuxkernel44.mixledger.data.studio.LinkDto
import io.github.linuxkernel44.mixledger.ui.studio.KEEP_EXPIRY
import io.github.linuxkernel44.mixledger.data.studio.LinkProject
import io.github.linuxkernel44.mixledger.ui.studio.LinkFilter
import io.github.linuxkernel44.mixledger.ui.studio.ScopeChoice
import io.github.linuxkernel44.mixledger.ui.studio.linkEdit
import io.github.linuxkernel44.mixledger.ui.studio.shareMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksScreenLogicTest {
    private fun link(id: Long, label: String = "L$id", revoked: Boolean = false, expired: Boolean = false, used: String? = null) =
        LinkDto(id, label, "https://x.example/p/t$id", revoked = revoked, expired = expired, lastUsedAt = used)

    private val links = listOf(
        link(1, used = "2026-12-01T10:00:00Z"),
        link(2),
        link(3, revoked = true),
        link(4, expired = true),
        link(5, revoked = true, expired = true, used = "2026-11-01T10:00:00Z"),
    )

    private fun ids(f: LinkFilter) = links.filter(f::matches).map { it.id }

    @Test fun `the filters split links by what they do now`() {
        assertEquals(listOf(1L, 2, 3, 4, 5), ids(LinkFilter.All))
        assertEquals(listOf(1L, 2), ids(LinkFilter.Active))
        assertEquals(listOf(2L), ids(LinkFilter.NotOpened))
        assertEquals(listOf(3L, 4, 5), ids(LinkFilter.Inactive))
    }

    @Test fun `the shared message names the person and carries the link`() {
        val m = shareMessage(" Nora ", "https://x.example/p/abc")
        assertTrue(m.startsWith("Hi Nora, "))
        assertTrue(m.endsWith("https://x.example/p/abc"))
        assertTrue(shareMessage("  ", "u").startsWith("Hi there, "))
    }

    @Test fun `editing sends only what changed`() {
        val l = link(1, "Nora")
        assertTrue(linkEdit(l, "Nora", KEEP_EXPIRY).isNoop)
        assertTrue(linkEdit(l, " Nora ", KEEP_EXPIRY).isNoop)
        val renamed = linkEdit(l, "Nora M.", KEEP_EXPIRY)
        assertEquals("Nora M.", renamed.label); assertNull(renamed.expiresDays); assertFalse(renamed.neverExpires)
        val days = linkEdit(l, "Nora", 30)
        assertNull(days.label); assertEquals(30, days.expiresDays); assertFalse(days.neverExpires)
        val never = linkEdit(l, "Nora", 0)
        assertNull(never.expiresDays); assertTrue(never.neverExpires)
    }

    private fun scoped(vararg ids: Long, all: Boolean = false) =
        link(1, "Jérémie").copy(allProjects = all, projects = ids.map { LinkProject(it, "P$it") })

    @Test fun `tapping projects builds the scope and never leaves it empty`() {
        var c = ScopeChoice(setOf(1), false)
        c = c.toggle(2); assertEquals(setOf(1L, 2L), c.ids)
        c = c.toggle(1); assertEquals(setOf(2L), c.ids)
        assertEquals(setOf(2L), c.toggle(2).ids)  // the last project stays
        c = c.toggleAll(); assertTrue(c.all)
        c = c.toggle(3); assertFalse(c.all); assertEquals(setOf(3L), c.ids)  // from "all", a project narrows to it
        assertEquals("Every project, including the ones you add later", ScopeChoice(setOf(1), true).summary(emptyMap()))
        assertEquals("2 projects", ScopeChoice(setOf(1, 2), false).summary(emptyMap()))
        assertEquals("Lives", ScopeChoice(setOf(1), false).summary(mapOf(1L to "Lives")))
    }

    @Test fun `editing the scope sends it only when it changed`() {
        val one = scoped(1)
        assertTrue(linkEdit(one, "Jérémie", KEEP_EXPIRY).isNoop)  // untouched scope: nothing to send
        assertTrue(linkEdit(one, "Jérémie", KEEP_EXPIRY, ScopeChoice(setOf(1), false)).isNoop)
        val more = linkEdit(one, "Jérémie", KEEP_EXPIRY, ScopeChoice(setOf(1, 2), false))
        assertEquals(listOf(1L, 2L), more.projectIds); assertNull(more.allProjects)
        val everything = linkEdit(one, "Jérémie", KEEP_EXPIRY, ScopeChoice(setOf(1), true))
        assertNull(everything.projectIds); assertEquals(true, everything.allProjects)
        val all = scoped(1, all = true)
        assertTrue(linkEdit(all, "Jérémie", KEEP_EXPIRY).isNoop)
        val back = linkEdit(all, "Jérémie", KEEP_EXPIRY, ScopeChoice(setOf(2), false))
        assertEquals(listOf(2L), back.projectIds)  // leaving "all" names the projects explicitly
    }
}
