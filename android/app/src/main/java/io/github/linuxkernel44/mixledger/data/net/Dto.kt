package io.github.linuxkernel44.mixledger.data.net

import kotlinx.serialization.Serializable

@Serializable
data class HealthDto(val status: String, val version: String? = null)

@Serializable
data class LoginRequest(val username: String, val password: String, val code: String)

/** Answer of `POST /api/auth/login` and `GET /api/auth/me`. */
@Serializable
data class SessionDto(val username: String, val csrf: String)

@Serializable
data class OkDto(val ok: Boolean = true)
