package com.neta.player.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.PowerManager
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.PlayerConfigRepository
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.neta.player.data.Track
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

object NetaPlayer {
    var current by mutableStateOf<Track?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var player: ExoPlayer? = null
    private var job: Job? = null
    private var queue = emptyList<Track>()
    private var appContext: Context? = null
    private val scope = MainScope()
    private var connection: ListenableFuture<MediaController>? = null

    private val http by lazy {
        HttpClient(OkHttp) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true })
            }
        }
    }
    private val innerTube by lazy { InnerTube(http) }
    private val extractor by lazy {
        val store = RemotePlayerConfigStore(http, PlayerConfigRepository.disabled())
        InnerTubeExtractor(
            configParser = YtConfigParserImpl(http, innerTube, store),
            cipherService = YouTubeCipherService(http, store),
            innerTube = innerTube
        )
    }

    internal fun exo(context: Context): ExoPlayer = player ?: ExoPlayer.Builder(context.applicationContext)
        .build()
        .also { created ->
            val attributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
            created.setAudioAttributes(attributes, true)
            created.setHandleAudioBecomingNoisy(true)
            created.setWakeMode(C.WAKE_MODE_NETWORK)
            created.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) next()
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlayerError(e: PlaybackException) {
                    error = "Playback: ${e.errorCodeName}"
                }
            })
            player = created
        }

    fun play(context: Context, track: Track, list: List<Track>? = null) {
        val exo = exo(context)
        appContext = context.applicationContext
        if (list != null) queue = list
        if (current?.videoId == track.videoId && error == null) {
            if (!loading) toggle()
            return
        }
        connectSession(context.applicationContext)
        job?.cancel()
        if (exo.isPlaying) exo.pause()
        current = track
        error = null
        loading = true
        val lock = context.applicationContext.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "neta:resolve")
        lock.setReferenceCounted(false)
        lock.acquire(30_000)
        job = scope.launch {
            try {
                val stream = withContext(Dispatchers.IO) { resolve(track.videoId) }
                val source = ProgressiveMediaSource.Factory(sourceFactory(stream))
                    .createMediaSource(mediaItem(track, stream.audioUrl))
                exo.setMediaSource(source)
                exo.prepare()
                exo.play()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "${e.javaClass.simpleName}: ${e.message}"
            }
            loading = false
            if (lock.isHeld) lock.release()
        }
    }

    // Controller ini yang membuat PlaybackService hidup dan menampilkan notifikasi.
    private fun connectSession(context: Context) {
        val existing = connection
        if (existing != null) {
            val alive = !existing.isDone || runCatching { existing.get().isConnected }.getOrDefault(false)
            if (alive) return
            MediaController.releaseFuture(existing)
        }
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        connection = MediaController.Builder(context, token).buildAsync()
    }

    private fun mediaItem(track: Track, url: String): MediaItem {
        val artwork = track.thumbnailUrl?.replace(Regex("w\\d+-h\\d+"), "w544-h544")
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setArtworkUri(artwork?.let { Uri.parse(it) })
            .build()
        return MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(url)
            .setMediaMetadata(metadata)
            .build()
    }

    fun next() = step(1)

    fun previous() {
        val exo = player ?: return
        if (!loading && exo.currentPosition > 3000) exo.seekTo(0) else step(-1)
    }

    private fun step(delta: Int) {
        val context = appContext ?: return
        val index = queue.indexOfFirst { it.videoId == current?.videoId }
        if (index < 0) return
        val target = queue.getOrNull(index + delta) ?: return
        play(context, target)
    }

    fun position(): Long = player?.currentPosition ?: 0L

    fun duration(): Long = player?.duration?.takeIf { it > 0 } ?: 0L

    fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs)
    }

    fun toggle() {
        val exo = player ?: return
        if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
        if (exo.isPlaying) exo.pause() else exo.play()
    }

    private suspend fun resolve(videoId: String): ExtractedStream {
        if (innerTube.visitorData == null) innerTube.visitorData = innerTube.fetchFreshVisitorData()
        return extractor.extract(
            videoId = videoId,
            hints = ContentHints(wantVideo = false)
                .withStreamCapabilities(allowHls = false, allowSabr = false, allowBoundedRange = true),
            audioQuality = AudioQuality.AUTO
        ) ?: error("No stream found")
    }

    private fun sourceFactory(stream: ExtractedStream): DataSource.Factory {
        val http = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(stream.headers)
        stream.headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.let { http.setUserAgent(it.value) }

        val total = stream.contentLengthBytes
        val chunk = stream.rangeChunkSizeBytes
        val chunked = stream.requireBoundedRange || stream.useRangeChunks
        return if (chunked && total != null && chunk > 0) {
            DataSource.Factory { ChunkedDataSource(http.createDataSource(), chunk, total) }
        } else {
            http
        }
    }
}
