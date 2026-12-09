package io.github.linuxkernel44.mixledger.ui.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.linuxkernel44.mixledger.AppContainer
import io.github.linuxkernel44.mixledger.BuildConfig
import io.github.linuxkernel44.mixledger.MixLedgerApp
import io.github.linuxkernel44.mixledger.data.auth.AuthApi
import io.github.linuxkernel44.mixledger.data.client.ClientMeDto
import io.github.linuxkernel44.mixledger.data.client.ClientRepository
import io.github.linuxkernel44.mixledger.data.client.DeliveryInfo
import io.github.linuxkernel44.mixledger.data.client.DeliveryRepository
import io.github.linuxkernel44.mixledger.data.client.DemoClientRepository
import io.github.linuxkernel44.mixledger.data.client.DemoDeliveryRepository
import io.github.linuxkernel44.mixledger.data.client.HttpClientRepository
import io.github.linuxkernel44.mixledger.data.client.HttpDeliveryRepository
import io.github.linuxkernel44.mixledger.data.client.LinkKind
import io.github.linuxkernel44.mixledger.data.client.LinkResult
import io.github.linuxkernel44.mixledger.data.client.SavedLink
import io.github.linuxkernel44.mixledger.data.client.linkId
import io.github.linuxkernel44.mixledger.data.client.parseLink
import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.net.ScopedCookieJar
import io.github.linuxkernel44.mixledger.data.net.ServerUrlResult
import io.github.linuxkernel44.mixledger.data.studio.DemoStudioRepository
import io.github.linuxkernel44.mixledger.data.studio.HttpStudioRepository
import io.github.linuxkernel44.mixledger.data.studio.StudioRepository
import io.github.linuxkernel44.mixledger.data.net.normalizeServerUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

/** Where the user is in the sign-in flow. */
sealed interface Screen {
    data object Loading : Screen
    data object Setup : Screen
    data class Login(val host: String) : Screen
    data class Studio(val username: String, val demo: Boolean, val host: String?) : Screen

    /** A private project link: a client listening to mixes. */
    data class Client(val linkId: String, val title: String, val host: String?, val demo: Boolean) : Screen

    /** A private delivery link: the final files. */
    data class Delivery(val linkId: String, val title: String, val host: String?, val demo: Boolean) : Screen

    /** The link was turned off or has expired. */
    data class LinkEnded(val message: String) : Screen
}

