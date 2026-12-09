package io.github.linuxkernel44.mixledger.data.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Result of cleaning up what the user typed in the server field. */
sealed interface ServerUrlResult {
    data class Ok(val url: HttpUrl) : ServerUrlResult
    data class Invalid(val reason: String) : ServerUrlResult
}

/**
 * Turns "mixledger.example.com", "https://mixledger.example.com/some/page?x=1" and the like into the bare origin
 * `https://mixledger.example.com/`. The app only ever talks to the root of a server, so paths and queries are dropped.
 *
 * Plain `http` is refused unless [allowCleartext] is true (debug builds), because the session cookie is Secure and
 * the whole point of the app is private client work.
 */
fun normalizeServerUrl(input: String, allowCleartext: Boolean = false): ServerUrlResult {
    var text = input.trim()
    if (text.isEmpty()) return ServerUrlResult.Invalid("Enter the address of your MixLedger server.")
    if (text.any { it.isWhitespace() }) return ServerUrlResult.Invalid("The address cannot contain spaces.")
    if ("://" !in text) text = "https://$text"
    val url = text.toHttpUrlOrNull() ?: return ServerUrlResult.Invalid("That does not look like a valid address.")
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
        return ServerUrlResult.Invalid("Remove the user name and password from the address.")
    }
    if (url.scheme == "http" && !allowCleartext) {
        return ServerUrlResult.Invalid("The server must use HTTPS.")
    }
    if ('.' !in url.host && url.host != "localhost" && !url.host.contains(':')) {
        return ServerUrlResult.Invalid("Enter a full domain name, for example mixledger.example.com.")
    }
    return ServerUrlResult.Ok(url.newBuilder().encodedPath("/").query(null).fragment(null).build())
}
