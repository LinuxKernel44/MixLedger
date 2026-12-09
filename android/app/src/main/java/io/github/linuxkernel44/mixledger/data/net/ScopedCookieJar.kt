package io.github.linuxkernel44.mixledger.data.net

import io.github.linuxkernel44.mixledger.data.secure.KeyValueStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * A persistent cookie jar for one *scope*: the studio session, one client link, or one delivery link each get their
 * own jar, because they use the same cookie names (a second client link would otherwise overwrite the first one).
 *
 * Cookies are kept in the [store] (encrypted on device). The server's `__Host-` cookies carry no Domain attribute, so
 * they are host-only, Secure and scoped to Path=/, which OkHttp's own matching already enforces.
 */
class ScopedCookieJar(
    private val scope: String,
    private val store: KeyValueStore,
    private val now: () -> Long = System::currentTimeMillis,
) : CookieJar {
    private val key = "cookies.$scope"
    private var cookies: MutableList<Cookie> = load()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        for (incoming in cookies) {
            this.cookies.removeAll { it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path }
            if (incoming.expiresAt > now()) this.cookies += incoming // an expired cookie is the server's way to delete it
        }
        persist()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val t = now()
        return cookies.filter { it.expiresAt > t && it.matches(url) }
    }

    /** The value of the named cookie, if present and not expired. */
    @Synchronized
    fun value(name: String): String? = cookies.firstOrNull { it.name == name && it.expiresAt > now() }?.value

    @Synchronized
    fun clear() {
        cookies.clear()
        store.putString(key, null)
    }

    private fun persist() {
        val t = now()
        cookies.removeAll { it.expiresAt <= t }
        store.putString(key, Json.encodeToString(cookies.map(::StoredCookie)))
    }

    private fun load(): MutableList<Cookie> {
        val raw = store.getString(key) ?: return mutableListOf()
        val t = now()
        return runCatching { Json.decodeFromString<List<StoredCookie>>(raw).map { it.toCookie() } }
            .getOrDefault(emptyList())
            .filter { it.expiresAt > t }
            .toMutableList()
    }

    @Serializable
    private class StoredCookie(
        val name: String,
        val value: String,
        val expiresAt: Long,
        val domain: String,
        val path: String,
        val secure: Boolean,
        val httpOnly: Boolean,
        val hostOnly: Boolean,
    ) {
        constructor(c: Cookie) : this(c.name, c.value, c.expiresAt, c.domain, c.path, c.secure, c.httpOnly, c.hostOnly)

        fun toCookie(): Cookie = Cookie.Builder()
            .name(name).value(value).expiresAt(expiresAt).path(path)
            .apply { if (hostOnly) hostOnlyDomain(domain) else domain(domain) }
            .apply { if (secure) secure() }
            .apply { if (httpOnly) httpOnly() }
            .build()
    }
}
