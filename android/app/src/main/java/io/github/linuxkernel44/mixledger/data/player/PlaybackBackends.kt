package io.github.linuxkernel44.mixledger.data.player

import io.github.linuxkernel44.mixledger.data.net.ApiClient
import io.github.linuxkernel44.mixledger.data.studio.CommentDto
import io.github.linuxkernel44.mixledger.data.studio.CompareDto
import io.github.linuxkernel44.mixledger.data.studio.DemoStudioRepository
import io.github.linuxkernel44.mixledger.data.studio.PeaksDto
import io.github.linuxkernel44.mixledger.data.studio.StreamDto
import io.github.linuxkernel44.mixledger.data.studio.StudioRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal fun versionLabel(no: Int, label: String?) = "v$no" + (label?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")

internal fun PeaksDto.toWaveform() =
    if (ready && peaks.isNotEmpty()) Waveform(true, duration ?: 0.0, peaks.toFloatArray()) else Waveform.Pending

/** The studio's player: every version (published or not) and every reference, straight from the engineer's endpoints. */
class StudioPlaybackBackend(private val api: ApiClient, private val repo: StudioRepository, override val scope: String = "studio") : PlaybackBackend {
    override val canComment = true
    override val isEngineer = true

    override suspend fun sources(songId: Long): SongSources {
        val d = api.get("api/versions/song/$songId/compare", CompareDto.serializer())
        return SongSources(
            versions = d.versions.map { PlaySource(SourceKind.Version, it.id, versionLabel(it.versionNo, it.label), it.file, it.duration) },
            references = d.references.map { PlaySource(SourceKind.Reference, it.id, it.label, "Reference") },
        )
    }

    override suspend fun stream(source: PlaySource): StreamInfo {
        val path = if (source.kind == SourceKind.Version) "api/versions/${source.id}/stream" else "api/references/${source.id}/stream"
        val d = api.get(path, StreamDto.serializer())
        return StreamInfo(d.url, d.lufs)
    }

    override suspend fun waveform(versionId: Long) = api.get("api/versions/$versionId/peaks", PeaksDto.serializer()).toWaveform()

    override suspend fun comments(songId: Long, versionId: Long): List<CommentDto> =
        repo.versions(songId).firstOrNull { it.id == versionId }?.comments.orEmpty()

    override suspend fun addComment(versionId: Long, at: Double, body: String, parentId: Long?) = repo.reply(versionId, parentId, at, body)
    override suspend fun resolveComment(commentId: Long, resolved: Boolean): Boolean { repo.resolveComment(commentId, resolved); return true }
    override suspend fun deleteComment(commentId: Long) = repo.deleteComment(commentId)
}

/** Offline demo: the audio is synthesised on first play, so no server and no bundled copyrighted music. */
class DemoPlaybackBackend(private val repo: DemoStudioRepository) : PlaybackBackend {
    override val canComment = true
    override val isEngineer = true
    override val scope = "demo"

    private val peaksByKey = HashMap<String, FloatArray>()

    private fun specFor(v: io.github.linuxkernel44.mixledger.data.studio.DemoVersion, songId: Long) = SampleAudio.Spec(
        seconds = v.duration,
        bpm = 88.0 + (songId % 7) * 6,
        root = 31 + (songId % 5).toInt() * 2,
        bass = (0.35 + 0.15 * v.no).coerceAtMost(0.95),
        air = (0.75 - 0.08 * v.no).coerceAtLeast(0.25),
        level = (0.5 + 0.06 * v.no).coerceAtMost(0.92),
        seed = v.id.toInt(),
    )

    private fun refSpec(r: io.github.linuxkernel44.mixledger.data.studio.DemoReference) =
        SampleAudio.Spec(seconds = r.duration, bpm = 98.0, root = 36, bass = 0.85, air = 0.7, level = 0.92, seed = r.id.toInt() + 77)

    override suspend fun sources(songId: Long) = SongSources(
        versions = repo.demoVersions(songId).map { PlaySource(SourceKind.Version, it.id, versionLabel(it.no, it.label), it.file, it.duration, it.lufs) },
        references = repo.demoReferences(songId).map { PlaySource(SourceKind.Reference, it.id, it.label, "Reference", it.duration, it.lufs) },
    )

    private suspend fun render(key: String, file: File, spec: SampleAudio.Spec): File = withContext(Dispatchers.Default) {
        synchronized(peaksByKey) {
            if (!file.exists() || !peaksByKey.containsKey(key)) peaksByKey[key] = SampleAudio.ensureFile(file, spec)
        }
        file
    }

    override suspend fun stream(source: PlaySource): StreamInfo {
        val (file, spec, lufs) = when (source.kind) {
            SourceKind.Version -> repo.demoVersionById(source.id).let { v ->
                Triple(File(repo.audioDir, "v${v.id}-g${SampleAudio.REVISION}.wav"), specFor(v, songOf(v.id)), v.lufs)
            }
            SourceKind.Reference -> repo.demoReferenceById(source.id).let { r ->
                Triple(File(repo.audioDir, "r${r.id}-g${SampleAudio.REVISION}.wav"), refSpec(r), r.lufs)
            }
        }
        render(source.key, file, spec)
        return StreamInfo(file.toURI().toString(), lufs)
    }

    private fun songOf(versionId: Long): Long = versionId / 10 // demo ids are 10 * song group, only used to vary tempo and key

    override suspend fun waveform(versionId: Long): Waveform {
        val v = repo.demoVersionById(versionId)
        val key = "v$versionId"
        val file = File(repo.audioDir, "v${v.id}-g${SampleAudio.REVISION}.wav")
        render(key, file, specFor(v, songOf(v.id)))
        val peaks = synchronized(peaksByKey) { peaksByKey.getValue(key) }
        return Waveform(true, v.duration, peaks)
    }

    override suspend fun comments(songId: Long, versionId: Long) = repo.demoComments(versionId)
    override suspend fun addComment(versionId: Long, at: Double, body: String, parentId: Long?) = repo.reply(versionId, parentId, at, body)
    override suspend fun resolveComment(commentId: Long, resolved: Boolean): Boolean { repo.resolveComment(commentId, resolved); return true }
    override suspend fun deleteComment(commentId: Long) = repo.deleteComment(commentId)
}
