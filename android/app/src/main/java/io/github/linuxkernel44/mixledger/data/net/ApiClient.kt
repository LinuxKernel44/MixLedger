package io.github.linuxkernel44.mixledger.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Why a call failed, in terms the UI can act on. */
enum class ApiErrorKind {
    /** Could not reach the server (offline, DNS, TLS, timeout). */
    Network,

    /** 401: the session is missing or expired. */
    Unauthorized,

    /** 403: forbidden, or a CSRF mismatch. */
    Forbidden,

    /** 404. */
    NotFound,

    /** 429: too many attempts. */
    RateLimited,

    /** Any other 4xx. */
    Rejected,

    /** 5xx or an answer we could not understand. */
    Server,
}

class ApiException(val kind: ApiErrorKind, val status: Int, override val message: String, cause: Throwable? = null) :
    Exception(message, cause)

/**
 * Thin JSON client over OkHttp for one server and one *scope* (studio session, a client link, a delivery link).
 *
 * - State-changing requests (anything but GET/HEAD) carry the `X-CSRF-Token` from [csrf], as the web app does.
 * - No `Origin` header is sent: native clients are not browsers, and the server accepts requests without one.
 * - A 401 calls [onUnauthorized] once, so the app can send the user back to the sign-in screen.
 */
class ApiClient(
    val baseUrl: HttpUrl,
    val http: OkHttpClient,
    val json: Json = DefaultJson,
    private val csrf: () -> String? = { null },
    private val onUnauthorized: () -> Unit = {},
    /** Last good answer of every readable GET, served when the server cannot be reached. */
    private val cache: ResponseCache? = null,
    /** Set while an answer came from [cache] (the screens then say they show saved data), cleared by the next live one. */
    private val offline: kotlinx.coroutines.flow.MutableStateFlow<Boolean>? = null,
) {
    /**
     * GET. With a [cache], a successful answer is remembered and, when the server cannot be reached, the remembered
     * answer is used instead. Only network failures fall back: a 401 or a 404 is the truth and is passed on.
     */
    suspend fun <T> get(path: String, serializer: DeserializationStrategy<T>): T {
        val cacheable = cache != null && ResponseCache.isCacheable(path)
        try {
            val text = readText(execute(build("GET", path, null)))
            if (cacheable) cache?.save(path, text)
            offline?.value = false
            return parse(text, serializer, 200)
        } catch (e: ApiException) {
            if (!cacheable || e.kind != ApiErrorKind.Network) throw e
            val saved = cache?.load(path) ?: throw e
            val value = try { parse(saved, serializer, 200) } catch (_: ApiException) { throw e }
            offline?.value = true
            return value
        }
    }

    suspend fun <B, T> post(path: String, body: B?, bodySerializer: KSerializer<B>, serializer: DeserializationStrategy<T>): T =
        decode(execute(build("POST", path, body?.let { json.encodeToString(bodySerializer, it) })), serializer)

    suspend fun <B, T> patch(path: String, body: B, bodySerializer: KSerializer<B>, serializer: DeserializationStrategy<T>): T =
        decode(execute(build("PATCH", path, json.encodeToString(bodySerializer, body))), serializer)

    suspend fun <B, T> put(path: String, body: B, bodySerializer: KSerializer<B>, serializer: DeserializationStrategy<T>): T =
        decode(execute(build("PUT", path, json.encodeToString(bodySerializer, body))), serializer)

    suspend fun <T> delete(path: String, serializer: DeserializationStrategy<T>): T = decode(execute(build("DELETE", path, null)), serializer)

    /** Builds an absolute URL for [path] (for the media player, which fetches by itself). */
    fun url(path: String): HttpUrl = baseUrl.resolve(path.trimStart('/')) ?: baseUrl

    fun build(method: String, path: String, jsonBody: String?): Request {
        val builder = Request.Builder().url(url(path)).header("Accept", "application/json")
        val requestBody: RequestBody? = when {
            jsonBody != null -> jsonBody.toRequestBody(JSON_MEDIA)
            method == "GET" || method == "HEAD" -> null
            else -> EMPTY_JSON
        }
        builder.method(method, requestBody)
        if (method != "GET" && method != "HEAD") csrf()?.let { builder.header("X-CSRF-Token", it) }
        return builder.build()
    }

    suspend fun execute(request: Request, client: OkHttpClient = http): Response {
        val response = try {
            client.newCall(request).await()
        } catch (e: IOException) {
            throw ApiException(ApiErrorKind.Network, 0, "Could not reach the server. Check your connection.", e)
        }
        if (!response.isSuccessful && !response.isRedirect) {
            // Reading a body is blocking network I/O: never on the caller's (often the main) thread.
            val detail = withContext(Dispatchers.IO) { response.use { parseDetail(it.body.string()) } }
            val kind = when (response.code) {
                401 -> ApiErrorKind.Unauthorized
                403 -> ApiErrorKind.Forbidden
                404 -> ApiErrorKind.NotFound
                429 -> ApiErrorKind.RateLimited
                in 400..499 -> ApiErrorKind.Rejected
                else -> ApiErrorKind.Server
            }
            if (kind == ApiErrorKind.Unauthorized) onUnauthorized()
            throw ApiException(kind, response.code, detail ?: defaultMessage(response.code))
        }
        return response
    }

    private suspend fun <T> decode(response: Response, serializer: DeserializationStrategy<T>): T {
        val code = response.code
        return parse(readText(response), serializer, code)
    }

    private suspend fun readText(response: Response): String = withContext(Dispatchers.IO) {
        response.use {
            try {
                it.body.string()
            } catch (e: IOException) {
                throw ApiException(ApiErrorKind.Network, 0, "Could not reach the server. Check your connection.", e)
            }
        }
    }

    private fun <T> parse(text: String, serializer: DeserializationStrategy<T>, code: Int): T = try {
        json.decodeFromString(serializer, text)
    } catch (e: SerializationException) {
        throw ApiException(ApiErrorKind.Server, code, "The server sent an answer the app cannot read.", e)
    }

    private fun parseDetail(body: String): String? = runCatching {
        when (val detail = json.parseToJsonElement(body).jsonObject["detail"]) {
            is JsonPrimitive -> detail.contentOrNull
            // Validation errors: a list of {msg, loc, ...}. Show the first message.
            is JsonArray -> (detail.firstOrNull() as? JsonObject)?.get("msg")?.let { (it as? JsonPrimitive)?.contentOrNull }
            else -> null
        }
    }.getOrNull()

    private fun defaultMessage(code: Int) = when (code) {
        401 -> "You are not signed in."
        403 -> "That is not allowed."
        404 -> "Not found."
        429 -> "Too many attempts. Try again later."
        in 500..599 -> "The server had a problem. Try again in a moment."
        else -> "The request was rejected."
    }

    companion object {
        val DefaultJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_JSON = "{}".toRequestBody(JSON_MEDIA)
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            cont.resume(response)
        }
    })
}
