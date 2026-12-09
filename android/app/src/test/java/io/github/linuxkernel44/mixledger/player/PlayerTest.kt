package io.github.linuxkernel44.mixledger.player

import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.player.SongSources
import io.github.linuxkernel44.mixledger.data.player.DemoPlaybackBackend
import io.github.linuxkernel44.mixledger.data.player.PlaySource
import io.github.linuxkernel44.mixledger.data.player.SampleAudio
import io.github.linuxkernel44.mixledger.data.player.SourceKind
import io.github.linuxkernel44.mixledger.data.player.StudioPlaybackBackend
import io.github.linuxkernel44.mixledger.data.player.cacheKey
import io.github.linuxkernel44.mixledger.data.player.matchedGains
import io.github.linuxkernel44.mixledger.data.studio.DemoStudioRepository
import io.github.linuxkernel44.mixledger.data.studio.HttpStudioRepository
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

class SampleAudioTest {
    private val spec = SampleAudio.Spec(seconds = 20.0, seed = 3)

    @Test fun `is deterministic and has the requested length`() {
        val a = SampleAudio.render(spec)
        val b = SampleAudio.render(spec)
        assertEquals(20 * SampleAudio.SAMPLE_RATE, a.size)
        assertTrue(a.contentEquals(b))
    }

    @Test fun `different mixes sound different`() {
        val a = SampleAudio.render(spec)
        val b = SampleAudio.render(spec.copy(bass = 0.95, level = 0.9, seed = 4))
        assertFalse(a.contentEquals(b))
        fun peak(s: ShortArray) = s.maxOf { abs(it.toInt()) }
        assertTrue(peak(b) > peak(a))
    }

    @Test fun `peaks stay within 0 to 1 and the song has a shape`() {
        val peaks = SampleAudio.peaks(SampleAudio.render(spec.copy(seconds = 60.0)))
        assertEquals(1000, peaks.size)
        assertTrue(peaks.all { it in 0f..1f })
        assertTrue("the end fades out", peaks.last() < peaks.max() * 0.5f)
        assertTrue("sections differ in loudness", peaks.max() - peaks.filter { it > 0.01f }.min() > 0.2f)
    }

    @Test fun `wav header is valid mono 16 bit pcm`() {
        val samples = SampleAudio.render(SampleAudio.Spec(seconds = 1.0))
        val out = ByteArrayOutputStream().also { SampleAudio.writeWav(samples, it) }.toByteArray()
        assertEquals(44 + samples.size * 2, out.size)
        assertEquals("RIFF", String(out, 0, 4))
        assertEquals("WAVE", String(out, 8, 4))
        assertEquals("data", String(out, 36, 4))
        fun le(o: Int) = (out[o].toInt() and 255) or ((out[o + 1].toInt() and 255) shl 8) or ((out[o + 2].toInt() and 255) shl 16) or ((out[o + 3].toInt() and 255) shl 24)
        assertEquals(SampleAudio.SAMPLE_RATE, le(24))
        assertEquals(samples.size * 2, le(40))
    }
}

class PlayerModelsTest {
    @Test fun `matching lowers the louder mix to the quieter one`() {
        val (a, b) = matchedGains(-8.0, -12.0, match = true)
        assertEquals(0.631f, a, 0.002f) // -4 dB
        assertEquals(1f, b, 0f)
    }

    @Test fun `no matching without both loudness values or when off`() {
        assertEquals(1f to 1f, matchedGains(-8.0, null, true))
        assertEquals(1f to 1f, matchedGains(-8.0, -12.0, false))
    }

    @Test fun `cache key is stable per source and scope`() {
        val v = PlaySource(SourceKind.Version, 12, "v2", duration = 214.04, lufs = -9.8)
        assertEquals("studio:v12:214.0", v.cacheKey("studio"))
        assertNotEquals(v.cacheKey("studio"), v.cacheKey("client:7"))
        assertEquals("the key does not depend on loudness, which may only be learned later", v.cacheKey("studio"), v.copy(lufs = -10.1).cacheKey("studio"))
        assertNotEquals(v.cacheKey("studio"), v.copy(duration = 180.0).cacheKey("studio"))
        assertEquals("r3", PlaySource(SourceKind.Reference, 3, "ref").key)
    }
}

