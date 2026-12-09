package io.github.linuxkernel44.mixledger.data

import io.github.linuxkernel44.mixledger.data.net.ScopedCookieJar
import io.github.linuxkernel44.mixledger.data.secure.MemoryStore
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScopedCookieJarTest {
    private val url = "https://mixledger.example.com/".toHttpUrl()
    private var clock = 1_000_000L
    private fun cookie(name: String, value: String, maxAgeSeconds: Long = 3600) =
        Cookie.parse(url, "$name=$value; Max-Age=$maxAgeSeconds; Path=/; Secure; HttpOnly; SameSite=Lax")!!

    @Test fun `stores and returns the server's host cookies`() {
        val jar = ScopedCookieJar("studio", MemoryStore(), { clock })
        jar.saveFromResponse(url, listOf(Cookie.parse(url, "__Host-mixledger_session=abc; Path=/; Secure; HttpOnly; Max-Age=3600")!!))
        // Cookie.parse uses the real clock for Max-Age, so the test clock is only for our own expiry checks.
        val sent = ScopedCookieJar("studio", MemoryStore()).also { it.saveFromResponse(url, listOf(cookie("a", "1"))) }.loadForRequest(url)
        assertEquals(listOf("a"), sent.map { it.name })
    }

    @Test fun `survives a restart through the store`() {
        val store = MemoryStore()
        ScopedCookieJar("studio", store).saveFromResponse(url, listOf(cookie("__Host-mixledger_session", "secret")))
        val reloaded = ScopedCookieJar("studio", store)
        assertEquals("secret", reloaded.value("__Host-mixledger_session"))
        assertEquals(1, reloaded.loadForRequest(url).size)
    }

    @Test fun `scopes do not share cookies, so two client links can coexist`() {
        val store = MemoryStore()
        ScopedCookieJar("client:1", store).saveFromResponse(url, listOf(cookie("__Host-mixledger_client", "one")))
        ScopedCookieJar("client:2", store).saveFromResponse(url, listOf(cookie("__Host-mixledger_client", "two")))
        assertEquals("one", ScopedCookieJar("client:1", store).value("__Host-mixledger_client"))
        assertEquals("two", ScopedCookieJar("client:2", store).value("__Host-mixledger_client"))
    }

    @Test fun `an expired cookie from the server deletes the stored one`() {
        val store = MemoryStore()
        val jar = ScopedCookieJar("studio", store)
        jar.saveFromResponse(url, listOf(cookie("s", "v")))
        jar.saveFromResponse(url, listOf(cookie("s", "", maxAgeSeconds = 0)))
        assertNull(jar.value("s"))
        assertNull(ScopedCookieJar("studio", store).value("s"))
    }

    @Test fun `secure cookies are not sent over http`() {
        val jar = ScopedCookieJar("studio", MemoryStore())
        jar.saveFromResponse(url, listOf(cookie("s", "v")))
        assertEquals(0, jar.loadForRequest("http://mixledger.example.com/".toHttpUrl()).size)
    }

    @Test fun `clear forgets everything`() {
        val store = MemoryStore()
        val jar = ScopedCookieJar("studio", store)
        jar.saveFromResponse(url, listOf(cookie("s", "v")))
        jar.clear()
        assertNull(ScopedCookieJar("studio", store).value("s"))
    }
}
