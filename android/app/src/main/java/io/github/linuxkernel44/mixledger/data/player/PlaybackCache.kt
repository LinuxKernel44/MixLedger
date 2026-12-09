package io.github.linuxkernel44.mixledger.data.player

import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.studio.CommentDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/** Small JSON files on disk (in the cache directory, so the system or the user may clear them). */
class PlaybackStore(private val dir: File, private val json: Json = Json { ignoreUnknownKeys = true }) {
    private fun file(key: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        return File(dir, "$name.json")
    }

    suspend fun <T> save(key: String, serializer: KSerializer<T>, value: T) = withContext(Dispatchers.IO) {
        runCatching {
            dir.mkdirs()
            val target = file(key)
            val tmp = File(dir, target.name + ".part")
            tmp.writeText(json.encodeToString(serializer, value))
            tmp.renameTo(target)
        }
    }

    suspend fun <T> load(key: String, serializer: KSerializer<T>): T? = withContext(Dispatchers.IO) {
        runCatching { file(key).takeIf { it.exists() }?.readText()?.let { json.decodeFromString(serializer, it) } }.getOrNull()
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }
}

/**
 * Remembers what the player last learned about a song (its versions, waveforms and comments), so a mix you already
 * listened to opens again with no connection. Only "could not reach the server" falls back to the saved copy; every
 * other error (signed out, not found...) is real and is passed on.
 */
class CachingPlaybackBackend(private val inner: PlaybackBackend, private val store: PlaybackStore) : PlaybackBackend by inner {
    private suspend fun <T> remembered(key: String, serializer: KSerializer<T>, worth: (T) -> Boolean = { true }, fetch: suspend () -> T): T =
        try {
            fetch().also { if (worth(it)) store.save("${inner.scope}:$key", serializer, it) }
        } catch (e: ApiException) {
            if (e.kind != ApiErrorKind.Network) throw e
            store.load("${inner.scope}:$key", serializer) ?: throw e
        }

    override suspend fun sources(songId: Long): SongSources {
        val s = remembered("sources:$songId", SongSources.serializer()) { inner.sources(songId) }
        // Some servers only tell the loudness when a stream is requested: fill in what we learned before.
        suspend fun fill(l: List<PlaySource>) = l.map { src -> if (src.lufs != null) src else store.load("${inner.scope}:lufs:${src.key}", Double.serializer())?.let { src.copy(lufs = it) } ?: src }
        return SongSources(fill(s.versions), fill(s.references))
    }

    override suspend fun stream(source: PlaySource): StreamInfo {
        val info = inner.stream(source)
        info.lufs?.let { store.save("${inner.scope}:lufs:${source.key}", Double.serializer(), it) }
        return info
    }

    override suspend fun waveform(versionId: Long) =
        remembered("waveform:$versionId", Waveform.serializer(), worth = { it.ready }) { inner.waveform(versionId) }

    override suspend fun comments(songId: Long, versionId: Long): List<CommentDto> =
        remembered("comments:$versionId", ListSerializer(CommentDto.serializer())) { inner.comments(songId, versionId) }
}