/** State of the form on the current onboarding screen. */
data class FormState(val busy: Boolean = false, val error: String? = null, val notice: String? = null)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val container: AppContainer = (application as MixLedgerApp).container
    private val sessions = container.sessions

    /** The shared audio player. Anything that ends the signed-in state stops it. */
    val engine get() = container.engine
    val uiSettings get() = container.uiSettings

    /** "Clear saved data" in settings: lists saved for offline use go; comments still waiting to be sent stay. */
    fun clearSavedAnswers() { container.clearResponses(); container.offline.value = false }

    private val _screen = MutableStateFlow<Screen>(Screen.Loading)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _form = MutableStateFlow(FormState())
    val form: StateFlow<FormState> = _form.asStateFlow()

    private val _linkForm = MutableStateFlow(FormState())
    val linkForm: StateFlow<FormState> = _linkForm.asStateFlow()

    private val _links = MutableStateFlow(sessions.links())

    /** Private links this device has opened, for the "Your links" list. */
    val links: StateFlow<List<SavedLink>> = _links.asStateFlow()

    /** True while the screens show saved answers because the server cannot be reached. */
    val offline: StateFlow<Boolean> get() = container.offline

    /** The open private link's data (exactly one of these is set while a link is open). */
    var client: ClientRepository? = null
        private set
    var delivery: DeliveryRepository? = null
        private set
    private var linkApi: ApiClient? = null
    private var linkJar: ScopedCookieJar? = null
    private var linkCsrf: String? = null
    private var reopening = false

    private var server: HttpUrl? = null
    private var jar: ScopedCookieJar? = null
    private var csrf: String? = null
    private var auth: AuthApi? = null

    /** The data behind the studio screens: the server, or the offline sample studio in demo mode. */
    var studio: StudioRepository? = null
        private set

    init {
        restore()
    }

    private fun restore() {
        val active = sessions.activeLink?.let(sessions::link)
        if (!sessions.load().demo && active?.serverUrl != null) {
            showLink(active)
            return
        }
        restoreHome()
    }

    /** The screen for the studio side of the app (never a private link). */
    private fun restoreHome() {
        val saved = sessions.load()
        when {
            saved.demo -> startDemoInternal()
            saved.serverUrl == null -> _screen.value = Screen.Setup
            else -> {
                val url = (normalizeServerUrl(saved.serverUrl, BuildConfig.DEBUG) as? ServerUrlResult.Ok)?.url
                if (url == null) {
                    sessions.clearAll()
                    _screen.value = Screen.Setup
                    return
                }
                connect(url)
                if (saved.isSignedIn) {
                    // Open straight into the studio (it works offline from cache), and confirm the session in the background.
                    csrf = saved.csrf
                    _screen.value = Screen.Studio(saved.username!!, demo = false, host = url.host)
                    verifySession()
                } else {
                    _screen.value = Screen.Login(url.host)
                }
            }
        }
    }

    private fun connect(url: HttpUrl) {
        server = url
        val j = container.studioJar().also { jar = it }
        val api = container.studioApi(url, j, csrf = { csrf }, onUnauthorized = ::sessionExpired)
        auth = container.authApi(api, j)
        studio = HttpStudioRepository(api, container.playbackStore, container.outbox)
    }

    private fun verifySession() {
        val api = auth ?: return
        viewModelScope.launch {
            try {
                val s = api.me()
                csrf = s.csrf
                sessions.saveSignedIn(s.username, s.csrf)
            } catch (e: ApiException) {
                // Network errors keep the cached session; only a real 401 ends it (handled by onUnauthorized).
                if (e.kind == ApiErrorKind.Unauthorized) sessionExpired()
            }
        }
    }

    private fun sessionExpired() {
        val host = server?.host ?: return
        if (_screen.value !is Screen.Studio || (_screen.value as Screen.Studio).demo) return
        engine.stop()
        sessions.clearSignedIn()
        jar?.clear()
        csrf = null
        _screen.value = Screen.Login(host)
        _form.value = FormState(notice = "Your session ended. Sign in again.")
    }

    /** Setup screen: check that the address is a reachable MixLedger server, then move to sign-in. */
    fun submitServer(input: String) {
        if (_form.value.busy) return
        val url = when (val r = normalizeServerUrl(input, BuildConfig.DEBUG)) {
            is ServerUrlResult.Ok -> r.url
            is ServerUrlResult.Invalid -> {
                _form.value = FormState(error = r.reason)
                return
            }
        }
        _form.value = FormState(busy = true)
        connect(url)
        viewModelScope.launch {
            try {
                auth!!.health()
                sessions.saveServer(url.toString())
                _form.value = FormState()
                _screen.value = Screen.Login(url.host)
            } catch (e: ApiException) {
                _form.value = FormState(error = if (e.kind == ApiErrorKind.Network) "Could not reach ${url.host}. Check the address and your connection." else "That server did not answer like MixLedger.")
            }
        }
    }

    fun login(username: String, password: String, code: String) {
        val api = auth ?: return
        if (_form.value.busy) return
        if (username.isBlank() || password.isEmpty() || code.isBlank()) {
            _form.value = FormState(error = "Enter your user name, password and authenticator code.")
            return
        }
        _form.value = FormState(busy = true)
        viewModelScope.launch {
            try {
                val s = api.login(username, password, code)
                csrf = s.csrf
                sessions.saveSignedIn(s.username, s.csrf)
                _form.value = FormState()
                _screen.value = Screen.Studio(s.username, demo = false, host = server?.host)
            } catch (e: ApiException) {
                _form.value = FormState(
                    error = when (e.kind) {
                        ApiErrorKind.Unauthorized -> "Those credentials were not accepted. Check your password and code."
                        ApiErrorKind.RateLimited -> "Too many attempts. Wait a few minutes and try again."
                        else -> e.message
                    },
                )
            }
        }
    }

    /** Signing out removes what the player saved on this device (audio and the song details that go with it). */
    private fun forgetPlayerData() {
        engine.clearCache()
        container.playbackStore.clear()
        container.clearResponses()
        io.github.linuxkernel44.mixledger.notify.StudioAlerts.forget(getApplication())
        container.offline.value = false
        viewModelScope.launch { container.outbox.clear() }
    }

    fun logout() {
        forgetPlayerData()
        val api = auth
        val wasDemo = (_screen.value as? Screen.Studio)?.demo == true
        sessions.clearSignedIn()
        csrf = null
        if (wasDemo) {
            sessions.setDemo(false)
            auth = null
            _screen.value = Screen.Setup
            return
        }
        val host = server?.host
        _screen.value = if (host != null) Screen.Login(host) else Screen.Setup
        _form.value = FormState()
        // Tell the server in the background; the cookie is wiped locally either way.
        viewModelScope.launch { runCatching { api?.logout() } }
    }

    /** "Change server": forget the address and the session. */
    fun changeServer() {
        forgetPlayerData()
        val api = auth
        sessions.clearAll()
        csrf = null
        server = null
        _form.value = FormState()
        _screen.value = Screen.Setup
        viewModelScope.launch { runCatching { api?.logout() } }
        jar?.clear()
    }

    fun startDemo() {
        sessions.setDemo(true)
        startDemoInternal()
    }

    private fun startDemoInternal() {
        auth = container.demoAuthApi()
        // Keep the sample studio while the demo runs, so a client preview and the studio stay consistent.
        if (studio !is DemoStudioRepository) {
            studio = DemoStudioRepository().also { it.audioDir = java.io.File(getApplication<Application>().cacheDir, "demo-audio") }
        }
        _form.value = FormState()
        _screen.value = Screen.Studio("alex", demo = true, host = null)
    }

    fun clearError() = _form.update { it.copy(error = null) }

    // ---- private links ----------------------------------------------------------------------------------------------

    /** The privacy notice of the server behind the open link. */
    fun privacyUrlFor(host: String): String? {
        val link = (_screen.value as? Screen.Client)?.linkId ?: (_screen.value as? Screen.Delivery)?.linkId
        return link?.let(sessions::link)?.serverUrl?.resolve("privacy")?.toString()
    }

    private val _message = MutableStateFlow<String?>(null)

    /** A short one-off message for whatever screen is showing (for example, a tapped link that could not be opened). */
    val message: StateFlow<String?> = _message.asStateFlow()
    fun messageShown() { _message.value = null }

    /** A link handed over by the system. Unlike pasting, there is no form to show an error on, so it is said in a toast. */
    fun openLinkFromSystem(text: String) {
        val parsed = (parseLink(text, BuildConfig.DEBUG) as? LinkResult.Ok)?.link ?: run {
            _message.value = "That link is not a MixLedger private link."
            return
        }
        // Already on this device: open it as it was (same visitor, same name) instead of starting a new session.
        sessions.link(linkId(parsed.server, parsed.token))?.let { engine.stop(); showLink(it); return }
        viewModelScope.launch {
            try {
                val link = swapAndLoad(parsed.kind, parsed.server, parsed.token)
                sessions.saveLink(link)
                _links.value = sessions.links()
                engine.stop()
                showLink(link)
            } catch (e: ApiException) {
                _message.value = linkProblem(e, parsed.server.host)
            }
        }
    }

    fun clearLinkError() = _linkForm.update { it.copy(error = null) }

    /** Opens what a client pasted (or tapped): a project link or a delivery link on any MixLedger server. */
    fun openLink(text: String) {
        if (_linkForm.value.busy) return
        val parsed = when (val r = parseLink(text, BuildConfig.DEBUG)) {
            is LinkResult.Ok -> r.link
            is LinkResult.Invalid -> { _linkForm.value = FormState(error = r.reason); return }
        }
        sessions.link(linkId(parsed.server, parsed.token))?.let { showLink(it); return }
        _linkForm.value = FormState(busy = true)
        viewModelScope.launch {
            try {
                val link = swapAndLoad(parsed.kind, parsed.server, parsed.token)
                _linkForm.value = FormState()
                sessions.saveLink(link)
                _links.value = sessions.links()
                showLink(link)
            } catch (e: ApiException) {
                _linkForm.value = FormState(error = linkProblem(e, parsed.server.host))
            }
        }
    }

    private fun linkProblem(e: ApiException, host: String) = when (e.kind) {
        ApiErrorKind.Network -> "Could not reach $host. Check the link and your connection."
        ApiErrorKind.NotFound, ApiErrorKind.Unauthorized -> "This link is not valid. It may have been turned off or have expired. Ask your engineer for a new one."
        else -> e.message
    }

    private fun buildLinkApi(link: SavedLink): ApiClient {
        val jar = container.linkJar(link.id).also { linkJar = it }
        linkCsrf = link.csrf
        return container.linkApi(link.serverUrl!!, jar, csrf = { linkCsrf }, onUnauthorized = { onLinkUnauthorized(link.id) }, linkId = link.id).also { linkApi = it }
    }

    /** Trades the secret token in the link for this device's session cookie, then reads who the link is for. */
    private suspend fun swapAndLoad(kind: LinkKind, server: HttpUrl, token: String): SavedLink {
        val id = linkId(server, token)
        val jar = container.linkJar(id)
        var csrf: String? = null
        val api = container.linkApi(server, jar, csrf = { csrf }, onUnauthorized = {})
        swapCookie(api, kind, token)
        return when (kind) {
            LinkKind.Client -> {
                val me = api.get("api/client/me", ClientMeDto.serializer())
                csrf = me.csrf
                SavedLink(id, kind.path, server.toString(), token, title = me.project, project = me.project, name = me.name, csrf = me.csrf)
            }
            LinkKind.Delivery -> {
                val info = api.get("api/delivery", DeliveryInfo.serializer())
                SavedLink(id, kind.path, server.toString(), token, title = info.label, project = info.project)
            }
        }
    }

    private suspend fun swapCookie(api: ApiClient, kind: LinkKind, token: String) {
        val noFollow = api.http.newBuilder().followRedirects(false).followSslRedirects(false).build()
        api.execute(api.build("GET", "${kind.path}/$token", null), noFollow).close()
    }

    /** Shows a saved link with no network call: the screens load their own data (and the player can use its cache). */
    private fun showLink(link: SavedLink) {
        val api = buildLinkApi(link)
        sessions.activeLink = link.id
        val host = link.serverUrl?.host
        client = null; delivery = null
        _screen.value = when (link.linkKind) {
            LinkKind.Client -> {
                client = HttpClientRepository(api, link.project.ifEmpty { link.title }, link.name, scope = "client@${link.id}", store = container.playbackStore, outbox = container.outbox,
                    onIdentified = { n -> sessions.link(link.id)?.let { sessions.saveLink(it.copy(name = n)) } })
                Screen.Client(link.id, link.title, host, demo = false)
            }
            LinkKind.Delivery -> {
                delivery = HttpDeliveryRepository(api)
                Screen.Delivery(link.id, link.title, host, demo = false)
            }
        }
    }

    fun openSavedLink(id: String) {
        val link = sessions.link(id) ?: return
        if (link.serverUrl == null) return removeLink(id)
        showLink(link)
    }

    /** The server said the session cookie is no good: renew it with the saved token, or end the link if it was turned off. */
    private fun onLinkUnauthorized(id: String) {
        if (reopening) return
        val link = sessions.link(id) ?: return
        val api = linkApi ?: return
        reopening = true
        viewModelScope.launch {
            try {
                swapCookie(api, link.linkKind, link.token)
                if (link.linkKind == LinkKind.Client) {
                    val me = api.get("api/client/me", ClientMeDto.serializer())
                    linkCsrf = me.csrf
                    sessions.saveLink(link.copy(csrf = me.csrf, name = me.name))
                }
            } catch (e: ApiException) {
                if (e.kind == ApiErrorKind.NotFound || e.kind == ApiErrorKind.Unauthorized) endLink(link)
            } finally {
                reopening = false
            }
        }
    }

    private fun endLink(link: SavedLink) {
        engine.stop()
        removeLink(link.id)
        client = null; delivery = null
        _screen.value = Screen.LinkEnded("This link was turned off or has expired. Ask your engineer for a new one.")
    }

    /** Leaves the open link (it stays in "Your links") and goes back to the studio side of the app. */
    fun closeLink() {
        engine.stop()
        sessions.activeLink = null
        client = null; delivery = null
        linkApi = null
        _linkForm.value = FormState()
        _links.value = sessions.links()
        restoreHome()
    }

    /** Removes a saved link from this device (it keeps working elsewhere; this only forgets it here). */
    fun removeLink(id: String) {
        container.linkJar(id).clear()
        container.clearLinkResponses(id)
        viewModelScope.launch { container.outbox.clear("client@$id") }
        sessions.removeLink(id)
        _links.value = sessions.links()
    }

    /** "Delete my data": the server erases the visitor's name, comments and approvals; then this device forgets the link. */
    fun forgetClientData(onDone: (String?) -> Unit) {
        val repo = client ?: return
        val id = (_screen.value as? Screen.Client)?.linkId
        viewModelScope.launch {
            try {
                repo.forget()
                engine.stop()
                forgetPlayerData()
                if (id != null && id != DEMO_LINK) removeLink(id)
                onDone(null)
                closeLink()
            } catch (e: ApiException) {
                // A link that is already gone has nothing left to erase.
                if (e.kind == ApiErrorKind.NotFound || e.kind == ApiErrorKind.Unauthorized) { if (id != null) removeLink(id); onDone(null); closeLink() } else onDone(e.message)
            }
        }
    }

    // ---- demo previews of the client side ---------------------------------------------------------------------------

    fun previewClient() {
        val demo = studio as? DemoStudioRepository ?: return
        client = DemoClientRepository(demo)
        delivery = null
        _screen.value = Screen.Client(DEMO_LINK, demo.demoClientProject(), null, demo = true)
    }

    fun previewDelivery() {
        delivery = DemoDeliveryRepository()
        client = null
        _screen.value = Screen.Delivery(DEMO_LINK, "Nora", null, demo = true)
    }

    private companion object {
        const val DEMO_LINK = "demo"
    }
}
