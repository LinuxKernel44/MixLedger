package io.github.linuxkernel44.mixledger.data.player

import io.github.linuxkernel44.mixledger.data.net.ApiErrorKind
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.studio.CommentDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** A comment written while the server could not be reached. [localId] is negative so it never clashes with a real id. */
@Serializable
data class QueuedComment(
    val localId: Long,
    val scope: String,
    val versionId: Long,
    val at: Double,
    val body: String,
    val parentId: Long?,
    val author: String,
    val createdAt: String,
)

/**
 * Comments waiting for a connection. They are kept on disk (so closing the app loses nothing) and sent in the order they
 * were written as soon as the server answers again. Each comment goes back through the backend that queued it, so it is
 * sent with the same account (studio or client link) it was written under.
 */
class Outbox(private val file: File, private val json: Json = Json { ignoreUnknownKeys = true }) {
    private val lock = Mutex()
    private val flushLock = Mutex()
    private val backends = ConcurrentHashMap<String, PlaybackBackend>()
    private val serializer = ListSerializer(QueuedComment.serializer())

    /** Where a scope's queued comments are sent. Re-registering replaces it (a new sign-in makes a new backend). */
    fun register(scope: String, live: PlaybackBackend) { backends[scope] = live }

    private fun readAll(): MutableList<QueuedComment> =
        runCatching { if (file.exists()) json.decodeFromString(serializer, file.readText()).toMutableList() else mutableListOf() }.getOrDefault(mutableListOf())

    private fun writeAll(list: List<QueuedComment>) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".part")
            tmp.writeText(json.encodeToString(serializer, list))
            tmp.renameTo(file)
        }
    }

    suspend fun add(c: QueuedComment) = withContext(Dispatchers.IO) { lock.withLock { writeAll(readAll() + c) } }

    suspend fun remove(localId: Long) = withContext(Dispatchers.IO) { lock.withLock { writeAll(readAll().filterNot { it.localId == localId }) } }

    suspend fun waiting(scope: String, versionId: Long): List<QueuedComment> =
        withContext(Dispatchers.IO) { lock.withLock { readAll().filter { it.scope == scope && it.versionId == versionId } } }

    suspend fun count(scope: String? = null): Int =
        withContext(Dispatchers.IO) { lock.withLock { readAll().count { scope == null || it.scope == scope } } }

    suspend fun clear(scope: String? = null) = withContext(Dispatchers.IO) {
        lock.withLock { writeAll(if (scope == null) emptyList() else readAll().filterNot { it.scope == scope }) }
    }

    /**
     * Sends what is waiting, oldest first. Stops at the first comment that cannot be sent *yet* (offline, signed out, rate
     * limited, server trouble) and keeps it. A comment the server refuses for good (its version is gone) is dropped so it
     * cannot block the ones behind it. Returns how many were sent.
     */
    suspend fun flush(scope: String? = null): Int = flushLock.withLock {
        var sent = 0
        val queue = withContext(Dispatchers.IO) { lock.withLock { readAll().filter { scope == null || it.scope == scope } } }
        val blocked = HashSet<String>()
        for (q in queue) {
            if (q.scope in blocked) continue
            val backend = backends[q.scope] ?: continue
            try {
                backend.addComment(q.versionId, q.at, q.body, q.parentId?.takeIf { it > 0 })
                remove(q.localId); sent++
            } catch (e: ApiException) {
                when (e.kind) {
                    ApiErrorKind.NotFound, ApiErrorKind.Rejected, ApiErrorKind.Forbidden -> remove(q.localId)
                    else -> blocked += q.scope
                }
            }
        }
        sent
    }
}

/**
 * Lets a comment be written with no connection. It is shown at once (marked "waiting to send") and goes out when the
 * server is reachable again. Everything else passes straight through to [inner].
 */
class QueuingPlaybackBackend(
    private val inner: PlaybackBackend,
    private val outbox: Outbox,
    private val author: () -> String,
    private val clock: () -> java.time.Instant = java.time.Instant::now,
) : PlaybackBackend by inner {
    init { outbox.register(inner.scope, inner) }

    override suspend fun addComment(versionId: Long, at: Double, body: String, parentId: Long?) {
        try {
            inner.addComment(versionId, at, body, parentId)
        } catch (e: ApiException) {
            if (e.kind != ApiErrorKind.Network) throw e
            outbox.add(QueuedComment(-clock().toEpochMilli(), inner.scope, versionId, at, body, parentId, author(), clock().toString()))
        }
    }

    override suspend fun comments(songId: Long, versionId: Long): List<CommentDto> {
        outbox.flush(inner.scope) // back online? send what waits, so the list below already includes it
        val real = inner.comments(songId, versionId)
        val waiting = outbox.waiting(inner.scope, versionId).map {
            CommentDto(it.localId, it.author, false, it.parentId, it.at, it.body, it.createdAt, mine = true, pending = true)
        }
        return (real + waiting).sortedBy { it.at }
    }

    override suspend fun deleteComment(commentId: Long) {
        if (commentId < 0) outbox.remove(commentId) else inner.deleteComment(commentId)
    }

    override suspend fun resolveComment(commentId: Long, resolved: Boolean) = if (commentId < 0) false else inner.resolveComment(commentId, resolved)
}
