package io.github.linuxkernel44.mixledger.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.linuxkernel44.mixledger.data.player.PlaySource
import io.github.linuxkernel44.mixledger.data.player.PlaybackBackend
import io.github.linuxkernel44.mixledger.data.player.SongSources
import io.github.linuxkernel44.mixledger.data.player.SourceKind
import io.github.linuxkernel44.mixledger.data.player.StreamInfo
import io.github.linuxkernel44.mixledger.data.player.Waveform
import io.github.linuxkernel44.mixledger.data.player.cacheKey
import io.github.linuxkernel44.mixledger.data.player.matchedGains
import io.github.linuxkernel44.mixledger.data.net.ApiException
import io.github.linuxkernel44.mixledger.data.studio.CommentDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import java.io.File
import kotlin.math.abs

enum class Ab { A, B }

/** What the player is working on: one song, and the server it comes from. */
@Immutable
class TrackInfo(val songId: Long, val songName: String, val subtitle: String, val backend: PlaybackBackend)

@Immutable
data class EngineState(
    val track: TrackInfo? = null,
    val sources: SongSources? = null,
    val main: PlaySource? = null,
    val compare: PlaySource? = null,
    val active: Ab = Ab.A,
    val match: Boolean = false,
    val canMatch: Boolean = false,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val durationMs: Long = 0,
    val waveform: Waveform = Waveform.Pending,
    val waveformPending: Boolean = false,
    val comments: List<CommentDto> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    /** A problem that leaves the main mix playable (for example the comparison could not load). */
    val notice: String? = null,
    /** Playing audio saved on this device because the server could not be reached. */
    val fromCache: Boolean = false,
) {
    val hasTrack get() = track != null
}

/**
 * The audio engine. It owns two players that always run in lockstep: **A** (the main mix, the one the system's media
 * session shows) and **B** (an optional comparison: another version or a reference). Only one is audible at a time;
 * switching is instant because both are already at the same position. Loudness matching lowers the louder one to the
 * level of the quieter, like the web player.
 *
 * Everything here runs on the main thread. Audio that has been played is kept in a size-limited on-disk cache so a
 * mix you already listened to still plays with no connection.
 */
