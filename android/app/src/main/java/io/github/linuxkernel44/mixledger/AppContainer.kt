package io.github.linuxkernel44.mixledger

import android.content.Context
import io.github.linuxkernel44.mixledger.data.GlassSettingsStore
import io.github.linuxkernel44.mixledger.data.UiSettingsStore
import io.github.linuxkernel44.mixledger.data.auth.AuthApi
import io.github.linuxkernel44.mixledger.data.auth.DemoAuthApi
import io.github.linuxkernel44.mixledger.data.auth.HttpAuthApi
import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.net.ScopedCookieJar
import io.github.linuxkernel44.mixledger.data.secure.KeyValueStore
import io.github.linuxkernel44.mixledger.data.secure.SecureStore
import io.github.linuxkernel44.mixledger.data.session.SessionStore
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Hand-wired dependencies, created once by [MixLedgerApp]. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val secureStore: KeyValueStore = SecureStore(appContext)
    val sessions = SessionStore(secureStore)
    val glassSettings = GlassSettingsStore(appContext)
    val uiSettings = UiSettingsStore(appContext)

    /** One connection pool for the whole app; each scope derives its own client with its own cookie jar. */
    private val baseHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", "MixLedger-Android/${BuildConfig.VERSION_NAME}").build())
        }
        .build()

    /** Last-known song sources, waveforms and comments for the player, so heard mixes open offline. */
    val playbackStore = io.github.linuxkernel44.mixledger.data.player.PlaybackStore(java.io.File(appContext.cacheDir, "playback"))

    /** Comments written offline, sent when the connection returns. */
    val outbox = io.github.linuxkernel44.mixledger.data.player.Outbox(java.io.File(appContext.filesDir, "outbox/comments.json"))

    /** The audio engine, shared by every screen and by the media service. */
    val engine: io.github.linuxkernel44.mixledger.playback.MixEngine by lazy {
        io.github.linuxkernel44.mixledger.playback.MixEngine(appContext, baseHttp.newBuilder().readTimeout(60, TimeUnit.SECONDS).build(), cacheBytes = { uiSettings.cacheMb.value * 1024L * 1024L })
    }

    /** True while the screens are showing saved answers because the server could not be reached. */
    val offline = kotlinx.coroutines.flow.MutableStateFlow(false)

    private fun responses(scope: String) = io.github.linuxkernel44.mixledger.data.net.ResponseCache(java.io.File(appContext.cacheDir, "responses/$scope"))

    /** Wipes every saved answer (sign-out, change of server, "delete my data"). */
    fun clearResponses() { java.io.File(appContext.cacheDir, "responses").deleteRecursively() }

    /** For background work: reads the studio with the saved session, without touching the screens' caches or offline flag. */
    fun backgroundApi(server: HttpUrl, csrf: () -> String?) =
        ApiClient(server, baseHttp.newBuilder().cookieJar(studioJar()).build(), csrf = csrf)

    fun studioJar() = ScopedCookieJar(STUDIO_SCOPE, secureStore)

    fun studioApi(server: HttpUrl, jar: ScopedCookieJar, csrf: () -> String?, onUnauthorized: () -> Unit) =
        ApiClient(server, baseHttp.newBuilder().cookieJar(jar).build(), csrf = csrf, onUnauthorized = onUnauthorized, cache = responses("studio"), offline = offline)

    /** A private link gets its own cookie jar and API client, so two links (or a link and the studio) never share a session. */
    fun linkJar(linkId: String) = ScopedCookieJar("link.$linkId", secureStore)

    /** [linkId] gives the link its own saved answers (null while still opening it: nothing is kept yet). */
    fun linkApi(server: HttpUrl, jar: ScopedCookieJar, csrf: () -> String?, onUnauthorized: () -> Unit, linkId: String? = null) =
        ApiClient(
            server, baseHttp.newBuilder().cookieJar(jar).build(), csrf = csrf, onUnauthorized = onUnauthorized,
            cache = linkId?.let { responses("link-$it") }, offline = if (linkId != null) offline else null,
        )

    fun clearLinkResponses(linkId: String) { java.io.File(appContext.cacheDir, "responses/link-$linkId").deleteRecursively() }

    fun authApi(api: ApiClient, jar: ScopedCookieJar): AuthApi = HttpAuthApi(api, jar)

    fun demoAuthApi(): AuthApi = DemoAuthApi()

    companion object {
        const val STUDIO_SCOPE = "studio"
    }
}
