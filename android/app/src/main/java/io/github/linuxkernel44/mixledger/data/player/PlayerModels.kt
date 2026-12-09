package io.github.linuxkernel44.mixledger.data.player

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import io.github.linuxkernel44.mixledger.data.studio.CommentDto
import kotlin.math.pow

@Serializable
enum class SourceKind { Version, Reference }

/** One thing the player can play: a mix version or a reference track. */
@Immutable
@Serializable
data class PlaySource(
    val kind: SourceKind,
    val id: Long,
    val label: String,
    val detail: String = "",
    val duration: Double? = null,
    val lufs: Double? = null,
) {
    val key: String get() = (if (kind == SourceKind.Version) "v" else "r") + id

    /** "v3" for "v3 · Warmer low end": what fits on a small button. */
    val shortLabel: String get() = label.substringBefore(" · ")
}

/** What a song offers for listening and comparing. */
@Immutable
@Serializable
data class SongSources(val versions: List<PlaySource>, val references: List<PlaySource>) {
    val all: List<PlaySource> get() = versions + references
}

/** A playable address. [url] is short-lived (Dropbox links last about four hours); [cacheKey] is stable. */
@Immutable
data class StreamInfo(val url: String, val lufs: Double?)

@Immutable
@Serializable
class Waveform(val ready: Boolean, val duration: Double, val peaks: FloatArray) {
    companion object {
        val Pending = Waveform(false, 0.0, FloatArray(0))
    }
}

/** Everything the player asks of a server (or of the demo): sources, streams, waveform and comments. */
interface PlaybackBackend {
    /** True for the engineer (studio or demo): may resolve any comment and delete any comment. Clients delete only their own. */
    val isEngineer: Boolean get() = false

    /** Whether the signed-in party may add comments (a client link without a name may not yet). */
    val canComment: Boolean

    /** Scope label used to keep caches of different servers/links apart. */
    val scope: String

    suspend fun sources(songId: Long): SongSources
    suspend fun stream(source: PlaySource): StreamInfo
    suspend fun waveform(versionId: Long): Waveform
    suspend fun comments(songId: Long, versionId: Long): List<CommentDto>
    suspend fun addComment(versionId: Long, at: Double, body: String, parentId: Long?)

    /** Engineer only: mark a comment resolved or not. Returns false when this backend cannot. */
    suspend fun resolveComment(commentId: Long, resolved: Boolean): Boolean = false

    suspend fun deleteComment(commentId: Long)
}

/**
 * Stable cache key for a source's audio. It must not change between visits (the same listening must hit the same cache),
 * so it uses only what every server answer carries: the scope, the source and its length. A replaced file almost always
 * has another length; the cache is also size-limited, so a stale copy does not live long.
 */
fun PlaySource.cacheKey(scope: String): String = "$scope:$key:${duration?.let { "%.1f".format(java.util.Locale.ROOT, it) } ?: "-"}"

/**
 * Linear gains (A, B) that bring both sources to the level of the quieter one, as the web player does. Without both
 * loudness values, or with matching off, both stay at full level.
 */
fun matchedGains(lufsA: Double?, lufsB: Double?, match: Boolean): Pair<Float, Float> {
    if (!match || lufsA == null || lufsB == null) return 1f to 1f
    val quiet = minOf(lufsA, lufsB)
    fun g(l: Double) = 10.0.pow((quiet - l) / 20.0).coerceAtMost(1.0).toFloat()
    return g(lufsA) to g(lufsB)
}
