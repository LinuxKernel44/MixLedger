package io.github.linuxkernel44.mixledger.client

import io.github.linuxkernel44.mixledger.data.client.DemoClientRepository
import io.github.linuxkernel44.mixledger.data.client.DemoDeliveryRepository
import io.github.linuxkernel44.mixledger.data.client.HttpClientRepository
import io.github.linuxkernel44.mixledger.data.client.HttpDeliveryRepository
import io.github.linuxkernel44.mixledger.data.client.LinkKind
import io.github.linuxkernel44.mixledger.data.client.LinkResult
import io.github.linuxkernel44.mixledger.data.client.SavedLink
import io.github.linuxkernel44.mixledger.data.client.parseLink
import io.github.linuxkernel44.mixledger.data.client.downloadFileName
import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.player.SourceKind
import io.github.linuxkernel44.mixledger.data.secure.MemoryStore
import io.github.linuxkernel44.mixledger.data.session.SessionStore
import io.github.linuxkernel44.mixledger.data.studio.DemoStudioRepository
import io.github.linuxkernel44.mixledger.ui.client.safeFileName
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

private const val TOKEN = "skO4CKblBvU5kKZAf7rdAiQrpC13K5810E98jxSXtKI"

class LinkParsingTest {
    private fun ok(text: String, cleartext: Boolean = false) = (parseLink(text, cleartext) as LinkResult.Ok).link
    private fun bad(text: String, cleartext: Boolean = false) = (parseLink(text, cleartext) as LinkResult.Invalid).reason

    @Test fun `a project link gives the server and the token`() {
        val l = ok("https://mixledger.example.com/p/$TOKEN")
        assertEquals(LinkKind.Client, l.kind)
        assertEquals("https://mixledger.example.com/", l.server.toString())
        assertEquals(TOKEN, l.token)
    }

    @Test fun `a delivery link is recognised`() = assertEquals(LinkKind.Delivery, ok("https://mixledger.example.com/d/$TOKEN").kind)

    @Test fun `scheme, trailing slash, query and spaces around are tolerated`() {
        assertEquals(TOKEN, ok("  mixledger.example.com/p/$TOKEN/?utm=1#x \n").token)
        assertEquals("https://mixledger.example.com/", ok("mixledger.example.com/p/$TOKEN").server.toString())
    }

    @Test fun `a port is kept and cleartext needs the debug switch`() {
        assertEquals(8765, ok("http://10.0.2.2:8765/p/$TOKEN", cleartext = true).server.port)
        assertTrue(bad("http://mixledger.example.com/p/$TOKEN").contains("HTTPS"))
    }

    @Test fun `things that are not private links are explained`() {
        assertTrue(bad("").contains("Paste"))
        assertTrue(bad("https://mixledger.example.com/").contains("not a MixLedger"))
        assertTrue(bad("https://mixledger.example.com/x/$TOKEN").contains("not a MixLedger"))
        assertTrue(bad("https://mixledger.example.com/p/short").contains("not a MixLedger"))
        assertTrue(bad("https://mixledger.example.com/p/$TOKEN/extra").contains("not a MixLedger"))
        assertTrue(bad("two words").contains("spaces"))
    }

    @Test fun `the link id is stable, short and does not contain the token`() {
        val a = ok("https://mixledger.example.com/p/$TOKEN")
        assertEquals(a.id, ok("https://mixledger.example.com/p/$TOKEN/").id)
        assertNotEquals(a.id, ok("https://other.example.com/p/$TOKEN").id)
        assertEquals(16, a.id.length)
        assertFalse(TOKEN.contains(a.id) || a.id.contains(TOKEN.take(6)))
    }
}

class SavedLinksTest {
    private val store = SessionStore(MemoryStore())
    private fun link(id: String, title: String = "Nora") = SavedLink(id, "p", "https://mixledger.example.com/", TOKEN, title, project = "EP", name = "Nora", csrf = "c")