/** The studio player's requests and the JSON shapes the backend returns (see `routes/admin_media.py`). */
class StudioPlaybackBackendTest {
    private lateinit var server: MockWebServer
    private lateinit var backend: StudioPlaybackBackend

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        val api = ApiClient(server.url("/"), OkHttpClient(), csrf = { "tok" })
        backend = StudioPlaybackBackend(api, HttpStudioRepository(api))
    }

    @After fun tearDown() = server.close()

    private fun json(body: String) = server.enqueue(MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build())

    @Test fun `sources are the versions and the references of the compare endpoint`() = runBlocking {
        json("""{"versions":[{"id":5,"version_no":1,"label":"","file":"Night Drive - v1.wav","duration":201.5},{"id":9,"version_no":2,"label":"Warmer","file":"Night Drive - v2.wav","duration":null}],"references":[{"id":2,"label":"Tycho"}]}""")
        val s = backend.sources(11)
        assertEquals("/api/versions/song/11/compare", server.takeRequest().url.encodedPath)
        assertEquals(listOf("v1", "v2 · Warmer"), s.versions.map { it.label })
        assertEquals(listOf("v5", "v9", "r2"), s.all.map { it.key })
        assertEquals(201.5, s.versions.first().duration!!, 0.0)
        assertEquals("Tycho", s.references.single().label)
    }

    @Test fun `stream links come from the version or reference endpoint`() = runBlocking {
        json("""{"url":"https://dl.example/a.wav","lufs":-9.8}""")
        json("""{"url":"https://dl.example/b.wav","lufs":null}""")
        val v = backend.stream(PlaySource(SourceKind.Version, 9, "v2"))
        val r = backend.stream(PlaySource(SourceKind.Reference, 2, "Tycho"))
        assertEquals("/api/versions/9/stream", server.takeRequest().url.encodedPath)
        assertEquals("/api/references/2/stream", server.takeRequest().url.encodedPath)
        assertEquals("https://dl.example/a.wav", v.url)
        assertEquals(-9.8, v.lufs!!, 0.0)
        assertEquals(null, r.lufs)
    }

    @Test fun `waveform is pending until the server has the peaks`() = runBlocking {
        json("""{"ready":false}""")
        json("""{"ready":true,"duration":214.0,"peaks":[0.1,0.5,1.0]}""")
        assertFalse(backend.waveform(9).ready)
        val w = backend.waveform(9)
        assertTrue(w.ready)
        assertEquals(214.0, w.duration, 0.0)
        assertEquals(listOf(0.1f, 0.5f, 1.0f), w.peaks.toList())
    }

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/fixtures/$name.json")).readText()

    @Test fun `responses recorded from the real backend parse`() = runBlocking {
        json(fixture("versions_compare")); json(fixture("version_stream")); json(fixture("reference_stream"))
        json(fixture("peaks_ready")); json(fixture("peaks_pending")); json(fixture("references"))
        val src = backend.sources(11)
        assertEquals(listOf("v3 · Warmer low end"), src.versions.map { it.label })
        assertEquals("Night Drive - v3.wav", src.versions.single().detail)
        assertEquals("Warm reference", src.references.single().label)
        assertEquals(-9.8, backend.stream(src.versions.single()).lufs!!, 0.0)
        assertEquals(-11.5, backend.stream(src.references.single()).lufs!!, 0.0)
        val w = backend.waveform(100)
        assertTrue(w.ready); assertEquals(1000, w.peaks.size); assertEquals(90.0, w.duration, 0.0)
        assertFalse(backend.waveform(110).ready)
        val refs = HttpStudioRepository(ApiClient(server.url("/"), OkHttpClient())).references(11)
        assertEquals("ref.wav", refs.single().file)
        assertTrue(refs.single().published && refs.single().analyzed)
    }

    @Test fun `engineer comments go through the studio endpoint`() = runBlocking {
        json("""{"id":77}""")
        backend.addComment(9, 83.4, "Nice", null)
        val r = server.takeRequest()
        assertEquals("/api/comments", r.url.encodedPath)
        assertEquals("tok", r.headers["X-CSRF-Token"])
        assertTrue(r.body!!.utf8().contains("\"at\":83.4"))
    }
}

class CachingPlaybackBackendTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Flaky(var offline: Boolean = false, var failure: ApiException? = null) : io.github.linuxkernel44.mixledger.data.player.PlaybackBackend {
        override val canComment = true
        override val scope = "studio@host:443"
        private fun check() { failure?.let { throw it }; if (offline) throw ApiException(ApiErrorKind.Network, 0, "offline") }
        override suspend fun sources(songId: Long): SongSources { check(); return SongSources(listOf(PlaySource(SourceKind.Version, 5, "v1", duration = 60.0)), emptyList()) }
        override suspend fun stream(source: PlaySource) = io.github.linuxkernel44.mixledger.data.player.StreamInfo("https://x/a.wav", -9.0)
        override suspend fun waveform(versionId: Long): io.github.linuxkernel44.mixledger.data.player.Waveform {
            check(); return if (versionId == 5L) io.github.linuxkernel44.mixledger.data.player.Waveform(true, 60.0, floatArrayOf(0.2f, 0.9f)) else io.github.linuxkernel44.mixledger.data.player.Waveform.Pending
        }
        override suspend fun comments(songId: Long, versionId: Long): List<io.github.linuxkernel44.mixledger.data.studio.CommentDto> {
            check(); return listOf(io.github.linuxkernel44.mixledger.data.studio.CommentDto(1, "Nora", false, null, 12.5, "Hi"))
        }
        override suspend fun addComment(versionId: Long, at: Double, body: String, parentId: Long?) {}
        override suspend fun deleteComment(commentId: Long) {}
    }

    @Test fun `what was loaded once is served again when the server cannot be reached`() = runBlocking {
        val inner = Flaky()
        val backend = io.github.linuxkernel44.mixledger.data.player.CachingPlaybackBackend(inner, io.github.linuxkernel44.mixledger.data.player.PlaybackStore(tmp.root))
        backend.sources(11); backend.waveform(5); backend.comments(11, 5)
        assertEquals(null, backend.sources(11).versions.single().lufs)
        backend.stream(backend.sources(11).versions.single())
        inner.offline = true
        assertEquals("v1", backend.sources(11).versions.single().label)
        assertEquals("loudness learned from a stream is remembered", -9.0, backend.sources(11).versions.single().lufs!!, 0.0)
        assertEquals(listOf(0.2f, 0.9f), backend.waveform(5).peaks.toList())
        assertEquals("Hi", backend.comments(11, 5).single().body)
        // Never seen before: there is nothing to fall back to, so the network error is shown.
        try { backend.sources(99); org.junit.Assert.fail("expected an error") } catch (e: ApiException) { assertEquals(ApiErrorKind.Network, e.kind) }
    }

    @Test fun `only network failures use the saved copy, and a pending waveform is not saved`() = runBlocking {
        val inner = Flaky()
        val store = io.github.linuxkernel44.mixledger.data.player.PlaybackStore(tmp.root)
        val backend = io.github.linuxkernel44.mixledger.data.player.CachingPlaybackBackend(inner, store)
        backend.sources(11); backend.waveform(7) // pending: not worth keeping
        inner.failure = ApiException(ApiErrorKind.Unauthorized, 401, "signed out")
        try { backend.sources(11); org.junit.Assert.fail("expected an error") } catch (e: ApiException) { assertEquals(ApiErrorKind.Unauthorized, e.kind) }
        inner.failure = null; inner.offline = true
        try { backend.waveform(7); org.junit.Assert.fail("expected an error") } catch (e: ApiException) { assertEquals(ApiErrorKind.Network, e.kind) }
        store.clear()
        try { backend.sources(11); org.junit.Assert.fail("expected an error") } catch (e: ApiException) { assertEquals(ApiErrorKind.Network, e.kind) }
    }
}

class DemoPlaybackBackendTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `demo audio is synthesised on demand and ready to play`() = runBlocking {
        val repo = DemoStudioRepository().also { it.audioDir = File(tmp.root, "demo") }
        val backend = repo.playback as DemoPlaybackBackend
        val s = backend.sources(11)
        assertTrue(s.versions.size >= 2)
        assertEquals("Late-night synthwave reference", s.references.single().label)
        val v = s.versions.last()
        val info = backend.stream(v)
        assertTrue(info.url.startsWith("file:"))
        assertTrue(File(java.net.URI(info.url)).length() > 100_000)
        val w = backend.waveform(v.id)
        assertTrue(w.ready)
        assertEquals(1000, w.peaks.size)
        assertEquals(v.lufs!!, info.lufs!!, 0.0)
        // Another version sounds different, so A/B is audible.
        val other = s.versions.first()
        assertNotEquals(File(java.net.URI(backend.stream(other).url)).readBytes().take(5000), File(java.net.URI(info.url)).readBytes().take(5000))
        // The demo's comments are the ones on screen elsewhere, and new ones appear.
        val before = backend.comments(11, v.id).size
        backend.addComment(v.id, 12.0, "Check the snare", null)
        assertEquals(before + 1, backend.comments(11, v.id).size)
    }
}
