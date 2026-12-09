package io.github.linuxkernel44.mixledger.data.auth

import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.net.HealthDto
import io.github.linuxkernel44.mixledger.data.net.LoginRequest
import io.github.linuxkernel44.mixledger.data.net.OkDto
import io.github.linuxkernel44.mixledger.data.net.SessionDto
import io.github.linuxkernel44.mixledger.data.net.ScopedCookieJar

/** Who is signed in, and the CSRF token to send with state-changing requests. */
data class StudioSession(val username: String, val csrf: String)

/** Server version and liveness: the "is this really a MixLedger server?" check on the setup screen. */
data class ServerInfo(val version: String?)

interface AuthApi {
    suspend fun health(): ServerInfo
    suspend fun login(username: String, password: String, code: String): StudioSession

    /** The current session, or throws [io.github.linuxkernel44.mixledger.data.net.ApiException] (Unauthorized when expired). */
    suspend fun me(): StudioSession
    suspend fun logout()
}

class HttpAuthApi(private val api: ApiClient, private val studioJar: ScopedCookieJar) : AuthApi {
    override suspend fun health(): ServerInfo {
        val h = api.get("api/health", HealthDto.serializer())
        return ServerInfo(h.version)
    }

    override suspend fun login(username: String, password: String, code: String): StudioSession {
        val s = api.post("api/auth/login", LoginRequest(username.trim(), password, code.trim()), LoginRequest.serializer(), SessionDto.serializer())
        return StudioSession(s.username, s.csrf)
    }

    override suspend fun me(): StudioSession {
        val s = api.get("api/auth/me", SessionDto.serializer())
        return StudioSession(s.username, s.csrf)
    }

    override suspend fun logout() {
        try {
            api.post("api/auth/logout", null as Unit?, kotlinx.serialization.serializer<Unit>(), OkDto.serializer())
        } finally {
            studioJar.clear() // whatever the server said, this device forgets the session
        }
    }
}

/** Offline sample session: no server, no network. Used by the demo mode. */
class DemoAuthApi : AuthApi {
    override suspend fun health() = ServerInfo("demo")
    override suspend fun login(username: String, password: String, code: String) = StudioSession("alex", "demo")
    override suspend fun me() = StudioSession("alex", "demo")
    override suspend fun logout() = Unit
}
