package io.github.linuxkernel44.mixledger.data

import io.github.linuxkernel44.mixledger.data.auth.HttpAuthApi
import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.net.ScopedCookieJar
import io.github.linuxkernel44.mixledger.data.secure.MemoryStore
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var jar: ScopedCookieJar
    private var csrf: String? = null
    private var unauthorized = 0

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        jar = ScopedCookieJar("studio", MemoryStore())
    }

    @After fun tearDown() = server.close()

    private fun api() = ApiClient(
        server.url("/"), OkHttpClient.Builder().cookieJar(jar).build(),
        csrf = { csrf }, onUnauthorized = { unauthorized++ },
    )

    private fun json(body: String, code: Int = 200, vararg headers: Pair<String, String>) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body)
            .apply { headers.forEach { (k, v) -> addHeader(k, v) } }.build()

    @Test fun `response bodies are never read on the calling thread`() {
        // Android throws NetworkOnMainThreadException when the main thread reads a socket. Bodies arrive in several pieces
        // on a real network, so the read must happen on an I/O thread whatever thread calls the API.
        val readers = java.util.concurrent.CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().eventListener(object : okhttp3.EventListener() {
            override fun responseBodyEnd(call: okhttp3.Call, byteCount: Long) { readers += Thread.currentThread().name }
        }).build()
        server.enqueue(json("""{"status":"ok","version":"0.1.0"}"""))
        server.enqueue(json("""{"detail":"nope"}""", 409))
        val caller = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "fake-main") }
        val dispatcher = caller.asCoroutineDispatcher()
        try {
            runBlocking(dispatcher) {
                val api = ApiClient(server.url("/"), client)
                HttpAuthApi(api, jar).health()
                try { api.get("api/anything", io.github.linuxkernel44.mixledger.data.net.HealthDto.serializer()) } catch (_: ApiException) {}
            }
        } finally { caller.shutdown() }
        assertEquals(2, readers.size)
        assertTrue("bodies were read on $readers", readers.none { it.startsWith("fake-main") })
    }

    @Test fun `health parses the version`() = runBlocking {
        server.enqueue(json("""{"status":"ok","version":"0.1.0"}"""))
        assertEquals("0.1.0", HttpAuthApi(api(), jar).health().version)
        assertEquals("/api/health", server.takeRequest().url.encodedPath)
    }

    @Test fun `login sends the credentials, keeps the cookie and returns the csrf token`() = runBlocking {
        // Plain http here, so the Secure cookie of the real server is replaced by a non-secure one for the test.
        server.enqueue(json("""{"username":"alex","csrf":"tok123"}""", 200, "Set-Cookie" to "sess=abc; Path=/; HttpOnly"))
        val s = HttpAuthApi(api(), jar).login(" Alex ", "pw", " 123456 ")
        assertEquals("tok123", s.csrf)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertTrue(req.body!!.utf8().contains(""""username":"Alex""""))
        assertEquals("abc", jar.value("sess"))
        assertNull("native requests carry no Origin header", req.headers["Origin"])
    }

    @Test fun `state-changing requests carry the csrf token, reads do not`() = runBlocking {
        csrf = "tok123"
        server.enqueue(json("""{"username":"alex","csrf":"tok123"}"""))
        server.enqueue(json("""{"ok":true}"""))
        val auth = HttpAuthApi(api(), jar)
        auth.me()
        auth.logout()
        assertNull(server.takeRequest().headers["X-CSRF-Token"])
        assertEquals("tok123", server.takeRequest().headers["X-CSRF-Token"])
    }

    @Test fun `logout forgets the cookie even when the server refuses`() = runBlocking {
        jar.saveFromResponse(server.url("/"), listOf(okhttp3.Cookie.parse(server.url("/"), "sess=abc; Path=/")!!))
        server.enqueue(json("""{"detail":"Invalid CSRF token."}""", 403))
        try { HttpAuthApi(api(), jar).logout() } catch (_: ApiException) { }
        assertNull(jar.value("sess"))
    }

    @Test fun `401 maps to Unauthorized and notifies once`() = runBlocking {
        server.enqueue(json("""{"detail":"Not signed in."}""", 401))
        try {
            HttpAuthApi(api(), jar).me()
            fail("expected an exception")
        } catch (e: ApiException) {
            assertEquals(ApiErrorKind.Unauthorized, e.kind)
            assertEquals("Not signed in.", e.message)
        }
        assertEquals(1, unauthorized)
    }

    @Test fun `429 and validation errors keep the server's message`() = runBlocking {
        server.enqueue(json("""{"detail":"Too many attempts. Try again later."}""", 429))
        server.enqueue(json("""{"detail":[{"loc":["body","username"],"msg":"String should have at most 64 characters"}]}""", 422))
        val auth = HttpAuthApi(api(), jar)
        val a = runCatching { auth.me() }.exceptionOrNull() as ApiException
        assertEquals(ApiErrorKind.RateLimited, a.kind)
        val b = runCatching { auth.me() }.exceptionOrNull() as ApiException
        assertEquals(ApiErrorKind.Rejected, b.kind)
        assertEquals("String should have at most 64 characters", b.message)
    }

    @Test fun `an unreachable server is a Network error`() = runBlocking {
        val client = api()
        server.close()
        val e = runCatching { HttpAuthApi(client, jar).health() }.exceptionOrNull() as ApiException
        assertEquals(ApiErrorKind.Network, e.kind)
    }

    @Test fun `an answer that is not json is a Server error`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body("<html>oops</html>").build())
        val e = runCatching { HttpAuthApi(api(), jar).health() }.exceptionOrNull() as ApiException
        assertEquals(ApiErrorKind.Server, e.kind)
    }
}
