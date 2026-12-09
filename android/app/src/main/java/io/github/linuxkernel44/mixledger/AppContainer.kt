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

    /** The audio engine, shared by every screen and by the media service. */
    val engine: io.github.linuxkernel44.mixledger.playback.MixEngine by lazy {
        io.github.linuxkernel44.mixledger.playback.MixEngine(appContext, baseHttp.newBuilder().readTimeout(60, TimeUnit.SECONDS).build())
    }

    fun studioJar() = ScopedCookieJar(STUDIO_SCOPE, secureStore)

    fun studioApi(server: HttpUrl, jar: ScopedCookieJar, csrf: () -> String?, onUnauthorized: () -> Unit) =
        ApiClient(server, baseHttp.newBuilder().cookieJar(jar).build(), csrf = csrf, onUnauthorized = onUnauthorized)

    /** A private link gets its own cookie jar and API client, so two links (or a link and the studio) never share a session. */
    fun linkJar(linkId: String) = ScopedCookieJar("link.$linkId", secureStore)

    fun linkApi(server: HttpUrl, jar: ScopedCookieJar, csrf: () -> String?, onUnauthorized: () -> Unit) =
        ApiClient(server, baseHttp.newBuilder().cookieJar(jar).build(), csrf = csrf, onUnauthorized = onUnauthorized)

    fun authApi(api: ApiClient, jar: ScopedCookieJar): AuthApi = HttpAuthApi(api, jar)

    fun demoAuthApi(): AuthApi = DemoAuthApi()

    companion object {
        const val STUDIO_SCOPE = "studio"
    }
}
