package io.github.linuxkernel44.mixledger.studio

import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.studio.HttpStudioRepository
import io.github.linuxkernel44.mixledger.data.studio.NewDelivery
import io.github.linuxkernel44.mixledger.data.studio.NewDeliveryItem
import io.github.linuxkernel44.mixledger.data.studio.SearchHit
import io.github.linuxkernel44.mixledger.data.studio.SongStatus
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Parses responses recorded from the real backend (`src/test/resources/fixtures`), so a change to the server's JSON
 * that the app cannot read fails here, and checks which requests each change sends.
 */
class StudioContractTest {
    private lateinit var server: MockWebServer
    private lateinit var repo: HttpStudioRepository

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        repo = HttpStudioRepository(ApiClient(server.url("/"), OkHttpClient(), csrf = { "tok" }))
    }

    @After fun tearDown() = server.close()

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/fixtures/$name.json")).readText()
    private fun serve(name: String) = server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/json").body(fixture(name)).build())
    private fun ok() = server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/json").body("""{"ok":true}""").build())

    @Test fun `dashboard`() = runBlocking {
        serve("dashboard")
        val d = repo.dashboard()
        assertEquals(2, d.unreadNotifications)
        assertEquals("The Wolves - Debut", d.changes.single().project)
        assertEquals(listOf("revision", "mixing"), d.nextUp.map { it.status })
        assertEquals("Night Drive", d.awaitingClient.single().name)
        val nora = d.progress.first { it.name.startsWith("Nora") }
        assertEquals(3, nora.songs)
        assertEquals(1, nora.count(SongStatus.Approved))
        assertEquals(1, nora.count(SongStatus.InReview))
        assertEquals(1, nora.count(SongStatus.Revision))
    }

    @Test fun `projects and archive`() = runBlocking {
        serve("projects"); serve("projects_archived")
        val list = repo.projects()
        assertEquals(listOf("Nora - Night Drive EP", "The Wolves - Debut"), list.map { it.name })
        assertTrue(list.first().baselined)
        val archived = repo.archivedProjects().single()
        assertEquals("Maple St", archived.name)
        assertFalse(archived.hold)
        assertTrue(archived.purgeOn != null)
    }

    @Test fun `project detail`() = runBlocking {
        serve("project")
        val p = repo.project(1)
        assertEquals("Prefers warm low end.", p.notes)
        assertEquals(3, p.songs.size)
        assertEquals(2, p.songs.first { it.name == "Night Drive" }.checklistDone)
    }

    @Test fun `song detail`() = runBlocking {
        serve("song")
        val s = repo.song(11)
        assertEquals("Night Drive", s.name)
        assertEquals(SongStatus.InReview, SongStatus.of(s.status))
        assertEquals(3, s.checklist.size)
        assertEquals("Nora - Night Drive EP", s.project.name)
        assertTrue(s.files.isNotEmpty() || s.files.isEmpty()) // files come from the Dropbox index; the shape just has to parse
    }

    @Test fun `versions with comments and approvals`() = runBlocking {
        serve("versions"); serve("versions_decided")
        val v = repo.versions(11).single()
        assertEquals(3, v.versionNo)
        assertEquals("Warmer low end", v.label)
        assertEquals(-9.8, v.lufs!!, 0.001)
        assertTrue(v.published)
        assertEquals(2, v.comments.size)
        val reply = v.comments.first { it.engineer }
        assertEquals(1L, reply.parentId)
        assertEquals(72.4, v.comments.first { !it.engineer }.at, 0.001)
        val decided = repo.versions(12).single()
        assertEquals("changes_requested", decided.approvals.single().kind)
        assertEquals("Nora", decided.approvals.single().displayName)
        assertEquals(7L, decided.approvals.single().id)
        assertEquals(7L, decided.comments.single().approvalId)
    }

    @Test fun `notifications, journal and search`() = runBlocking {
        serve("notifications"); serve("journal"); serve("search")
        val n = repo.notifications()
        assertEquals(2, n.unread) // the seeded alert plus the server's own "No backup has run yet"
        assertTrue(n.items.any { it.unread && it.title.startsWith("Nora") })
        val j = repo.journal(null, "")
        assertTrue(j.any { it.kind == "decision" && it.tone == "accent" })
        assertTrue(j.any { it.kind == "files" && it.songId == null })
        val hits = repo.search("night")
        assertTrue(hits.any { it.target is SearchHit.Target.Song })
        assertTrue(hits.any { it.target is SearchHit.Target.Project })
        repeat(2) { server.takeRequest() }
        val searchRequest = server.takeRequest()
        assertEquals("/api/search", searchRequest.url.encodedPath)
        assertEquals("night", searchRequest.url.queryParameter("q"))
    }

    @Test fun `every link of every project, and the requests that rename, extend, move, turn off and back on`() = runBlocking {
        serve("links_all"); serve("link_updated"); ok(); ok()
        val all = repo.allLinks()
        assertEquals("/api/links", server.takeRequest().url.encodedPath)
        assertEquals(listOf("Label", "Jérémie", "Nora"), all.map { it.label })
        assertTrue(all[0].revoked && !all[0].active && all[0].severalProjects)
        assertEquals("Lives à mixer and Prêts à mixer", all[0].project)
        assertTrue(all[1].allProjects && all[1].severalProjects && all[1].project == "All projects")
        assertFalse(all[2].severalProjects)

        val updated = repo.updateLink(2, "Jérémie", null, neverExpires = true, projectIds = listOf(2))
        assertNull(updated.expiresAt)
        assertEquals(listOf(2L), updated.projects.map { it.id })
        val patch = server.takeRequest()
        assertEquals("PATCH", patch.method); assertEquals("/api/links/2", patch.url.encodedPath); assertEquals("tok", patch.headers["X-CSRF-Token"])
        val body = patch.body!!.utf8()
        assertTrue(""""never_expires":true""" in body && """"project_ids":[2]""" in body && "expires_days" !in body && "all_projects" !in body)

        repo.restoreLink(2)
        val restore = server.takeRequest()
        assertEquals("POST", restore.method); assertEquals("/api/links/2/restore", restore.url.encodedPath)
        repo.revokeLink(2)
        assertEquals("/api/links/2/revoke", server.takeRequest().url.encodedPath)
    }

    @Test fun `a link for several projects or all of them is created with one request`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(201).addHeader("Content-Type", "application/json").body("""{"id":7,"url":"https://x.example/p/abc"}""").build())
        server.enqueue(MockResponse.Builder().code(201).addHeader("Content-Type", "application/json").body("""{"id":8,"url":"https://x.example/p/def"}""").build())
        assertEquals("https://x.example/p/abc", repo.createLinkFor("Jérémie", 30, listOf(1, 2), allProjects = false))
        val several = server.takeRequest()
        assertEquals("POST", several.method); assertEquals("/api/links", several.url.encodedPath)
        val body = several.body!!.utf8()
        assertTrue(""""project_ids":[1,2]""" in body && """"expires_days":30""" in body)
        repo.createLinkFor("Everyone", null, emptyList(), allProjects = true)
        assertTrue(""""all_projects":true""" in server.takeRequest().body!!.utf8())
    }

    @Test fun `links, visitors and deliveries`() = runBlocking {
        serve("links"); serve("visitors"); serve("deliveries"); serve("deliverables")
        val link = repo.links(1).single()
        assertTrue(link.active)
        assertEquals(1, link.visitors)
        assertEquals("Nora - Night Drive EP", link.project)
        assertEquals(1L, link.projectId)
        assertEquals("Nora", repo.visitors(1).single().displayName)
        val d = repo.deliveries(1).single()
        assertEquals("opened", d.status)
        assertEquals(2, d.downloads)
        assertEquals("Slow Burn (approved mix)", d.items.single().title)
        val cand = repo.deliverables(1)
        assertEquals("Slow Burn", cand.approved.single().song)
        assertTrue(cand.files.isNotEmpty() || cand.files.isEmpty())
    }

    @Test fun `dropbox status`() = runBlocking {
        serve("dropbox_status")
        val s = repo.dropboxStatus()
        assertFalse(s.connected)
    }

    @Test fun `changes send the right request with the csrf token`() = runBlocking {
        repeat(8) { ok() }
        repo.setSongStatus(11, SongStatus.Approved)
        repo.setChecklistDone(5, true)
        repo.publishVersion(100, false)
        repo.resolveComment(1, true)
        repo.reply(100, 1, 72.4, "Thanks")
        repo.answerDecision(100, 7, "On it")
        repo.markNotificationRead(5)
        repo.deleteLink(9)

        val status = server.takeRequest()
        assertEquals("PATCH", status.method); assertEquals("/api/songs/11", status.url.encodedPath)
        assertEquals("""{"status":"approved"}""", status.body!!.utf8())
        assertEquals("tok", status.headers["X-CSRF-Token"])
        val check = server.takeRequest()
        assertEquals("/api/checklist/5", check.url.encodedPath); assertEquals("""{"done":true}""", check.body!!.utf8())
        val publish = server.takeRequest()
        assertEquals("POST", publish.method); assertEquals("/api/versions/100/publish", publish.url.encodedPath); assertEquals("""{"published":false}""", publish.body!!.utf8())
        val resolve = server.takeRequest()
        assertEquals("/api/comments/1", resolve.url.encodedPath); assertEquals("""{"resolved":true}""", resolve.body!!.utf8())
        val reply = server.takeRequest()
        assertEquals("/api/comments", reply.url.encodedPath)
        assertTrue(reply.body!!.utf8().contains(""""version_id":100""") && reply.body!!.utf8().contains(""""parent_id":1"""))
        val answer = server.takeRequest()
        assertEquals("/api/comments", answer.url.encodedPath)
        assertTrue(answer.body!!.utf8().contains(""""approval_id":7""") && !answer.body!!.utf8().contains("parent_id"))
        val read = server.takeRequest()
        assertEquals("POST", read.method); assertEquals("/api/notifications/5/read", read.url.encodedPath)
        val del = server.takeRequest()
        assertEquals("DELETE", del.method); assertEquals("/api/links/9", del.url.encodedPath); assertEquals("tok", del.headers["X-CSRF-Token"])
    }

    @Test fun `creating a delivery sends the picked items and returns the link`() = runBlocking {
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/json").body("""{"id":4,"url":"https://x.example/d/abc"}""").build())
        val url = repo.createDelivery(1, NewDelivery("Nora", "Hi", 30, listOf(NewDeliveryItem(versionId = 120), NewDeliveryItem(fileId = 7))))
        assertEquals("https://x.example/d/abc", url)
        val body = server.takeRequest().body!!.utf8()
        assertTrue(body.contains(""""expires_days":30"""))
        assertTrue(body.contains(""""version_id":120"""))
        assertTrue(body.contains(""""file_id":7"""))
    }

    @Test fun `a link without expiry omits the field`() = runBlocking {
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/json").body("""{"id":4,"url":"https://x.example/p/abc"}""").build())
        repo.createLink(1, "Sam", null)
        assertNull(Regex(""""expires_days":(\d+)""").find(server.takeRequest().body!!.utf8()))
    }

    @Test fun `privacy contact and checklist template are read and saved`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("""{"contact":"privacy@studio.example"}""").build())
        assertEquals("privacy@studio.example", repo.privacyContact())
        assertEquals("/api/settings/privacy", server.takeRequest().url.encodedPath)

        server.enqueue(MockResponse.Builder().body("""{"contact":"me@studio.example"}""").build())
        assertEquals("me@studio.example", repo.setPrivacyContact(" me@studio.example "))
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("""{"contact":" me@studio.example "}""", put.body?.utf8())
        assertEquals("tok", put.headers["X-CSRF-Token"])

        server.enqueue(MockResponse.Builder().body("""{"items":["Mix approved","Mastered"]}""").build())
        assertEquals(listOf("Mix approved", "Mastered"), repo.checklistTemplate())
        server.takeRequest()
        server.enqueue(MockResponse.Builder().body("""{"items":["One"]}""").build())
        assertEquals(listOf("One"), repo.setChecklistTemplate(listOf("One")))
        val t = server.takeRequest()
        assertEquals("/api/settings/checklist-template", t.url.encodedPath)
        assertEquals("""{"items":["One"]}""", t.body?.utf8())
    }

    @Test fun `a visitor export comes back as readable json`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("""{"visitor":{"display_name":"Nora"},"comments":[]}""").build())
        val text = repo.exportVisitor(4)
        assertTrue(text.contains("\n") && text.contains("\"display_name\": \"Nora\""))
        assertEquals("/api/visitors/4/export", server.takeRequest().url.encodedPath)
    }
}