@OptIn(UnstableApi::class)
class MixEngine(context: Context, private val http: Call.Factory, private val cacheBytes: () -> Long = { DEFAULT_CACHE_BYTES }) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val cache: SimpleCache by lazy {
        SimpleCache(File(app.cacheDir, "media"), LeastRecentlyUsedCacheEvictor(cacheBytes()), StandaloneDatabaseProvider(app))
    }

    private fun mediaSourceFactory(): DefaultMediaSourceFactory {
        val upstream = DefaultDataSource.Factory(app, OkHttpDataSource.Factory(http))
        val cached = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DefaultMediaSourceFactory(cached)
    }

    private fun buildPlayer(main: Boolean): ExoPlayer = ExoPlayer.Builder(app)
        .setMediaSourceFactory(mediaSourceFactory())
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 90_000, 1_500, 3_000).build())
        .setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(), main)
        .setHandleAudioBecomingNoisy(main)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .apply { if (main) setWakeMode(C.WAKE_MODE_NETWORK) }
        .build()

    /** The player the system media session wraps. Created on first use. */
    val playerA: ExoPlayer by lazy { buildPlayer(main = true).also { it.addListener(listenerA) } }
    private val playerB: ExoPlayer by lazy { buildPlayer(main = false).also { it.addListener(listenerB) } }
    private var bLoaded = false

    private var lufsA: Double? = null
    private var lufsB: Double? = null
    private var loadJob: Job? = null
    private var compareJob: Job? = null
    private var waveformJob: Job? = null
    private var commentsJob: Job? = null
    private var retriedA = false
    private var retriedB = false
    private var controller: ListenableFuture<MediaController>? = null

    init {
        scope.launch {
            // Keeps B on A's clock. Only a settled B is corrected, and not too often: seeking a player that is still
            // buffering would restart it again and again.
            var lastSeek = 0L
            while (isActive) {
                delay(250)
                if (!bLoaded || !playerA.isPlaying || playerB.playbackState != Player.STATE_READY) continue
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastSeek > 1_500 && abs(playerB.currentPosition - playerA.currentPosition) > 200) {
                    playerB.seekTo(playerA.currentPosition)
                    lastSeek = now
                }
            }
        }
    }

    // ---- listeners -----------------------------------------------------------------------------------------------

    private val listenerA = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (bLoaded) {
                if (playWhenReady) { playerB.seekTo(playerA.currentPosition); playerB.playWhenReady = true } else playerB.playWhenReady = false
            }
            publishPlayback()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (bLoaded && reason == Player.DISCONTINUITY_REASON_SEEK) playerB.seekTo(newPosition.positionMs)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && bLoaded) playerB.playWhenReady = false
            publishPlayback()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) = publishPlayback()

        override fun onPlayerError(error: PlaybackException) {
            val s = _state.value
            val src = s.main ?: return
            // Dropbox links last about four hours: ask for a fresh one once, and carry on where we were.
            if (!retriedA) {
                retriedA = true
                val at = playerA.currentPosition
                val resume = playerA.playWhenReady
                loadJob = scope.launch { prepare(playerA, src, at, resume, isMain = true) }
            } else {
                _state.update { it.copy(error = "This audio could not be played. Check your connection and try again.", loading = false) }
            }
        }
    }

    private val listenerB = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val src = _state.value.compare ?: return
            if (!retriedB) {
                retriedB = true
                val at = playerA.currentPosition
                compareJob = scope.launch { prepare(playerB, src, at, playerA.playWhenReady, isMain = false) }
            } else {
                _state.update { it.copy(compare = null, active = Ab.A, canMatch = false, notice = "The comparison audio could not be played.") }
                bLoaded = false
                applyAudibility()
            }
        }
    }

    private fun publishPlayback() {
        val p = playerA
        _state.update {
            it.copy(
                playing = p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING),
                buffering = p.playbackState == Player.STATE_BUFFERING,
                ended = p.playbackState == Player.STATE_ENDED,
                durationMs = p.duration.takeIf { d -> d != C.TIME_UNSET && d > 0 } ?: it.durationMs,
            )
        }
    }

    // ---- public controls -----------------------------------------------------------------------------------------

    /** Playback position of the main mix, for drawing the playhead. */
    fun positionMs(): Long = if (_state.value.hasTrack) playerA.currentPosition.coerceAtLeast(0) else 0

    /** Opens [songId]'s mix: [versionId] if given (else the latest version) as A. Same song and version: just resumes. */
    fun open(track: TrackInfo, versionId: Long? = null, autoplay: Boolean = true, compareWith: String? = null) {
        val s = _state.value
        if (s.track?.songId == track.songId && s.track.backend === track.backend && s.error == null && s.main != null &&
            (versionId == null || (s.main.kind == SourceKind.Version && s.main.id == versionId))
        ) {
            if (compareWith != null) s.sources?.all?.firstOrNull { it.key == compareWith }?.let(::setCompare)
            if (autoplay) play()
            return
        }
        cancelJobs()
        resetPlayers()
        retriedA = false; retriedB = false; lufsA = null; lufsB = null
        _state.value = EngineState(track = track, loading = true, match = s.match)
        ensureService()
        loadJob = scope.launch {
            val sources = try {
                track.backend.sources(track.songId)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = describe(e)) }
                return@launch
            }
            _state.update { it.copy(sources = sources) }
            val pick = sources.versions.firstOrNull { it.id == versionId } ?: sources.versions.lastOrNull()
            if (pick == null) {
                _state.update { it.copy(loading = false, error = "This song has no mix to play yet.") }
                return@launch
            }
            loadMain(pick, startMs = 0, autoplay = autoplay)
            if (compareWith != null) sources.all.firstOrNull { it.key == compareWith }?.let(::setCompare)
        }
    }

    /** Switches A to another version, keeping the playback position (handy to hear what changed). */
    fun setMain(source: PlaySource) {
        val s = _state.value
        if (source.key == s.main?.key || s.track == null) return
        val at = playerA.currentPosition
        val resume = playerA.playWhenReady
        cancelJobs(keepCompare = true)
        retriedA = false
        loadJob = scope.launch { loadMain(source, at, resume) }
    }

    /** Sets (or clears, with null) the comparison source B. */
    fun setCompare(source: PlaySource?) {
        val s = _state.value
        val track = s.track ?: return
        compareJob?.cancel()
        retriedB = false
        if (source == null || source.key == s.main?.key) {
            bLoaded = false; lufsB = null
            playerB.stop(); playerB.clearMediaItems()
            _state.update { it.copy(compare = null, active = Ab.A, canMatch = false) }
            applyAudibility()
            return
        }
        _state.update { it.copy(compare = source, active = Ab.A, notice = null) }
        compareJob = scope.launch { prepare(playerB, source, playerA.currentPosition, playerA.playWhenReady, isMain = false) }
    }

    fun setActive(which: Ab) {
        if (which == Ab.B && _state.value.compare == null) return
        _state.update { it.copy(active = which) }
        applyAudibility()
    }

    fun setMatch(on: Boolean) { _state.update { it.copy(match = on) }; applyAudibility() }

    fun play() { if (_state.value.hasTrack) playerA.play() }
    fun pause() { if (_state.value.hasTrack) playerA.pause() }
    fun toggle() { if (playerA.playWhenReady && playerA.playbackState != Player.STATE_ENDED) pause() else play() }
    fun seekTo(ms: Long) { if (_state.value.hasTrack) playerA.seekTo(ms.coerceIn(0, _state.value.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)) }
    fun seekBy(deltaMs: Long) = seekTo(playerA.currentPosition + deltaMs)

    /** Closes the player and the system media notification. */
    fun stop() {
        cancelJobs()
        resetPlayers()
        _state.value = EngineState(match = _state.value.match)
        releaseService()
    }

    // ---- comments ------------------------------------------------------------------------------------------------

    fun reloadComments() {
        val s = _state.value
        val track = s.track ?: return
        val v = s.main?.takeIf { it.kind == SourceKind.Version } ?: return
        commentsJob?.cancel()
        commentsJob = scope.launch {
            val list = runCatching { track.backend.comments(track.songId, v.id) }.getOrNull() ?: return@launch
            _state.update { if (it.main?.key == v.key) it.copy(comments = list) else it }
        }
    }

    suspend fun addComment(body: String, atMs: Long = playerA.currentPosition, parentId: Long? = null) {
        val s = _state.value
        val track = s.track ?: return
        val v = s.main?.takeIf { it.kind == SourceKind.Version } ?: return
        track.backend.addComment(v.id, Math.round(atMs / 100.0) / 10.0, body, parentId)
        reloadComments()
    }

    suspend fun resolveComment(id: Long, resolved: Boolean) { _state.value.track?.backend?.resolveComment(id, resolved); reloadComments() }
    suspend fun deleteComment(id: Long) { _state.value.track?.backend?.deleteComment(id); reloadComments() }

    // ---- loading -------------------------------------------------------------------------------------------------

    private suspend fun loadMain(source: PlaySource, startMs: Long, autoplay: Boolean) {
        val track = _state.value.track ?: return
        _state.update { it.copy(main = source, loading = true, error = null, waveform = Waveform.Pending, waveformPending = source.kind == SourceKind.Version, comments = emptyList(), durationMs = ((source.duration ?: 0.0) * 1000).toLong()) }
        // If the comparison was this very version, it is no longer a comparison.
        if (_state.value.compare?.key == source.key) setCompare(null)
        loadWaveform(track, source)
        reloadComments()
        prepare(playerA, source, startMs, autoplay, isMain = true)
    }

    private fun loadWaveform(track: TrackInfo, source: PlaySource) {
        waveformJob?.cancel()
        if (source.kind != SourceKind.Version) return
        waveformJob = scope.launch {
            var attempt = 0
            while (isActive) {
                val w = try { track.backend.waveform(source.id) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (_state.value.main?.key != source.key) return@launch
                if (w != null && w.ready) {
                    _state.update { it.copy(waveform = w, waveformPending = false) }
                    return@launch
                }
                if (++attempt > 20) { _state.update { it.copy(waveformPending = false) }; return@launch }
                delay(8_000)
            }
        }
    }

    private suspend fun prepare(player: ExoPlayer, source: PlaySource, startMs: Long, play: Boolean, isMain: Boolean) {
        val track = _state.value.track ?: return
        val key = source.cacheKey(track.backend.scope)
        var cachedOnly = false
        val info: StreamInfo = try {
            track.backend.stream(source)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isFullyCached(key)) {
                cachedOnly = true
                StreamInfo("https://offline.mixledger.invalid/${key.hashCode().toUInt()}", source.lufs)
            } else {
                if (isMain) _state.update { it.copy(loading = false, error = describe(e)) }
                else _state.update { it.copy(compare = null, canMatch = false, notice = describe(e)) }
                return
            }
        }
        val item = MediaItem.Builder().setUri(info.url).setCustomCacheKey(key).apply {
            if (isMain) setMediaMetadata(MediaMetadata.Builder().setTitle(track.songName).setArtist(source.label).setAlbumTitle(track.subtitle).build())
        }.build()
        player.setMediaItem(item, startMs.coerceAtLeast(0))
        player.prepare()
        if (isMain) {
            lufsA = info.lufs ?: source.lufs
            _state.update { it.copy(loading = false, error = null, fromCache = cachedOnly) }
            player.playWhenReady = play
        } else {
            lufsB = info.lufs ?: source.lufs
            bLoaded = true
            player.playWhenReady = playerA.playWhenReady
        }
        applyAudibility()
    }

    private fun isFullyCached(key: String): Boolean = runCatching {
        val len = androidx.media3.datasource.cache.ContentMetadata.getContentLength(cache.getContentMetadata(key))
        len > 0 && cache.isCached(key, 0, len)
    }.getOrDefault(false)

    private fun applyAudibility() {
        val s = _state.value
        val aOn = s.active == Ab.A || s.compare == null
        val canMatch = s.compare != null && lufsA != null && lufsB != null
        val (ga, gb) = matchedGains(lufsA, lufsB, s.match && canMatch)
        playerA.volume = if (aOn) ga else 0f
        if (bLoaded) playerB.volume = if (aOn) 0f else gb
        if (s.canMatch != canMatch) _state.update { it.copy(canMatch = canMatch) }
    }

    private fun describe(e: Exception): String {
        android.util.Log.w("MixEngine", "Audio request failed: ${e::class.java.simpleName}: ${e.message?.take(120)}")
        return describeForUser(e)
    }

    private fun describeForUser(e: Exception): String = when {
        e is ApiException && e.kind == io.github.linuxkernel44.mixledger.data.net.ApiErrorKind.Network -> "Can't reach the server. Mixes you already listened to still play offline."
        e is ApiException -> e.message
        else -> "Something went wrong loading the audio."
    }

    private fun cancelJobs(keepCompare: Boolean = false) {
        loadJob?.cancel(); waveformJob?.cancel(); commentsJob?.cancel()
        if (!keepCompare) compareJob?.cancel()
    }

    private fun resetPlayers() {
        runCatching { playerA.stop(); playerA.clearMediaItems() }
        if (bLoaded) { playerB.stop(); playerB.clearMediaItems() }
        bLoaded = false
    }

    // ---- system media session ------------------------------------------------------------------------------------

    private fun ensureService() {
        if (controller != null) return
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        controller = MediaController.Builder(app, token).buildAsync()
    }

    private fun releaseService() {
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        app.stopService(Intent(app, PlaybackService::class.java))
    }

    /** Empties the on-disk audio cache (the player must be stopped). */
    fun clearCache() {
        stop()
        runCatching { cache.keys.toList().forEach { cache.removeResource(it) } }
    }

    fun cacheSizeBytes(): Long = runCatching { cache.cacheSpace }.getOrDefault(0L)

    companion object {
        const val DEFAULT_CACHE_BYTES = 768L * 1024 * 1024
    }
}
