package io.github.linuxkernel44.mixledger.data.session

import io.github.linuxkernel44.mixledger.data.client.SavedLink
import io.github.linuxkernel44.mixledger.data.secure.KeyValueStore
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** What the app remembers between launches. Everything here is stored encrypted. */
data class SavedSession(
    val serverUrl: String?,
    val username: String?,
    val csrf: String?,
    val demo: Boolean,
) {
    val isSignedIn: Boolean get() = serverUrl != null && username != null && csrf != null
}

class SessionStore(private val store: KeyValueStore) {
    fun load() = SavedSession(
        serverUrl = store.getString(SERVER),
        username = store.getString(USER),
        csrf = store.getString(CSRF),
        demo = store.getString(DEMO) == "1",
    )

    fun saveServer(url: String) = store.putString(SERVER, url)

    fun saveSignedIn(username: String, csrf: String) {
        store.putString(USER, username)
        store.putString(CSRF, csrf)
    }

    fun clearSignedIn() {
        store.putString(USER, null)
        store.putString(CSRF, null)
    }

    fun setDemo(on: Boolean) = store.putString(DEMO, if (on) "1" else null)

    // ---- private links (client and delivery) ----

    fun links(): List<SavedLink> = store.getString(LINKS)
        ?.let { runCatching { Json.decodeFromString(ListSerializer(SavedLink.serializer()), it) }.getOrNull() }.orEmpty()

    fun link(id: String) = links().firstOrNull { it.id == id }

    /** Adds the link, or updates it in place (same id), keeping the order the user first opened them in. */
    fun saveLink(link: SavedLink) {
        val all = links()
        val next = if (all.any { it.id == link.id }) all.map { if (it.id == link.id) link else it } else all + link
        store.putString(LINKS, Json.encodeToString(ListSerializer(SavedLink.serializer()), next))
    }

    fun removeLink(id: String) {
        val next = links().filter { it.id != id }
        store.putString(LINKS, if (next.isEmpty()) null else Json.encodeToString(ListSerializer(SavedLink.serializer()), next))
        if (activeLink == id) activeLink = null
    }

    /** The link the app was left on, so a client who only uses links lands back on it. */
    var activeLink: String?
        get() = store.getString(ACTIVE_LINK)
        set(value) = store.putString(ACTIVE_LINK, value)

    /** Forget the server too ("Change server"). Saved private links are separate and stay. */
    fun clearAll() {
        clearSignedIn()
        store.putString(SERVER, null)
        store.putString(DEMO, null)
    }

    private companion object {
        const val SERVER = "server_url"
        const val USER = "studio_user"
        const val CSRF = "studio_csrf"
        const val DEMO = "demo"
        const val LINKS = "links"
        const val ACTIVE_LINK = "active_link"
    }
}
