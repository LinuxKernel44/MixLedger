package io.github.linuxkernel44.mixledger.ui.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.linuxkernel44.mixledger.AppContainer
import io.github.linuxkernel44.mixledger.BuildConfig
import io.github.linuxkernel44.mixledger.MixLedgerApp
import io.github.linuxkernel44.mixledger.data.auth.AuthApi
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
}

/** State of the form on the current onboarding screen. */
data class FormState(val busy: Boolean = false, val error: String? = null, val notice: String? = null)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val container: AppContainer = (application as MixLedgerApp).container
    private val sessions = container.sessions

    /** The shared audio player. Anything that ends the signed-in state stops it. */
    val engine get() = container.engine

    private val _screen = MutableStateFlow<Screen>(Screen.Loading)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _form = MutableStateFlow(FormState())
    val form: StateFlow<FormState> = _form.asStateFlow()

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
        studio = HttpStudioRepository(api, container.playbackStore)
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
        studio = DemoStudioRepository().also { it.audioDir = java.io.File(getApplication<Application>().cacheDir, "demo-audio") }
        _form.value = FormState()
        _screen.value = Screen.Studio("alex", demo = true, host = null)
    }

    fun clearError() = _form.update { it.copy(error = null) }
}
