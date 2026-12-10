package io.github.linuxkernel44.mixledger.ui.studio

import android.content.Context
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.os.Build

/** The domain placeholder of the generic release: it cannot match anybody's server. */
const val PLACEHOLDER_LINK_HOST = "mixledger.example.com"

/** What Android knows about this app and one domain it declares. */
enum class DomainLink {
    /** The server vouched for the app (assetlinks.json) and Android checked it. */
    Verified,

    /** Not verified, but the person approved the domain in "Open by default". */
    Approved,

    /** Declared by the app, but Android does not send its links here. */
    NotApproved,

    /** Android 11 and older, or the state could not be read. */
    Unknown,
}

class LinkState(val domain: DomainLink, val allowed: Boolean)

/** The verdict shown in Settings: [ok] picks the color, [headline] is one line, [detail] says what to do. */
class LinkAdvice(val ok: Boolean, val headline: String, val detail: String)

/** "https://Studio.Example.com:8443/x" and "studio.example.com" both become "studio.example.com". */
fun normalizeHost(value: String): String =
    value.trim().lowercase().substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':')

/**
 * Compares the domain compiled into the app's manifest (the only one Android can ever send links to: the list cannot be
 * changed while the app runs) with the server the person signed in to, and turns Android's own state into advice.
 */
fun linkAdvice(buildHost: String, serverHost: String?, domain: DomainLink, allowed: Boolean): LinkAdvice {
    val built = normalizeHost(buildHost)
    val server = serverHost?.let(::normalizeHost) ?: built
    if (built == PLACEHOLDER_LINK_HOST && server == built) {
        return LinkAdvice(
            false,
            "This build is not tied to a real domain",
            "It is the generic build, made for a placeholder, so no link can open here. Install the build made for your " +
                "server (APP_LINK_HOST=your.domain), or paste links on the first screen.",
        )
    }
    if (built != server) {
        val what = if (built == PLACEHOLDER_LINK_HOST) "This is the generic build, made for a placeholder domain." else "This build was made for $built."
        return LinkAdvice(
            false,
            "Links for $server will open in the browser",
            "$what Android only sends links to domains an app declares when it is built, so it cannot be added here. " +
                "Install the build made for $server (APP_LINK_HOST=$server), or paste links on the first screen.",
        )
    }
    if (!allowed) {
        return LinkAdvice(false, "Link opening is off for this app", "Open the settings below and turn on \"Open supported links\".")
    }
    return when (domain) {
        DomainLink.Verified -> LinkAdvice(true, "Links for $server open in this app", "Android verified this app for the domain.")
        DomainLink.Approved -> LinkAdvice(true, "Links for $server open in this app", "You approved the domain in Android's settings.")
        DomainLink.NotApproved -> LinkAdvice(
            false,
            "Android is not opening $server links here",
            "Open the settings below, tap \"Add link\" and tick $server. If it is not offered, the server's " +
                "/.well-known/assetlinks.json does not match this app's signature yet.",
        )
        DomainLink.Unknown -> LinkAdvice(true, "Links for $server open in this app", "Android checks the domain by itself when the app is installed.")
    }
}

/** Reads Android 12+'s verification state for the domain built into the app; older versions give [DomainLink.Unknown]. */
fun readLinkState(context: Context): LinkState {
    if (Build.VERSION.SDK_INT < 31) return LinkState(DomainLink.Unknown, true)
    return runCatching {
        val manager = context.getSystemService(DomainVerificationManager::class.java)
        val user = manager.getDomainVerificationUserState(context.packageName) ?: return@runCatching LinkState(DomainLink.Unknown, true)
        val host = normalizeHost(io.github.linuxkernel44.mixledger.BuildConfig.APP_LINK_HOST)
        val domain = when (user.hostToStateMap[host]) {
            DomainVerificationUserState.DOMAIN_STATE_VERIFIED -> DomainLink.Verified
            DomainVerificationUserState.DOMAIN_STATE_SELECTED -> DomainLink.Approved
            DomainVerificationUserState.DOMAIN_STATE_NONE -> DomainLink.NotApproved
            else -> DomainLink.Unknown
        }
        LinkState(domain, user.isLinkHandlingAllowed)
    }.getOrElse { LinkState(DomainLink.Unknown, true) }
}
