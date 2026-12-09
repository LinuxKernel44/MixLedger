package io.github.linuxkernel44.mixledger.player

import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.net.HealthDto
import io.github.linuxkernel44.mixledger.data.net.ResponseCache
import io.github.linuxkernel44.mixledger.data.player.Outbox
import io.github.linuxkernel44.mixledger.data.player.PlaySource
import io.github.linuxkernel44.mixledger.data.player.PlaybackBackend
import io.github.linuxkernel44.mixledger.data.player.QueuingPlaybackBackend
import io.github.linuxkernel44.mixledger.data.player.SongSources
import io.github.linuxkernel44.mixledger.data.player.StreamInfo
import io.github.linuxkernel44.mixledger.data.player.Waveform
import io.github.linuxkernel44.mixledger.data.studio.CommentDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ResponseCacheTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private var port = 0
    private val offline = MutableStateFlow(false)

    @Before fun setUp() { server = MockWebServer().also { it.start() }; port = server.port }
    @After fun tearDown() = server.close()

    private fun api() = ApiClient(server.url("/"), OkHttpClient(), cache = ResponseCache(File(tmp.root, "c")), offline = offline)
    private fun ok(body: String) = MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()
    private fun goOffline() = server.close()
    private fun goOnline() { server = MockWebServer().also { it.start(port) } }

    @Test fun `an answer that was read once is served when the server cannot be reached, and flagged`() = runBlocking {
        val api = api()
        server.enqueue(ok("""{"status":"ok","version":"1"}"""))
        assertEquals("1", api.get("api/dashboard", HealthDto.serializer()).version)
        assertFalse(offline.value)
        goOffline()
        assertEquals("1", api.get("api/dashboard", HealthDto.serializer()).version)
        assertTrue(offline.value)
        goOnline()
        server.enqueue(ok("""{"status":"ok","version":"2"}"""))
        assertEquals("2", api.get("api/dashboard", HealthDto.serializer()).version)
        assertFalse("a live answer clears the offline flag", offline.value)
    }

    @Test fun `something never read has nothing to fall back to`() = runBlocking {
        val api = api()
        goOffline()
        try { api.get("api/never", HealthDto.serializer()); fail() } catch (e: ApiException) { assertEquals(ApiErrorKind.Network, e.kind) }
    }

    @Test fun `a real error is not hidden by the saved copy`() = runBlocking {
        val api = api()
        server.enqueue(ok("""{"status":"ok","version":"1"}"""))
        api.get("api/dashboard", HealthDto.serializer())
        server.enqueue(MockResponse.Builder().code(401).body("""{"detail":"no"}""").build())
        try { api.get("api/dashboard", HealthDto.serializer()); fail() } catch (e: ApiException) { assertEquals(ApiErrorKind.Unauthorized, e.kind) }
        assertFalse(offline.value)
    }

    @Test fun `media addresses and sign-in answers are never kept`() {
        for (p in listOf("api/versions/1/stream", "api/client/references/2/stream", "api/auth/me", "api/dropbox/browse", "api/delivery/items/3/download", "api/visitors/4/export", "api/health")) {
            assertFalse(p, ResponseCache.isCacheable(p))
        }
        for (p in listOf("api/projects", "api/songs/5", "api/client/songs", "api/delivery", "api/notifications?limit=50")) assertTrue(p, ResponseCache.isCacheable(p))
    }

    @Test fun `clearing forgets everything`() = runBlocking {
        val cache = ResponseCache(File(tmp.root, "x"))
        cache.save("api/a", "1"); assertEquals("1", cache.load("api/a"))
        cache.clear(); assertEquals(null, cache.load("api/a"))
    }
}

class OutboxTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A backend whose connection can be switched off, recording what reached the "server". */
    private class Fake(override val scope: String) : PlaybackBackend {
        var down = false
        var failWith: ApiException? = null
        val sent = mutableListOf<String>()
        override val canComment = true
        override suspend fun sources(songId: Long) = SongSources(emptyList(), emptyList())
        override suspend fun stream(source: PlaySource) = StreamInfo("x", null)
        override suspend fun waveform(versionId: Long) = Waveform.Pending
        override suspend fun comments(songId: Long, versionId: Long): List<CommentDto> = sent.mapIndexed { i, b -> CommentDto(i + 1L, "Nora", body = b, at = i.toDouble()) }
        override suspend fun addComment(versionId: Long, at: Double, body: String, parentId: Long?) {
            failWith?.let { throw it }
            if (down) throw ApiException(ApiErrorKind.Network, 0, "offline")
            sent += body
        }
        override suspend fun deleteComment(commentId: Long) {}
    }

    private fun setup(scope: String = "studio") = Triple(Fake(scope), Outbox(File(tmp.root, "o/comments.json")), tmp)

    @Test fun `a comment written offline shows at once, waiting, and is sent when the connection is back`() = runBlocking {
        val (fake, outbox, _) = setup()
        val backend = QueuingPlaybackBackend(fake, outbox, author = { "Engineer" })
        fake.down = true
        backend.addComment(7, 12.0, "Tighten the kick", null)
        backend.addComment(7, 30.0, "More air", null)
        val shown = backend.comments(1, 7)
        assertEquals(listOf("Tighten the kick", "More air"), shown.map { it.body })
        assertTrue(shown.all { it.pending && it.mine && it.id < 0 })
        assertTrue(fake.sent.isEmpty())

        fake.down = false
        val after = backend.comments(1, 7) // opening the list sends what waited
        assertEquals(listOf("Tighten the kick", "More air"), fake.sent)
        assertTrue(after.none { it.pending })
        assertEquals(0, outbox.count())
    }

    @Test fun `queued comments survive a restart`() = runBlocking {
        val (fake, outbox, _) = setup()
        fake.down = true
        QueuingPlaybackBackend(fake, outbox, author = { "Nora" }).addComment(7, 1.0, "Hi", null)
        val reopened = Outbox(File(tmp.root, "o/comments.json"))
        assertEquals(1, reopened.count())
        fake.down = false
        reopened.register("studio", fake)
        assertEquals(1, reopened.flush())
        assertEquals(listOf("Hi"), fake.sent)
    }

    @Test fun `order is kept and a failure stops the queue without losing anything`() = runBlocking {
        val (fake, outbox, _) = setup()
        val b = QueuingPlaybackBackend(fake, outbox, author = { "x" })
        fake.down = true
        b.addComment(7, 1.0, "one", null); b.addComment(7, 2.0, "two", null)
        assertEquals(0, outbox.flush())
        assertEquals(2, outbox.count())
        fake.down = false
        assertEquals(2, outbox.flush())
        assertEquals(listOf("one", "two"), fake.sent)
    }

    @Test fun `a comment the server refuses for good is dropped, a signed-out one is kept`() = runBlocking {
        val (fake, outbox, _) = setup()
        val b = QueuingPlaybackBackend(fake, outbox, author = { "x" })
        fake.down = true
        b.addComment(7, 1.0, "gone", null)
        fake.down = false
        fake.failWith = ApiException(ApiErrorKind.NotFound, 404, "Version not found.")
        assertEquals(0, outbox.flush()); assertEquals(0, outbox.count())
        fake.failWith = null; fake.down = true; b.addComment(7, 2.0, "keep", null)
        fake.down = false; fake.failWith = ApiException(ApiErrorKind.Unauthorized, 401, "no")
        assertEquals(0, outbox.flush()); assertEquals(1, outbox.count())
    }

    @Test fun `a queued comment can be deleted before it is sent, and other errors are not queued`() = runBlocking {
        val (fake, outbox, _) = setup()
        val b = QueuingPlaybackBackend(fake, outbox, author = { "x" })
        fake.down = true
        b.addComment(7, 1.0, "oops", null)
        val pending = b.comments(1, 7).single()
        b.deleteComment(pending.id)
        assertEquals(0, outbox.count())
        fake.down = false
        fake.failWith = ApiException(ApiErrorKind.Rejected, 422, "Comment is empty.")
        try { b.addComment(7, 1.0, "x", null); fail() } catch (e: ApiException) { assertEquals(ApiErrorKind.Rejected, e.kind) }
        assertEquals(0, outbox.count())
    }

    @Test fun `scopes stay apart`() = runBlocking {
        val outbox = Outbox(File(tmp.root, "o/c.json"))
        val a = Fake("studio"); val b = Fake("client@1")
        val qa = QueuingPlaybackBackend(a, outbox, author = { "E" }); val qb = QueuingPlaybackBackend(b, outbox, author = { "N" })
        a.down = true; b.down = true
        qa.addComment(1, 1.0, "from studio", null); qb.addComment(1, 1.0, "from client", null)
        assertEquals(listOf("from client"), qb.comments(1, 1).map { it.body })
        a.down = false; b.down = false
        assertEquals(1, outbox.flush("studio"))
        assertEquals(listOf("from studio"), a.sent); assertTrue(b.sent.isEmpty())
        outbox.clear("client@1"); assertEquals(0, outbox.count())
    }
}
