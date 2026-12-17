package io.github.linuxkernel44.mixledger.studio

import io.github.linuxkernel44.mixledger.data.studio.DemoStudioRepository
import io.github.linuxkernel44.mixledger.data.studio.NewDelivery
import io.github.linuxkernel44.mixledger.data.studio.NewDeliveryItem
import io.github.linuxkernel44.mixledger.data.studio.SongStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoStudioRepositoryTest {
    private val repo = DemoStudioRepository()

    @Test fun `the dashboard has something in every section`() = runBlocking {
        val d = repo.dashboard()
        assertTrue(d.progress.size >= 2); assertTrue(d.nextUp.isNotEmpty()); assertTrue(d.awaitingClient.isNotEmpty()); assertTrue(d.changes.isNotEmpty())
        assertEquals("revision", d.nextUp.first().status) // changes requested come first
    }

    @Test fun `changing a status moves the song between dashboard sections`() = runBlocking {
        val awaiting = repo.dashboard().awaitingClient.first()
        repo.setSongStatus(awaiting.id, SongStatus.Approved)
        assertFalse(repo.dashboard().awaitingClient.any { it.id == awaiting.id })
        assertEquals("approved", repo.song(awaiting.id).status)
    }

    @Test fun `sending a version to the client puts the song in review`() = runBlocking {
        repo.setSongStatus(14, SongStatus.Mixing)
        val v = repo.versions(12).first()
        repo.publishVersion(v.id, false)
        assertFalse(repo.versions(12).first().published)
        repo.publishVersion(v.id, true)
        assertEquals("in_review", repo.song(12).status)
    }

    @Test fun `a client's decision can be answered and the client reads the answer`() = runBlocking {
        val v = repo.versions(12).last()
        val decision = v.approvals.single()
        repo.answerDecision(v.id, decision.id, " Rounder in v3 ")
        val answer = repo.versions(12).last().comments.last { it.engineer }
        assertEquals(decision.id, answer.approvalId); assertEquals("Rounder in v3", answer.body); assertEquals(0.0, answer.at, 0.0)
    }

    @Test fun `replies keep the time of the comment they answer`() = runBlocking {
        val v = repo.versions(11).last()
        val root = v.comments.first { !it.engineer && it.parentId == null }
        repo.reply(v.id, root.id, 0.0, " Done ")
        val reply = repo.versions(11).last().comments.last { it.engineer }
        assertEquals(root.id, reply.parentId); assertEquals(root.at, reply.at, 0.0); assertEquals("Done", reply.body)
        repo.resolveComment(root.id, true)
        assertTrue(repo.versions(11).last().comments.first { it.id == root.id }.resolved)
    }

    @Test fun `checklist items can be added, ticked and removed`() = runBlocking {
        repo.addChecklistItem(14, "Print the stems")
        val item = repo.song(14).checklist.last()
        assertEquals("Print the stems", item.label)
        repo.setChecklistDone(item.id, true)
        assertTrue(repo.song(14).checklist.last().done)
        repo.deleteChecklistItem(item.id)
        assertFalse(repo.song(14).checklist.any { it.id == item.id })
    }

    @Test fun `archiving and restoring a project`() = runBlocking {
        repo.archiveProject(2, true)
        assertFalse(repo.projects().any { it.id == 2L }); assertTrue(repo.archivedProjects().any { it.id == 2L })
        repo.holdProject(2, true)
        assertTrue(repo.archivedProjects().first { it.id == 2L }.hold)
        repo.archiveProject(2, false)
        assertTrue(repo.projects().any { it.id == 2L })
    }

    @Test fun `links can be listed across projects, renamed, extended, turned off and back on`() = runBlocking {
        val all = repo.allLinks()
        assertTrue(all.map { it.projectId }.toSet().size > 1)
        val nora = all.first { it.label == "Nora" }
        repo.revokeLink(nora.id)
        repo.restoreLink(nora.id)
        assertTrue(repo.links(nora.projectId).first { it.id == nora.id }.active)
        val renamed = repo.updateLink(nora.id, "  Nora M.  ", 90, neverExpires = false)
        assertEquals("Nora M.", renamed.label)
        assertNotNull(renamed.expiresAt)
        assertNull(repo.updateLink(nora.id, null, null, neverExpires = true).expiresAt)
        assertEquals(nora.url, repo.links(nora.projectId).first { it.id == nora.id }.url)
        assertTrue(runCatching { repo.updateLink(nora.id, "   ", null, false) }.isFailure)
    }

    @Test fun `a link can open several projects or all of them, and the projects can change`() = runBlocking {
        val url = repo.createLinkFor("Jérémie", 30, listOf(1, 2), allProjects = false)
        val made = repo.allLinks().first { it.url == url }
        assertEquals(listOf(1L, 2L), made.projects.map { it.id }.sorted()); assertTrue(made.severalProjects)
        assertTrue(repo.links(2).any { it.id == made.id } && repo.links(1).any { it.id == made.id })

        val everyone = repo.updateLink(made.id, null, null, false, allProjects = true)
        assertTrue(everyone.allProjects); assertEquals("All projects", everyone.project)
        assertTrue(repo.links(2).any { it.id == made.id })  // an all-projects link shows in every project

        val narrowed = repo.updateLink(made.id, null, null, false, projectIds = listOf(2))
        assertFalse(narrowed.allProjects); assertEquals(listOf(2L), narrowed.projects.map { it.id })
        assertEquals(made.url, narrowed.url)  // the URL never changes
        assertTrue(repo.links(1).none { it.id == made.id })
        assertTrue(runCatching { repo.updateLink(made.id, null, null, false, projectIds = emptyList()) }.isFailure)
        assertTrue(runCatching { repo.createLinkFor("x", null, emptyList(), allProjects = false) }.isFailure)
    }

    @Test fun `links and deliveries can be created and turned off, and only manual songs are deletable`() = runBlocking {
        val url = repo.createLink(1, "Sam", 7)
        assertTrue(url.startsWith("https://"))
        val link = repo.links(1).first { it.label == "Sam" }
        assertNotNull(link.expiresAt); assertTrue(link.active)
        repo.revokeLink(link.id)
        assertFalse(repo.links(1).first { it.id == link.id }.active)

        repo.createDelivery(1, NewDelivery("Sam", "", null, listOf(NewDeliveryItem(versionId = 120))))
        val delivery = repo.deliveries(1).first { it.label == "Sam" }
        assertEquals("waiting", delivery.status)
        repo.revokeDelivery(delivery.id)
        assertEquals("revoked", repo.deliveries(1).first { it.id == delivery.id }.status)

        repo.addSong(1, "Bonus")
        val manual = repo.project(1).songs.first { it.name == "Bonus" }
        repo.deleteSong(manual.id); assertFalse(repo.project(1).songs.any { it.id == manual.id })
        repo.deleteSong(11); assertTrue(repo.project(1).songs.any { it.id == 11L }) // detected songs stay
    }

    @Test fun `search and journal filters`() = runBlocking {
        assertTrue(repo.search("night").any { it.type == "Project" } && repo.search("night").any { it.type == "Song" })
        assertTrue(repo.search("n").isEmpty())
        assertTrue(repo.search("bass").any { it.type == "Comment" })
        assertTrue(repo.journal("decision", "").all { it.kind == "decision" })
        assertTrue(repo.journal(null, "glass").isNotEmpty())
        assertEquals(2, repo.notifications().unread)
        val one = repo.notifications().items.first { it.unread }
        repo.markNotificationRead(one.id)
        assertEquals(1, repo.notifications().unread)
        assertFalse(repo.notifications().items.first { it.id == one.id }.unread)
        repo.markNotificationsRead()
        assertEquals(0, repo.notifications().unread)
    }
}