    @Test fun `links are saved, updated in place and removed`() {
        store.saveLink(link("a")); store.saveLink(link("b", "Wolves"))
        store.saveLink(link("a", "Nora (2)"))
        assertEquals(listOf("Nora (2)", "Wolves"), store.links().map { it.title })
        assertEquals("b", store.link("b")?.id)
        store.removeLink("a")
        assertEquals(listOf("b"), store.links().map { it.id })
    }

    @Test fun `the active link is forgotten when its link is removed`() {
        store.saveLink(link("a")); store.activeLink = "a"
        store.removeLink("a")
        assertNull(store.activeLink)
    }

    @Test fun `changing the server does not forget private links`() {
        store.saveServer("https://studio.example.com/"); store.saveLink(link("a"))
        store.clearAll()
        assertEquals(1, store.links().size)
        assertNull(store.load().serverUrl)
    }

    @Test fun `a link keeps its kind and server`() {
        val l = link("a").copy(kind = "d")
        assertEquals(LinkKind.Delivery, l.linkKind)
        assertEquals("mixledger.example.com", l.serverUrl?.host)
    }
}

class DownloadNameTest {
    @Test fun `the storage service's file name wins`() {
        assertEquals("Mix v3.wav", downloadFileName("""attachment; filename="Mix v3.wav"; filename*=UTF-8''Mix%20v3.wav""", "audio/wav", "Night Drive (approved mix)"))
        assertEquals("Café - mix.wav", downloadFileName("attachment; filename*=UTF-8''Caf%C3%A9%20-%20mix.wav", null, "x"))
        assertEquals("plain.zip", downloadFileName("attachment; filename=plain.zip", "application/zip", "x"))
    }

    @Test fun `without one the title is used, with an extension from the content type`() {
        assertEquals("Night Drive (approved mix).wav", downloadFileName(null, "audio/x-wav; charset=binary", "Night Drive (approved mix)"))
        assertEquals("Stems.zip", downloadFileName(null, null, "Stems.zip"))
        assertEquals("Mystery", downloadFileName(null, "application/octet-stream", "Mystery"))
    }
}

class FileNameTest {
    @Test fun `unsafe characters and dots are cleaned`() {
        assertEquals("Night Drive - v3.wav", safeFileName("Night Drive - v3.wav"))
        assertEquals("a b c", safeFileName("a/b\\c"))
        assertEquals("MixLedger file", safeFileName("../.."))
        assertEquals("MixLedger file", safeFileName("   "))
        assertEquals(120, safeFileName("x".repeat(300)).length)
    }
}

