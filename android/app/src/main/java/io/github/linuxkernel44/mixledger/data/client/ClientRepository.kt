package io.github.linuxkernel44.mixledger.data.client

import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.net.OkDto
import io.github.linuxkernel44.mixledger.data.player.CachingPlaybackBackend
import io.github.linuxkernel44.mixledger.data.player.ClientPlaybackBackend
import io.github.linuxkernel44.mixledger.data.player.DemoClientPlaybackBackend
import io.github.linuxkernel44.mixledger.data.player.PlaybackBackend
import io.github.linuxkernel44.mixledger.data.player.PlaybackStore
import io.github.linuxkernel44.mixledger.data.studio.DemoStudioRepository
import io.github.linuxkernel44.mixledger.data.studio.SongStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Everything the client screens need from the server behind one private project link (or from the demo). */
interface ClientRepository {
    val isDemo: Boolean get() = false
    val project: String

    /** The visitor's name. Null until they have told us, and the app asks before showing anything. */
    val name: StateFlow<String?>
    val playback: PlaybackBackend

    suspend fun identify(name: String): String
    suspend fun songs(): List<ClientSong>
    suspend fun song(id: Long): ClientSongDetail

    /** Approves or sends back the latest version. Returns the song's new state. */
    suspend fun decide(songId: Long, versionId: Long, approve: Boolean, note: String): DecisionDto

    /** Self-service erasure of the visitor's name, comments and approvals (the link stops working on this device). */
    suspend fun forget()
}

class HttpClientRepository(
    private val api: ApiClient,
    override val project: String,
    initialName: String?,
    scope: String,
    store: PlaybackStore?,
    outbox: io.github.linuxkernel44.mixledger.data.player.Outbox? = null,
    /** Called with the name the server accepted, so the saved link remembers it (the welcome screen is not shown again). */
    private val onIdentified: (String) -> Unit = {},
) : ClientRepository {
    private val _name = MutableStateFlow(initialName)
    override val name: StateFlow<String?> = _name.asStateFlow()

    override val playback: PlaybackBackend = ClientPlaybackBackend(api, scope)
        .let { live -> if (store != null) CachingPlaybackBackend(live, store) else live }
        .let { cached -> if (outbox != null) io.github.linuxkernel44.mixledger.data.player.QueuingPlaybackBackend(cached, outbox, author = { _name.value ?: "You" }) else cached }

    override suspend fun identify(name: String): String {
        val n = api.post("api/client/identify", NameBody(name.trim()), NameBody.serializer(), NameDto.serializer()).name
        _name.value = n
        onIdentified(n)
        return n
    }

    override suspend fun songs() = api.get("api/client/songs", kotlinx.serialization.builtins.ListSerializer(ClientSong.serializer()))
    override suspend fun song(id: Long) = api.get("api/client/songs/$id", ClientSongDetail.serializer())

    override suspend fun decide(songId: Long, versionId: Long, approve: Boolean, note: String) = api.post(
        "api/client/songs/$songId/" + if (approve) "approve" else "request-changes",
        DecisionBody(versionId, note.trim()), DecisionBody.serializer(), DecisionDto.serializer(),
    )

    override suspend fun forget() {
        api.post("api/client/forget", null as Unit?, kotlinx.serialization.serializer<Unit>(), OkDto.serializer())
    }
}

/** The client's view of the demo studio, so the two stay consistent (a decision here shows up in the studio). */
class DemoClientRepository(private val studio: DemoStudioRepository, initialName: String? = "Nora") : ClientRepository {
    override val isDemo = true
    override val project: String get() = studio.demoClientProject()
    private val _name = MutableStateFlow(initialName)
    override val name: StateFlow<String?> = _name.asStateFlow()
    override val playback: PlaybackBackend by lazy { DemoClientPlaybackBackend(studio, _name) }

    override suspend fun identify(name: String): String = name.trim().take(40).also { _name.value = it }

    override suspend fun songs() = studio.demoClientSongs().map { s ->
        val latest = s.versions.last()
        ClientSong(s.id, s.name, clientStatusLabel(s.status.wire), s.status.wire, latest.no, latest.label.orEmpty(), s.sentAt)
    }

    override suspend fun song(id: Long): ClientSongDetail {
        val s = studio.demoClientSongs().first { it.id == id }
        return ClientSongDetail(
            s.id, s.name, clientStatusLabel(s.status.wire), s.status.wire,
            versions = s.versions.map { ClientVersion(it.id, it.no, it.file, s.sentAt, it.duration, it.label, if (it.no >= 3) "Lower low end, a touch more air on the vocal." else null, it.lufs) },
            references = studio.demoPublishedReferences(id).map { ClientReference(it.id, it.label, it.lufs) },
            latestVersionId = s.versions.last().id,
        )
    }

    override suspend fun decide(songId: Long, versionId: Long, approve: Boolean, note: String): DecisionDto {
        studio.demoDecide(songId, versionId, if (approve) "approved" else "changes_requested", note, _name.value ?: "Client")
        val s = if (approve) SongStatus.Approved else SongStatus.Revision
        return DecisionDto(clientStatusLabel(s.wire), s.wire)
    }

    override suspend fun forget() { _name.value = null }
}
