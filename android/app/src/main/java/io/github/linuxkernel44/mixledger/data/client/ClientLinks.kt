package io.github.linuxkernel44.mixledger.data.client

import io.github.linuxkernel44.mixledger.data.net.ServerUrlResult
import io.github.linuxkernel44.mixledger.data.net.normalizeServerUrl
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest

enum class LinkKind(val path: String) { Client("p"), Delivery("d") }

/** A private link, taken apart: which kind, which server, and the secret token. */
data class ParsedLink(val kind: LinkKind, val server: HttpUrl, val token: String) {
    /** Stable id for this link on this server (names its cookie jar and its caches). It reveals nothing about the token. */
    val id: String get() = linkId(server, token)
}

sealed interface LinkResult {
    data class Ok(val link: ParsedLink) : LinkResult
    data class Invalid(val reason: String) : LinkResult
}

private val TOKEN = Regex("[A-Za-z0-9_-]{8,128}")

fun linkId(server: HttpUrl, token: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest("${server.host}:${server.port}/$token".toByteArray())
    return digest.take(8).joinToString("") { "%02x".format(it) }
}

/**
 * Understands what a client pastes (or what the system hands over from a tapped link):
 * `https://mixledger.example.com/p/<token>` for a project link, `/d/<token>` for a delivery. A missing scheme is fine,
 * and so are a trailing slash, a query or a fragment.
 */
fun parseLink(input: String, allowCleartext: Boolean = false): LinkResult {
    val text = input.trim()
    if (text.isEmpty()) return LinkResult.Invalid("Paste the private link your engineer sent you.")
    if (text.any { it.isWhitespace() }) return LinkResult.Invalid("That does not look like a link: it contains spaces.")
    val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull()
        ?: return LinkResult.Invalid("That does not look like a link.")
    val segments = url.pathSegments.filter { it.isNotEmpty() }
    val kind = LinkKind.entries.firstOrNull { it.path == segments.firstOrNull() }
    if (segments.size != 2 || kind == null || !TOKEN.matches(segments[1])) {
        return LinkResult.Invalid("That is not a MixLedger private link. It should look like https://your-engineer.com/p/...")
    }
    val server = when (val r = normalizeServerUrl(url.newBuilder().encodedPath("/").query(null).fragment(null).build().toString(), allowCleartext)) {
        is ServerUrlResult.Ok -> r.url
        is ServerUrlResult.Invalid -> return LinkResult.Invalid(r.reason)
    }
    return LinkResult.Ok(ParsedLink(kind, server, segments[1]))
}

/**
 * A link this device has opened. The token is kept (in the encrypted store, like the session cookie it produced) so a
 * session that expired can be renewed silently while the link itself is still valid.
 */
@Serializable
data class SavedLink(
    val id: String,
    val kind: String,
    val server: String,
    val token: String,
    /** Project name (client link) or the delivery's label. */
    val title: String,
    val project: String = "",
    val name: String? = null,
    val csrf: String? = null,
) {
    val linkKind: LinkKind get() = LinkKind.entries.first { it.path == kind }
    val serverUrl: HttpUrl? get() = server.toHttpUrlOrNull()
}