/** The recorded answers of the real backend, replayed. */
class ClientContractTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer().also { it.start() } }
    @After fun tearDown() = server.close()

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/fixtures/$name.json")).readText()
    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun api(csrf: String? = "tok") = ApiClient(server.url("/"), OkHttpClient(), csrf = { csrf })
    private fun repo(name: String? = "Nora") = HttpClientRepository(api(), "Nora - Night Drive EP", name, scope = "client@x", store = null)

    @Test fun `the song list and a song parse`() = runBlocking {
        server.enqueue(json(fixture("client_songs"))); server.enqueue(json(fixture("client_song")))
        val songs = repo().songs()
        assertTrue(songs.any { it.state == "in_review" && it.status == "Ready for your review" })
        assertTrue(songs.first { it.state == "in_review" }.versionTag.startsWith("Version "))
        val s = repo().song(11)
        assertEquals(s.versions.last().id, s.latestVersionId)
        assertEquals("Warm reference", s.references.single().label)
        assertEquals("/api/client/songs", server.takeRequest().url.encodedPath)
    }

    @Test fun `the player gets published versions, shared references and streams from the client endpoints`() = runBlocking {
        val backend = repo().playback
        server.enqueue(json(fixture("client_song")))
        val sources = backend.sources(11)
        assertTrue(sources.versions.all { it.kind == SourceKind.Version })
        assertEquals(SourceKind.Reference, sources.references.single().kind)
        server.takeRequest()
        server.enqueue(json(fixture("client_version_stream")))
        assertTrue(backend.stream(sources.versions.last()).url.endsWith("v100.wav"))
        assertEquals("/api/client/versions/${sources.versions.last().id}/stream", server.takeRequest().url.encodedPath)
        server.enqueue(json(fixture("client_reference_stream")))
        assertTrue(backend.stream(sources.references.single()).url.endsWith("r1.wav"))
        assertEquals("/api/client/references/${sources.references.single().id}/stream", server.takeRequest().url.encodedPath)
    }

    @Test fun `comments keep the engineer flag, and mine is only true for the visitor's own`() = runBlocking {
        server.enqueue(json(fixture("client_comments")))
        val comments = repo().playback.comments(11, 100)
        assertTrue(comments.any { it.engineer })
        assertTrue("a fresh visitor owns none of the seeded comments", comments.none { it.mine })
        server.enqueue(json("""[{"id":5,"author":"Nora","engineer":false,"mine":true,"parent_id":null,"at":3.0,"body":"Hi","created_at":"2026-12-09T10:00:00Z","resolved":false}]"""))
        assertTrue(repo().playback.comments(11, 100).single().mine)
    }

    @Test fun `a comment is posted with the csrf token and a client can delete only through the client endpoint`() = runBlocking {
        server.enqueue(json("""{"id":9}""")); server.enqueue(json("""{"ok":true}"""))
        val backend = repo().playback
        backend.addComment(100, 12.5, "Too bright", null)
        val post = server.takeRequest()
        assertEquals("POST", post.method); assertEquals("/api/client/versions/100/comments", post.url.encodedPath)
        assertEquals("tok", post.headers["X-CSRF-Token"])
        assertEquals("""{"at":12.5,"body":"Too bright"}""", post.body?.utf8())
        backend.deleteComment(9)
        val del = server.takeRequest()
        assertEquals("DELETE", del.method); assertEquals("/api/client/comments/9", del.url.encodedPath)
        assertFalse(backend.isEngineer)
    }

    @Test fun `naming yourself updates the name and sends the trimmed name`() = runBlocking {
        server.enqueue(json("""{"name":"Nora"}"""))
        val r = repo(name = null)
        assertNull(r.name.value)
        assertEquals("Nora", r.identify("  Nora "))
        assertEquals("Nora", r.name.value)
        val req = server.takeRequest()
        assertEquals("/api/client/identify", req.url.encodedPath); assertEquals("""{"name":"Nora"}""", req.body?.utf8())
    }

    @Test fun `the accepted name is handed back so the saved link remembers it`() = runBlocking {
        server.enqueue(json("""{"name":"Nora"}"""))
        val remembered = mutableListOf<String>()
        val r = HttpClientRepository(api(), "P", null, scope = "client@x", store = null, onIdentified = { remembered += it })
        r.identify(" Nora ")
        assertEquals(listOf("Nora"), remembered)
    }

    @Test fun `approving and asking for changes go to their own endpoints`() = runBlocking {
        server.enqueue(json("""{"status":"Approved","state":"approved"}""")); server.enqueue(json("""{"status":"Changes requested, in progress","state":"revision"}"""))
        assertEquals("approved", repo().decide(11, 100, approve = true, note = " Love it ").state)
        val a = server.takeRequest()
        assertEquals("/api/client/songs/11/approve", a.url.encodedPath); assertEquals("""{"version_id":100,"note":"Love it"}""", a.body?.utf8())
        assertEquals("revision", repo().decide(11, 100, approve = false, note = "").state)
        assertEquals("/api/client/songs/11/request-changes", server.takeRequest().url.encodedPath)
    }

    @Test fun `a turned-off link is reported as unauthorized or not found`() = runBlocking {
        server.enqueue(json("""{"detail":"This link is no longer valid."}""", 401))
        try { repo().songs(); fail() } catch (e: ApiException) { assertEquals(ApiErrorKind.Unauthorized, e.kind); assertEquals("This link is no longer valid.", e.message) }
    }

    @Test fun `delivery info parses and the download address is read from the redirect without following it`() = runBlocking {
        server.enqueue(json(fixture("delivery_info")))
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "https://dl.dropboxusercontent.com/temp/abc").build())
        val d = HttpDeliveryRepository(api(), headers = { Pair("""attachment; filename="Night Drive - v3.wav"""", "audio/wav") })
        val info = d.info()
        assertTrue(info.items.single().approvedMix)
        assertEquals("Nora", info.label)
        val target = d.prepareDownload(info.items.single().id, "Night Drive (approved mix)")
        assertEquals("https://dl.dropboxusercontent.com/temp/abc", target.url)
        assertEquals("Night Drive - v3.wav", target.fileName)
        server.takeRequest()
        assertEquals("/api/delivery/items/${info.items.single().id}/download", server.takeRequest().url.encodedPath)
        assertEquals(2, server.requestCount) // the redirect target was never requested
    }

    @Test fun `a delivery that cannot reach Dropbox says so`() = runBlocking {
        server.enqueue(json("""{"detail":"This file is temporarily unavailable. Please try again in a few minutes."}""", 502))
        try { HttpDeliveryRepository(api()).prepareDownload(1, "x"); fail() } catch (e: ApiException) { assertEquals(ApiErrorKind.Server, e.kind); assertTrue(e.message.contains("temporarily")) }
    }
}

class DemoClientTest {
    private fun demo() = DemoStudioRepository().also { it.audioDir = java.io.File(System.getProperty("java.io.tmpdir"), "mixledger-demo-client-test") }

    @Test fun `the client sees only published versions of its project`() = runBlocking {
        val studio = demo()
        val client = DemoClientRepository(studio)
        val songs = client.songs()
        assertTrue(songs.map { it.name }.containsAll(listOf("Night Drive", "Glass Houses", "Slow Burn")))
        assertFalse("a song nothing was published for is hidden", songs.any { it.name == "Afterglow" })
        val night = client.song(songs.first { it.name == "Night Drive" }.id)
        assertEquals(listOf(3), night.versions.map { it.versionNo }) // v2 is not published
        assertEquals("Late-night synthwave reference", night.references.single().label)
        assertEquals("Ready for your review", night.status)
    }

    @Test fun `references that are private stay hidden from the client player`() = runBlocking {
        val client = DemoClientRepository(demo())
        val glass = client.songs().first { it.name == "Glass Houses" }
        assertTrue(client.playback.sources(glass.id).references.isEmpty())
    }

    @Test fun `a decision is recorded and shows in the studio`() = runBlocking {
        val studio = demo()
        val client = DemoClientRepository(studio)
        val night = client.songs().first { it.name == "Night Drive" }
        val v = client.song(night.id).latest!!
        assertEquals("approved", client.decide(night.id, v.id, approve = true, note = "Great").state)
        assertEquals("approved", studio.song(night.id).status)
        assertEquals("approved", client.songs().first { it.id == night.id }.state)
        assertEquals("Great", studio.versions(night.id).last().approvals.last().note)
    }

    @Test fun `a client comment is theirs, the engineer's is not, and it can be deleted`() = runBlocking {
        val client = DemoClientRepository(demo(), initialName = "Nora")
        val night = client.songs().first { it.name == "Night Drive" }
        val v = client.song(night.id).latest!!
        client.playback.addComment(v.id, 30.0, "More air", null)
        val comments = client.playback.comments(night.id, v.id)
        val mine = comments.first { it.body == "More air" }
        assertTrue(mine.mine)
        assertTrue(comments.filter { it.engineer }.none { it.mine })
        client.playback.deleteComment(mine.id)
        assertTrue(client.playback.comments(night.id, v.id).none { it.body == "More air" })
    }

    @Test fun `forgetting erases the name`() = runBlocking {
        val client = DemoClientRepository(demo())
        client.forget()
        assertNull(client.name.value)
        assertEquals("Sam", client.identify(" Sam "))
    }

    @Test fun `the demo delivery lists files and refuses to download`() = runBlocking {
        val d = DemoDeliveryRepository()
        assertEquals(2, d.info().items.size)
        try { d.prepareDownload(1, "x"); fail() } catch (e: ApiException) { assertTrue(e.message.contains("Demo")) }
    }
}
