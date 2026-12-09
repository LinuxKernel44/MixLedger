package io.github.linuxkernel44.mixledger.data.session

import io.github.linuxkernel44.mixledger.data.secure.KeyValueStore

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

    /** Forget the server too ("Change server"). */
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
    }
}
