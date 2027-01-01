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
import androidx.media3.exoplayer.source.MediaSource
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
import com.neta.player.data.LibraryStore
import com.neta.player.data.Track
import com.neta.player.data.radioFor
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
    private var queue by mutableStateOf(emptyList<Track>())

    val upcoming: List<Track>
        get() = queue.drop(currentIndex() + 1)

    val items: List<Track> get() = queue
    val index: Int get() = currentIndex()

    // Lagu yang ditambahkan otomatis oleh radio (bagian AutoPlay).
    private var autoIds by mutableStateOf(emptySet<String>())
    val upNext: List<Track> get() = upcoming.filter { it.videoId !in autoIds }
    val autoPlay: List<Track> get() = upcoming.filter { it.videoId in autoIds }

    // ---- Mode pemutaran ----
    var autoplayOn by mutableStateOf(true)
        private set
    var shuffle by mutableStateOf(false)
        private set
    // 0 = mati, 1 = ulang semua, 2 = ulang satu lagu
    var repeatMode by mutableStateOf(0)
        private set
    private var originalTail: List<String>? = null
    // Lagu yang dihapus pengguna tidak boleh dikembalikan oleh radio; topUp = pengganti yang tertunda.
    private var removedIds = emptySet<String>()
    private var topUp = 0

    // Hapusan terakhir dari antrean, untuk fitur Undo.
    class Removed(val track: Track, val index: Int, val wasAuto: Boolean, val token: Long)

    var lastRemoved by mutableStateOf<Removed?>(null)
        private set
    private var replacementIds = emptyList<String>()

    fun dismissUndo() {
        lastRemoved = null
    }

    // Kembalikan lagu yang baru dihapus ke tempat semula; lagu pengganti dari radio ikut dibatalkan.
    fun undoRemove() {
        val r = lastRemoved ?: return
        lastRemoved = null
        val pending = replacementIds.isEmpty() && topUp > 0
        removedIds = removedIds - r.track.videoId
        mutateQueue {
            var list = queue
            if (replacementIds.isNotEmpty()) {
                val ids = replacementIds.toSet()
                list = list.filter { it.videoId !in ids }
            }
            if (list.none { it.videoId == r.track.videoId }) {
                val cur = list.indexOfFirst { it.videoId == current?.videoId }
                val at = r.index.coerceIn(cur + 1, list.size)
                list = list.take(at) + r.track + list.drop(at)
                if (r.wasAuto) autoIds = autoIds + r.track.videoId
            }
            queue = list
        }
        replacementIds = emptyList()
        if (pending) {
            topUp = (topUp - 1).coerceAtLeast(0)
            if (topUp == 0) radioJob?.cancel()
        }
    }

    // Antrean kosong padahal AutoPlay menyala: isi dari radio.
    fun ensureQueue() {
        if (autoplayOn && current != null && upcoming.isEmpty()) refill()
    }

    // Ubah antrean; bila lagu berikutnya ikut berubah, buang yang sudah disiapkan lalu siapkan ulang.
    private fun mutateQueue(change: () -> Unit) {
        val before = queue.getOrNull(currentIndex() + 1)?.videoId
        change()
        val after = queue.getOrNull(currentIndex() + 1)?.videoId
        if (before != after) {
            clearPrepared()
            prepareNext()
        }
    }

    fun toggleAutoplay() {
        autoplayOn = !autoplayOn
        if (autoplayOn) {
            refill()
        } else {
            radioJob?.cancel()
            mutateQueue {
                val cur = currentIndex()
                queue = queue.filterIndexed { i, t -> i <= cur || t.videoId !in autoIds }
            }
        }
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        mutateQueue {
            val cur = currentIndex()
            if (cur >= 0) {
                val head = queue.take(cur + 1)
                val tail = queue.drop(cur + 1)
                if (shuffle) {
                    originalTail = tail.map { it.videoId }
                    val mine = tail.filter { it.videoId !in autoIds }.shuffled()
                    val auto = tail.filter { it.videoId in autoIds }.shuffled()
                    queue = head + mine + auto
                } else {
                    val order = originalTail
                    if (order != null) {
                        val rank = order.withIndex().associate { it.value to it.index }
                        queue = head + tail.sortedBy { rank[it.videoId] ?: Int.MAX_VALUE }
                    }
                    originalTail = null
                }
            }
        }
    }

    fun cycleRepeat() {
        repeatMode = (repeatMode + 1) % 3
        player?.repeatMode = if (repeatMode == 2) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (repeatMode == 2) clearPrepared() else prepareNext()
    }

    // Tambah lagu dari mana pun ke antrean: next = true -> diputar setelah lagu sekarang,
    // false -> di akhir antrean pengguna (sebelum AutoPlay). False bila belum ada lagu yang diputar.
    fun enqueue(track: Track, next: Boolean): Boolean {
        val curId = current?.videoId ?: return false
        if (track.videoId == curId) return true
        removedIds = removedIds - track.videoId
        mutateQueue {
            val base = queue.filter { it.videoId != track.videoId }
            val curIdx = base.indexOfFirst { it.videoId == curId }
            var at = curIdx + 1
            if (!next) {
                for (i in curIdx + 1 until base.size) {
                    if (base[i].videoId !in autoIds) at = i + 1
                }
            }
            queue = base.take(at) + track + base.drop(at)
            autoIds = autoIds - track.videoId
        }
        return true
    }

    // Lagu AutoPlay dijadikan bagian antrean pengguna (setelah lagu antrean pengguna yang terakhir).
    fun addToQueue(videoId: String) {
        val idx = queue.indexOfFirst { it.videoId == videoId }
        if (idx <= currentIndex()) return
        mutateQueue {
            val track = queue[idx]
            val rest = queue.filterIndexed { i, _ -> i != idx }
            var insertAt = currentIndex() + 1
            for (i in currentIndex() + 1 until rest.size) {
                if (rest[i].videoId !in autoIds) insertAt = i + 1
            }
            queue = rest.take(insertAt) + track + rest.drop(insertAt)
            autoIds = autoIds - videoId
        }
    }

    // Pindahkan lagu ke urutan paling depan (diputar setelah lagu sekarang).
    fun playNext(videoId: String) {
        val idx = queue.indexOfFirst { it.videoId == videoId }
        if (idx <= currentIndex()) return
        mutateQueue {
            val track = queue[idx]
            val rest = queue.filterIndexed { i, _ -> i != idx }
            val at = currentIndex() + 1
            queue = rest.take(at) + track + rest.drop(at)
            autoIds = autoIds - videoId
        }
    }

    // Hanya lagu yang belum diputar yang bisa dihapus.
    fun removeFromQueue(videoId: String) {
        val idx = queue.indexOfFirst { it.videoId == videoId }
        if (idx <= currentIndex()) return
        lastRemoved = Removed(queue[idx], idx, videoId in autoIds, System.nanoTime())
        replacementIds = emptyList()
        removedIds = removedIds + videoId
        mutateQueue { queue = queue.filter { it.videoId != videoId } }
        // Aturan hapus 1, tambah 1: ambil satu lagu pengganti dari radio.
        if (autoplayOn) {
            topUp += 1
            refill(limit = topUp)
        }
    }
    private var radioJob: Job? = null
    private var prefetchJob: Job? = null
    private var prefetchingId: String? = null
    private var preparedId: String? = null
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
    internal fun lyricsInnerTube(): InnerTube = innerTube
    fun isCrossfading(): Boolean = fading
    private val extractor by lazy {
        val store = RemotePlayerConfigStore(http, PlayerConfigRepository.disabled())
        InnerTubeExtractor(
            configParser = YtConfigParserImpl(http, innerTube, store),
            cipherService = YouTubeCipherService(http, store),
            innerTube = innerTube
        )
    }

    // Buffer sampai 4 menit: satu lagu terisi penuh cepat, sehingga lagu berikutnya mulai dimuat lebih awal.
    private fun deepBuffer() = androidx.media3.exoplayer.DefaultLoadControl.Builder()
        .setBufferDurationsMs(30_000, 240_000, 2_500, 5_000)
        .build()

    private val sweeps = java.util.WeakHashMap<ExoPlayer, SweepFilter>()

    // Pemutar dengan filter Sweep di audio sink; selain itu sama seperti bawaan.
    private fun sweepRenderers(context: Context, sweep: SweepFilter): androidx.media3.exoplayer.RenderersFactory =
        object : androidx.media3.exoplayer.DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): androidx.media3.exoplayer.audio.AudioSink =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setAudioProcessors(arrayOf<androidx.media3.common.audio.AudioProcessor>(sweep, SpectrumTap(), EqProcessor()))
                    .setAudioTrackBufferSizeProvider(
                        androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider.Builder()
                            .setMinPcmBufferDurationUs(100_000)
                            .setMaxPcmBufferDurationUs(200_000)
                            .setPcmBufferMultiplicationFactor(1)
                            .build()
                    )
                    .build()
        }

    private val musicAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    // Pemutar dibuat sama persis; hanya yang aktif (player) yang boleh mengubah status aplikasi.
    private fun buildPlayer(context: Context, focus: Boolean): ExoPlayer {
        val sweep = SweepFilter()
        val created = ExoPlayer.Builder(context.applicationContext, sweepRenderers(context.applicationContext, sweep))
            .setLoadControl(deepBuffer())
            .build()
        sweeps[created] = sweep
        Eq.init(context.applicationContext)
        created.setAudioAttributes(musicAttributes, focus)
        com.neta.player.data.UiPrefs.init(context)
        com.neta.player.data.AiFilter.init(context)
        com.neta.player.data.SkipMemory.init(context)
        watchHeadset(context.applicationContext)
        created.setHandleAudioBecomingNoisy(com.neta.player.data.UiPrefs.headsetPause)
        created.skipSilenceEnabled = com.neta.player.data.UiPrefs.skipSilence
        created.setWakeMode(C.WAKE_MODE_NETWORK)
        created.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (created !== player) return
                if (playbackState == Player.STATE_ENDED) {
                    dbg("ENDED track=${current?.videoId} prepared=$preparedId items=${created.mediaItemCount} pos=${created.currentPosition} dur=${created.duration}")
                    if (sleepAtTrackEnd) finishSleep(pause = false) else next()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (created !== player) return
                resetSpeedPitch()
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) skipId = null
                dbg("transition reason=$reason media=${mediaItem?.mediaId} current=${current?.videoId} prepared=$preparedId")
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                    mediaItem?.mediaId == preparedId
                ) {
                    advanced()
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (created !== player) return
                isPlaying = playing
                dbg("isPlaying=$playing state=${created.playbackState} pos=${created.currentPosition}")
                if (playing) ensureCrossfadeLoop()
                if (playing) ensureSkipLoop()
                save()
                if (playing) current?.let { LibraryStore.addHistory(it) }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (created !== player) return
                dbg("playWhenReady=$playWhenReady reason=$reason state=${created.playbackState}")
                noisyAt = if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
                    android.os.SystemClock.elapsedRealtime() else 0L
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int
            ) {
                if (created !== player || reason != Player.DISCONTINUITY_REASON_SEEK) return
                if (oldPosition.mediaItemIndex == newPosition.mediaItemIndex) {
                    userSeek(oldPosition.positionMs, newPosition.positionMs)
                }
            }

            override fun onPlayerError(e: PlaybackException) {
                if (created !== player) return
                dbg("error ${e.errorCodeName}")
                error = "Playback: ${e.errorCodeName}"
                offline = appContext?.let { !isOnline(it) } ?: false
            }
        })
        return created
    }

    internal fun exo(context: Context): ExoPlayer = player ?: buildPlayer(context, true).also {
        LibraryStore.init(context)
        player = it
    }

    // ---- Sleep timer ----
    // sleepEndsAt: waktu habis (elapsedRealtime), 0 = tidak ada timer menit.
    var sleepEndsAt by mutableStateOf(0L)
        private set
    var sleepFinishSong by mutableStateOf(false)
        private set
    var sleepAtTrackEnd by mutableStateOf(false)
        private set

    private val sleepHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val sleepTick = object : Runnable {
        override fun run() {
            if (sleepEndsAt == 0L) return
            val left = sleepEndsAt - android.os.SystemClock.elapsedRealtime()
            if (left <= 0L) {
                if (sleepFinishSong) {
                    armEndOfTrack()
                    return
                }
                finishSleep()
                return
            }
            // Volume turun pelan di 10 detik terakhir.
            player?.volume = if (!sleepFinishSong && left < 10_000L) left / 10_000f else 1f
            sleepHandler.postDelayed(this, if (!sleepFinishSong && left < 10_000L) 100L else 1000L)
        }
    }
    private val sleepListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (sleepAtTrackEnd && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) finishSleep()
        }
    }

    fun sleepAfter(minutes: Int, finishSong: Boolean = false) {
        cancelSleep()
        sleepFinishSong = finishSong
        sleepEndsAt = android.os.SystemClock.elapsedRealtime() + minutes * 60_000L
        sleepHandler.postDelayed(sleepTick, 1000L)
    }

    fun sleepAtEndOfTrack() {
        cancelSleep()
        sleepAtTrackEnd = true
        player?.addListener(sleepListener)
    }

    // Waktu habis pada mode End of song: lagu dihabiskan dulu, lalu berhenti.
    private fun armEndOfTrack() {
        sleepHandler.removeCallbacks(sleepTick)
        sleepEndsAt = 0L
        sleepFinishSong = false
        sleepAtTrackEnd = true
        player?.addListener(sleepListener)
    }

    fun cancelSleep() = finishSleep(pause = false)

    private fun finishSleep(pause: Boolean = true) {
        sleepHandler.removeCallbacks(sleepTick)
        sleepEndsAt = 0L
        sleepAtTrackEnd = false
        sleepFinishSong = false
        player?.removeListener(sleepListener)
        if (pause) player?.pause()
        player?.volume = 1f
    }

    fun play(context: Context, track: Track) {
        val exo = exo(context)
        appContext = context.applicationContext
        com.neta.player.data.Downloads.init(context)
        if (current?.videoId == track.videoId && error == null && restoredPos == null) {
            if (!loading) {
                dbg("play: lagu sama -> toggle, track=${track.videoId}")
                toggle()
            }
            return
        }
        connectSession(context.applicationContext)
        dbg("play: ${track.videoId} current=${current?.videoId} prepared=$preparedId")
        job?.cancel()
        if (exo.isPlaying) exo.pause()
        clearPrepared()
        val resume = if (restoredId == track.videoId) restoredPos else null
        restoredPos = null
        restoredId = null
        current = track
        save(0L)
        if (queue.indexOfFirst { it.videoId == track.videoId } >= queue.size - 3) refill()
        error = null
        offline = false
        loading = true
        val lock = context.applicationContext.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "neta:resolve")
        lock.setReferenceCounted(false)
        lock.acquire(30_000)
        job = scope.launch {
            try {
                val local = com.neta.player.data.Downloads.uriFor(track.videoId)
                if (local != null) {
                    exo.setMediaSource(localSource(track, local))
                    infoById[track.videoId] =
                        "Downloaded \u00B7 " + (com.neta.player.data.Downloads.qualityOf(track.videoId) ?: "offline")
                } else {
                    val stream = withContext(Dispatchers.IO) { resolve(track.videoId) }
                    exo.setMediaSource(mediaSource(track, stream))
                    infoById[track.videoId] = describe(stream)
                }
                exo.prepare()
                if (resume != null && resume > 0) exo.seekTo(resume)
                exo.play()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "${e.javaClass.simpleName}: ${e.message}"
                offline = !isOnline(context)
                if (offline) {
                    android.widget.Toast.makeText(
                        context.applicationContext, "No internet connection", android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
            loading = false
            if (lock.isHeld) lock.release()
            prepareNext()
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
            .setArtworkUri(
                artwork?.let {
                    com.neta.player.data.CoverDisk.cachedFile(it)?.let { f -> Uri.fromFile(f) } ?: Uri.parse(it)
                }
            )
            .build()
        return MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(url)
            .setMediaMetadata(metadata)
            .build()
    }

    // Putar daftar (playlist/favorit) berurutan; sesudahnya disambung radio.
    fun playAll(context: Context, tracks: List<Track>, start: Int = 0) {
        val first = tracks.getOrNull(start) ?: return
        appContext = context.applicationContext
        radioJob?.cancel()
        queue = tracks.drop(start)
        originalTail = null
        removedIds = emptySet()
        topUp = 0
        lastRemoved = null
        if (shuffle) {
            originalTail = queue.drop(1).map { it.videoId }
            queue = queue.take(1) + queue.drop(1).shuffled()
        }
        autoIds = emptySet()
        play(context, first)
    }

    // Putar daftar penuh: mulai dari lagu yang dipilih; lagu sebelumnya diputar setelah lagu terakhir.
    // Radio ditambahkan di belakang oleh refill() biasa, jadi baru masuk setelah semua lagu daftar.
    fun playCycle(context: Context, tracks: List<Track>, start: Int) {
        if (start !in tracks.indices) return
        playAll(context, tracks.drop(start) + tracks.take(start), 0)
    }

    fun next() {
        rememberOutro()
        dbg("next()")
        step(1)
    }

    fun previous() {
        if (currentIndex() > 0) step(-1) else player?.seekTo(0)
    }

    // Lagu pilihan pengguna: riwayat dipertahankan, antrean sesudahnya diganti radio.
    fun select(context: Context, track: Track) {
        appContext = context.applicationContext
        if (current?.videoId != track.videoId) {
            radioJob?.cancel()
            // Dari luar antrean: riwayat sebelumnya dibuang, mulai antrean baru dari lagu ini.
            queue = listOf(track)
            autoIds = emptySet()
            removedIds = emptySet()
            topUp = 0
            lastRemoved = null
        }
        play(context, track)
    }

    private fun currentIndex() = queue.indexOfFirst { it.videoId == current?.videoId }

    private fun step(delta: Int) {
        dbg("step($delta) cur=${current?.videoId} idx=${currentIndex()} size=${queue.size} prepared=$preparedId loading=$loading error=$error")
        cancelCrossfade()
        val context = appContext ?: return
        val index = currentIndex()
        if (index < 0) return
        val target = queue.getOrNull(index + delta)
        val exo = player
        if (delta > 0 && exo != null && !loading && error == null &&
            target != null && target.videoId == preparedId && exo.hasNextMediaItem()
        ) {
            exo.seekToNextMediaItem()
            exo.play()
            return
        }
        if (target != null) {
            play(context, target)
        } else if (delta > 0) {
            if (repeatMode == 1) queue.firstOrNull()?.let { play(context, it) }
            else if (autoplayOn) refill(advance = true)
        }
    }

    private fun mediaSource(track: Track, stream: ExtractedStream): MediaSource {
        streams[track.videoId] = stream
        if (streams.size > 8) streams.remove(streams.keys.first())
        return ProgressiveMediaSource.Factory(sourceFactory(stream))
            .createMediaSource(mediaItem(track, stream.audioUrl))
    }

    // Ambil stream lagu berikutnya selagi lagu sekarang masih diputar.
    private fun prepareNext() {
        val exo = player ?: return
        if (loading || error != null || preparedId != null || repeatMode == 2) return
        val seed = current ?: return
        val target = queue.getOrNull(currentIndex() + 1) ?: return
        if (prefetchJob?.isActive == true && prefetchingId == target.videoId) return
        prefetchJob?.cancel()
        prefetchingId = target.videoId
        prefetchJob = scope.launch {
            val localFile = com.neta.player.data.Downloads.uriFor(target.videoId)
            if (localFile != null) {
                if (current?.videoId != seed.videoId || exo.mediaItemCount != 1) return@launch
                exo.addMediaSource(localSource(target, localFile))
                infoById[target.videoId] =
                    "Downloaded \u00B7 " + (com.neta.player.data.Downloads.qualityOf(target.videoId) ?: "offline")
                preparedId = target.videoId
                return@launch
            }
            val stream = try {
                withContext(Dispatchers.IO) { resolve(target.videoId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch // Dicoba lagi saat lagu sekarang selesai.
            }
            if (current?.videoId != seed.videoId || exo.mediaItemCount != 1) return@launch
            dbg("prepareNext: add ${target.videoId} after ${seed.videoId} state=${exo.playbackState}")
            exo.addMediaSource(mediaSource(target, stream))
            infoById[target.videoId] = describe(stream)
            preparedId = target.videoId
        }
    }

    // ---- Crossfade (dua pemutar) ----
    // Lagu lama terus diputar di pemutarnya sendiri. Lagu berikutnya disiapkan di pemutar kedua,
    // volumenya dinaikkan, dan di tengah fade pemutar aktif ditukar. Tidak ada seek atau serah terima audio.
    private val streams = LinkedHashMap<String, ExtractedStream>()
    private var xJob: kotlinx.coroutines.Job? = null
    private var standby: ExoPlayer? = null
    private var standbyTrackId: String? = null
    private var outgoing: ExoPlayer? = null
    private var fading = false
    private var swapped = false
    private var fadeLen = 0L
    private var fadeEndMs = 0L
    private var standbyStartMs = 0L
    private var fadeElapsed = 0L
    private var fadeLast = 0L

    private fun incomingSource(track: Track): MediaSource? {
        com.neta.player.data.Downloads.uriFor(track.videoId)?.let { return localSource(track, it) }
        val stream = streams[track.videoId] ?: return null
        return mediaSource(track, stream)
    }

    private fun releaseStandby() {
        standby?.release()
        standby = null
        standbyTrackId = null
    }

    private fun cancelCrossfade() {
        nextTransition = null
        if (fading && swapped) outgoing?.release() else standby?.release()
        outgoing = null
        standby = null
        standbyTrackId = null
        if (fading) {
            player?.volume = 1f
            player?.let { sweeps[it]?.cutoffHz = 0f }
        }
        fading = false
        swapped = false
    }

    private fun sleepBlocksFade(fadeMs: Long): Boolean {
        if (sleepEndsAt == 0L || sleepFinishSong) return false
        return sleepEndsAt - android.os.SystemClock.elapsedRealtime() < fadeMs + 20_000L
    }

    private fun ensureCrossfadeLoop() {
        if (xJob?.isActive == true) return
        xJob = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(if (fading) 40L else 500L)
                val exo = player ?: continue
                if (!fading && !exo.isPlaying) {
                    xJob = null
                    return@launch
                }
                // Sakelar mati atau durasi 0 detik: tidak ada crossfade.
                val sec = if (!com.neta.player.data.UiPrefs.crossfadeOn) 0
                    else if (com.neta.player.data.UiPrefs.crossfadeStyle == 2) 10 // Curve crossfade: tetap 10 detik
                    else com.neta.player.data.UiPrefs.crossfadeSec
                if (sec <= 0 && !fading) {
                    cancelCrossfade()
                    continue
                }
                if (fading) driveFade(exo) else crossfadeStep(exo, sec * 1000L)
            }
        }
    }

    // ---- Perpindahan sekali pakai (diatur dari panel Crossfade) ----
    // Hanya berlaku untuk pasangan lagu ini pada perpindahan berikutnya; tidak disimpan.
    class NextTransition(val fromId: String, val toId: String, val outMs: Long, val inMs: Long, val fadeMs: Long)

    var nextTransition by mutableStateOf<NextTransition?>(null)
        private set

    private fun durMs(t: Track?): Long {
        val parts = t?.duration?.split(":")?.mapNotNull { it.trim().toLongOrNull() } ?: return 0L
        if (parts.isEmpty() || parts.size > 3) return 0L
        return parts.fold(0L) { acc, v -> acc * 60 + v } * 1000L
    }

    fun setNextTransition(fromId: String, toId: String, outMs: Long, inMs: Long, fadeMs: Long) {
        val fade = fadeMs.coerceIn(2_000L, 30_000L)
        val fromDur = durMs(queue.firstOrNull { it.videoId == fromId })
        val toDur = durMs(queue.firstOrNull { it.videoId == toId })
        val out = if (fromDur > fade + 2_000L) outMs.coerceIn(fade + 2_000L, fromDur) else outMs
        val inn = if (toDur > fade + 2_000L) inMs.coerceIn(0L, toDur - fade - 2_000L) else inMs.coerceAtLeast(0L)
        nextTransition = NextTransition(fromId, toId, out, inn, fade)
        dbg("transition diatur: $fromId -> $toId out=$out in=$inn fade=$fade")
    }

    fun clearNextTransition() {
        nextTransition = null
    }

    private fun crossfadeStep(exo: ExoPlayer, baseFadeMs: Long) {
        if (!exo.isPlaying) return
        val nextId = preparedId
        val duration = exo.duration
        val next = if (nextId == null) null else queue.firstOrNull { it.videoId == nextId }
        val tr = nextTransition?.takeIf { it.fromId == current?.videoId && it.toId == nextId }
        val fadeMs = tr?.fadeMs ?: baseFadeMs
        val eligible = next != null && duration != C.TIME_UNSET && duration > fadeMs * 3 &&
            exo.hasNextMediaItem() && !loading && error == null &&
            !sleepAtTrackEnd && repeatMode != 2 && !sleepBlocksFade(fadeMs)
        if (!eligible || next == null) {
            releaseStandby()
            return
        }
        val outro = current?.videoId?.let { com.neta.player.data.SkipMemory.outro(it) }
            ?.takeIf { it > exo.currentPosition && it in (fadeMs + 1000L)..duration }
        val endMs = if (tr != null) tr.outMs.coerceIn(fadeMs + 1000L, duration) else outro ?: duration
        val startMs = if (tr != null) tr.inMs.coerceAtLeast(0L)
            else com.neta.player.data.SkipMemory.intro(next.videoId) ?: 0L
        val remaining = endMs - exo.currentPosition
        if (remaining > fadeMs + 15_000L) {
            releaseStandby()
            return
        }
        val inP = standby
        if (inP == null || standbyTrackId != next.videoId || standbyStartMs != startMs) {
            // Siapkan lagu masuk: dimuat, dijeda di titik mulainya, volume 0.
            releaseStandby()
            val context = appContext ?: return
            val source = incomingSource(next) ?: return
            val created = buildPlayer(context, false)
            created.volume = 0f
            created.setMediaSource(source, startMs)
            created.playWhenReady = false
            created.prepare()
            standby = created
            standbyTrackId = next.videoId
            standbyStartMs = startMs
            return
        }
        if (remaining <= fadeMs && remaining >= 1000L && inP.playbackState == Player.STATE_READY) {
            fadeLen = remaining
            fadeEndMs = endMs
            fadeElapsed = 0L
            fadeLast = android.os.SystemClock.elapsedRealtime()
            swapped = false
            fading = true
            inP.volume = 0f
            inP.play()
        }
    }

    private fun swapToIncoming(outP: ExoPlayer, inP: ExoPlayer, track: Track) {
        // Audio focus hanya dipegang pemutar aktif.
        outP.setAudioAttributes(musicAttributes, false)
        inP.setAudioAttributes(musicAttributes, true)
        // Lagu lama tidak boleh lanjut sendiri ke item berikutnya.
        if (outP.mediaItemCount > 1) outP.removeMediaItems(1, outP.mediaItemCount)
        prefetchJob?.cancel()
        preparedId = null
        player = inP
        outgoing = outP
        standby = null
        standbyTrackId = null
        current = track
        nextTransition = null
        LibraryStore.addHistory(track)
        PlaybackService.moveSession(inP)
        if (currentIndex() >= queue.size - 3) refill()
        prepareNext()
    }

    private fun driveFade(exo: ExoPlayer) {
        val inP = if (swapped) exo else standby
        val outP = if (swapped) outgoing else exo
        if (inP == null || outP == null) {
            cancelCrossfade()
            return
        }
        if (!swapped) {
            val remaining = (if (fadeEndMs > 0L) fadeEndMs else exo.duration) - exo.currentPosition
            // Posisi digeser mundur, atau lagu masuk gagal dimuat: batalkan.
            if (inP.playerError != null || remaining > fadeLen + 1500L) {
                cancelCrossfade()
                return
            }
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val dt = now - fadeLast
        fadeLast = now
        // Jeda/lanjut dari pengguna berlaku untuk kedua pemutar.
        val want = exo.playWhenReady
        val other = if (swapped) outP else inP
        if (other.playWhenReady != want) other.playWhenReady = want
        if (want) fadeElapsed += dt
        val t = (fadeElapsed / fadeLen.toFloat()).coerceIn(0f, 1f)
        if (!swapped && t >= 0.5f) {
            val track = queue.firstOrNull { it.videoId == standbyTrackId }
            if (track == null) {
                cancelCrossfade()
                return
            }
            swapped = true
            swapToIncoming(outP, inP, track)
        }
        val preset = if (com.neta.player.data.UiPrefs.crossfadeStyle == 2) com.neta.player.data.UiPrefs.crossfadeCurve else 0
        inP.volume = FadeCurve.inGain(preset, t)
        outP.volume = FadeCurve.outGain(preset, t)
        if (com.neta.player.data.UiPrefs.crossfadeStyle == 1) {
            // Lagu lama meredup lewat low-pass: dari 18 kHz turun ke 400 Hz.
            sweeps[outP]?.cutoffHz = 18000f * kotlin.math.exp(t * kotlin.math.ln(400f / 18000f))
        } else {
            sweeps[outP]?.cutoffHz = 0f
        }
        if (t >= 1f) endFade()
    }

    private fun endFade() {
        outgoing?.release()
        outgoing = null
        fading = false
        swapped = false
        player?.volume = 1f
    }

    private fun clearPrepared() {
        cancelCrossfade()
        prefetchJob?.cancel()
        preparedId = null
        val exo = player ?: return
        if (exo.mediaItemCount > 1) exo.removeMediaItems(1, exo.mediaItemCount)
    }

    private fun advanced() {
        resetSpeedPitch()
        val track = queue.firstOrNull { it.videoId == preparedId } ?: return
        dbg("advanced -> ${track.videoId}")
        preparedId = null
        current = track
        nextTransition = null
        LibraryStore.addHistory(track)
        player?.removeMediaItem(0)
        if (currentIndex() >= queue.size - 3) refill()
        prepareNext()
    }

    private fun titleKey(track: Track): String {
        val full = track.title.lowercase().trim()
        return full.substringBefore("(").substringBefore("[").trim().ifEmpty { full }
    }

    private fun refill(advance: Boolean = false, limit: Int = Int.MAX_VALUE) {
        if (!autoplayOn) return
        val seed = current ?: return
        radioJob?.cancel()
        radioJob = scope.launch {
            val more = try {
                withContext(Dispatchers.IO) { radioFor(seed.videoId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val ids = queue.map { it.videoId }.toHashSet()
            val titles = queue.map { titleKey(it) }.toHashSet()
            val added = more
                .filter {
                    it.videoId !in removedIds && !com.neta.player.data.Dislikes.has(it.videoId) &&
                        ids.add(it.videoId) && titles.add(titleKey(it))
                }
                .take(limit)
            dbg("refill: radio=${more.size} added=${added.size} advance=$advance seed=${seed.videoId}")
            topUp = 0
            if (limit != Int.MAX_VALUE) replacementIds = replacementIds + added.map { it.videoId }
            autoIds = autoIds + added.map { it.videoId }
            queue = queue + added
            if (advance && current?.videoId == seed.videoId) {
                val context = appContext
                val target = queue.getOrNull(currentIndex() + 1)
                if (context != null && target != null) play(context, target)
            }
            prepareNext()
        }
    }

    // ---- Log diagnosa (hanya mencatat, tidak mengubah perilaku) ----
    private val logFormat = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US)

    internal fun dbg(msg: String) {
        val caller = Throwable().stackTrace.drop(1).take(5).joinToString("<") { it.methodName }
        val line = logFormat.format(java.util.Date()) + " " + msg + " [" + caller + "]"
        android.util.Log.d("NetaLog", line)
        val c = appContext ?: return
        try {
            val f = java.io.File(c.filesDir, "playback.log")
            if (f.length() > 200_000L) f.delete()
            f.appendText(line + "\n")
        } catch (_: Exception) {
        }
    }

    fun shareLog() {
        val c = appContext ?: return
        val text = try {
            java.io.File(c.filesDir, "playback.log").readLines().takeLast(300).joinToString("\n")
        } catch (e: Exception) {
            ""
        }.ifEmpty { "(log kosong)" }
        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, text)
        c.startActivity(
            android.content.Intent.createChooser(send, "Share log")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    val speedState = androidx.compose.runtime.mutableFloatStateOf(1f)
    val pitchState = androidx.compose.runtime.mutableIntStateOf(0)

    // Kecepatan dan nada hanya untuk lagu yang sedang diputar; kembali normal saat lagu berganti.
    fun setSpeedPitch(speed: Float, semitones: Int) {
        speedState.floatValue = speed
        pitchState.intValue = semitones
        val ratio = Math.pow(2.0, semitones / 12.0).toFloat()
        player?.setPlaybackParameters(androidx.media3.common.PlaybackParameters(speed, ratio))
    }

    fun resetSpeedPitch() {
        if (speedState.floatValue == 1f && pitchState.intValue == 0) return
        speedState.floatValue = 1f
        pitchState.intValue = 0
        for (p in sweeps.keys.toList()) p.setPlaybackParameters(androidx.media3.common.PlaybackParameters.DEFAULT)
    }

    // Lompat relatif (double-tap di cover), tidak melewati awal atau akhir lagu.
    fun skipBy(deltaMs: Long) {
        val p = player ?: return
        val dur = p.duration
        val top = if (dur > 0) (dur - 500).coerceAtLeast(0) else Long.MAX_VALUE
        seekTo((p.currentPosition + deltaMs).coerceIn(0L, top))
    }

    fun position(): Long = player?.currentPosition ?: 0L

    fun duration(): Long = player?.duration?.takeIf { it > 0 } ?: 0L

    fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs)
    }

    // ---- Simpan & pulihkan lagu terakhir ----
    private var restoredPos: Long? = null
    private var restoredId: String? = null
    private var ticker: Job? = null

    private fun trackJson(t: Track) = org.json.JSONObject()
        .put("id", t.videoId).put("title", t.title).put("artist", t.artist)
        .put("duration", t.duration).put("thumb", t.thumbnailUrl ?: "")
        .put("video", t.isVideo)

    private fun trackFrom(o: org.json.JSONObject) = Track(
        videoId = o.getString("id"),
        title = o.optString("title"),
        artist = o.optString("artist"),
        duration = o.optString("duration"),
        thumbnailUrl = o.optString("thumb").ifEmpty { null },
        isVideo = o.optBoolean("video")
    )

    private fun save(pos: Long? = null) {
        val context = appContext ?: return
        val track = current ?: return
        try {
            val position = pos
                ?: player?.takeIf { it.currentMediaItem?.mediaId == track.videoId }?.currentPosition
                ?: restoredPos ?: 0L
            val list = org.json.JSONArray()
            queue.take(60).forEach { list.put(trackJson(it)) }
            val auto = org.json.JSONArray()
            autoIds.forEach { auto.put(it) }
            val data = org.json.JSONObject()
                .put("current", trackJson(track))
                .put("pos", position)
                .put("queue", list)
                .put("auto", auto)
            context.getSharedPreferences("player_state", Context.MODE_PRIVATE)
                .edit().putString("state", data.toString()).apply()
        } catch (_: Exception) {
        }
    }

    // Dipanggil saat app dibuka: lagu terakhir muncul di mini player, belum berbunyi.
    fun restore(context: Context) {
        appContext = context.applicationContext
        com.neta.player.data.Downloads.init(context)
        com.neta.player.data.CoverDisk.init(context)
        com.neta.player.data.Dislikes.init(context)
        com.neta.player.data.BestPartRepo.init(context)
        com.neta.player.data.LyricsOffset.init(context)
        if (current == null) {
            try {
                val raw = context.getSharedPreferences("player_state", Context.MODE_PRIVATE)
                    .getString("state", null)
                if (raw != null) {
                    val data = org.json.JSONObject(raw)
                    val track = trackFrom(data.getJSONObject("current"))
                    val list = data.getJSONArray("queue")
                    val tracks = (0 until list.length()).map { trackFrom(list.getJSONObject(it)) }
                    val auto = data.getJSONArray("auto")
                    autoIds = (0 until auto.length()).map { auto.getString(it) }.toSet()
                    queue = if (tracks.any { it.videoId == track.videoId }) tracks else listOf(track) + tracks
                    restoredPos = data.optLong("pos", 0L)
                    restoredId = track.videoId
                    current = track
                }
            } catch (_: Exception) {
            }
        }
        if (ticker == null) {
            ticker = scope.launch {
                while (true) {
                    kotlinx.coroutines.delay(5000)
                    if (isPlaying) save()
                }
            }
        }
    }

    // Dislike: lagu ini tidak muncul lagi di radio/AutoPlay dan dibuang dari antrean.
    fun dislike(track: Track) {
        com.neta.player.data.Dislikes.add(track.videoId)
        val playing = current?.videoId == track.videoId
        mutateQueue {
            queue = queue.filter { it.videoId != track.videoId || it.videoId == current?.videoId }
            autoIds = autoIds - track.videoId
        }
        if (playing) next()
    }

    fun toggle() {
        val exo = player ?: return
        if (exo.playbackState == Player.STATE_ENDED) {
            dbg("toggle: ENDED -> seekTo(0) track=${current?.videoId}")
            exo.seekTo(0)
        }
        if (exo.isPlaying) exo.pause() else exo.play()
    }

    private suspend fun resolve(videoId: String, forDownload: Boolean = false): ExtractedStream {
        if (forDownload) {
            try {
                val st = resolveWith(videoId, AudioQuality.MP4)
                dbg("download: MP4 -> ${st.mimeType} ${st.codecs}")
                return st
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dbg("download: MP4 gagal (${e.javaClass.simpleName}), pakai pilihan biasa")
            }
        }
        return resolveWith(videoId, pickQuality(forDownload))
    }

    private suspend fun resolveWith(videoId: String, quality: AudioQuality): ExtractedStream {
        val ytCookie = com.neta.player.data.YtAuth.cookie
        if (innerTube.cookie != ytCookie) {
            innerTube.cookie = ytCookie
            innerTube.useLoginForBrowse = ytCookie != null
            innerTube.visitorData = null
            dbg("auth: ${if (ytCookie != null) "login" else "anon"}")
        }
        if (innerTube.visitorData == null) innerTube.visitorData = innerTube.fetchFreshVisitorData()
        return extractor.extract(
            videoId = videoId,
            hints = ContentHints(wantVideo = false)
                .withStreamCapabilities(allowHls = false, allowSabr = false, allowBoundedRange = true),
            audioQuality = quality
        ) ?: error("No stream found")
    }

    // Gagal karena tidak ada internet: pesan error merah disembunyikan.
    var offline by mutableStateOf(false)
        private set

    val shownError: String? get() = if (offline) null else error

    private fun isOnline(context: Context): Boolean = try {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (_: Exception) {
        true
    }

    // ---- Kualitas audio ----
    private val infoById = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun audioInfo(videoId: String): String? = infoById[videoId]

    private val downloadedInfo = java.util.concurrent.ConcurrentHashMap<String, String>()

    // Format yang dipakai saat mengunduh, diambil sekali oleh Downloads.
    internal fun takeDownloadInfo(id: String): String? = downloadedInfo.remove(id)

    private fun describe(stream: ExtractedStream): String {
        val codec = when {
            stream.codecs?.contains("opus", true) == true -> "Opus"
            stream.codecs?.contains("mp4a", true) == true -> "AAC"
            else -> (stream.mimeType ?: "audio").substringAfter("/").substringBefore(";")
        }
        val kbps = stream.bitrate?.let { it / 1000 }
        return if (kbps != null && kbps > 0) "$codec \u00B7 $kbps kbps" else codec
    }

    private fun pickQuality(forDownload: Boolean): AudioQuality {
        val level = when {
            forDownload -> com.neta.player.data.UiPrefs.qualityDownload
            onCellular() -> com.neta.player.data.UiPrefs.qualityData
            else -> com.neta.player.data.UiPrefs.qualityWifi
        }
        return if (level == 1) AudioQuality.HIGH else AudioQuality.AUTO
    }

    private fun onCellular(): Boolean = try {
        val cm = appContext!!.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null &&
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
    } catch (_: Exception) {
        false
    }

    private fun localSource(track: Track, uri: android.net.Uri): MediaSource =
        ProgressiveMediaSource.Factory(androidx.media3.datasource.DefaultDataSource.Factory(appContext!!))
            .createMediaSource(mediaItem(track, uri.toString()))

    private fun localSource(track: Track, file: java.io.File): MediaSource =
        ProgressiveMediaSource.Factory(androidx.media3.datasource.DefaultDataSource.Factory(appContext!!))
            .createMediaSource(mediaItem(track, android.net.Uri.fromFile(file).toString()))

    // Unduh audio lagu ke file (dipanggil oleh Downloads).
    internal suspend fun downloadTo(
        videoId: String,
        target: java.io.File,
        cancelled: () -> Boolean = { false },
        offset: Long = 0L,
        onProgress: (Float) -> Unit
    ) =
        withContext(Dispatchers.IO) {
            val stream = resolve(videoId, true)
            downloadedInfo[videoId] = describe(stream)
            val source = sourceFactory(stream).createDataSource()
            try {
                val opened = source.open(
                    androidx.media3.datasource.DataSpec.Builder()
                        .setUri(android.net.Uri.parse(stream.audioUrl))
                        .setPosition(offset)
                        .build()
                )
                val total = if (opened > 0) opened + offset else (stream.contentLengthBytes ?: -1L)
                val buffer = ByteArray(64 * 1024)
                var done = offset
                var lastStep = -1
                java.io.FileOutputStream(target, offset > 0).use { out ->
                    while (true) {
                        if (cancelled()) throw java.io.IOException("cancelled")
                        val n = source.read(buffer, 0, buffer.size)
                        if (n == C.RESULT_END_OF_INPUT) break
                        out.write(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val step = (done * 100 / total).toInt()
                            if (step != lastStep) {
                                lastStep = step
                                onProgress(step / 100f)
                            }
                        }
                    }
                }
            } finally {
                source.close()
            }
        }

    // Unduh hanya segmen di antara startMs..endMs. Hasil = waktu lagu awal file, null bila tidak bisa dipotong.
    internal suspend fun downloadClip(
        videoId: String,
        target: java.io.File,
        startMs: Long,
        endMs: Long,
        cancelled: () -> Boolean,
        onProgress: (Float) -> Unit
    ): Long? =
        withContext(Dispatchers.IO) {
            val stream = resolve(videoId, true)
            val factory = sourceFactory(stream)

            fun range(from: Long, length: Long, progress: (Float) -> Unit): ByteArray {
                val source = factory.createDataSource()
                try {
                    source.open(
                        androidx.media3.datasource.DataSpec.Builder()
                            .setUri(android.net.Uri.parse(stream.audioUrl))
                            .setPosition(from)
                            .setLength(length)
                            .build()
                    )
                    val out = ByteArray(length.toInt())
                    var done = 0
                    while (done < out.size) {
                        if (cancelled()) throw java.io.IOException("cancelled")
                        val n = source.read(out, done, minOf(64 * 1024, out.size - done))
                        if (n == C.RESULT_END_OF_INPUT) break
                        done += n
                        progress(done.toFloat() / out.size)
                    }
                    return if (done == out.size) out else out.copyOf(done)
                } finally {
                    source.close()
                }
            }

            val total = stream.contentLengthBytes ?: Long.MAX_VALUE
            val head = range(0L, minOf(64L * 1024, total)) {}
            val plan = com.neta.player.data.Mp4Clip.plan(head, startMs, endMs) ?: return@withContext null
            val body = range(plan.from, plan.length, onProgress)
            check(body.size.toLong() == plan.length) { "the audio download was cut off" }
            target.outputStream().use {
                it.write(head, 0, plan.header)
                it.write(body)
            }
            plan.startMs
        }

    // ---- Lewati intro/outro sesuai kebiasaan ----
    private var skipJob: kotlinx.coroutines.Job? = null
    private var skipId: String? = null
    private var introDone = false
    private var outroDone = false
    private var autoSkipping = false
    private var autoIntroAt = 0L
    private var pendingIntro = 0L
    private var lastSkipPos = 0L

    private fun ensureSkipLoop() {
        if (skipJob?.isActive == true) return
        skipJob = scope.launch {
            while (player?.isPlaying == true) {
                skipStep()
                kotlinx.coroutines.delay(300)
            }
            skipJob = null
        }
    }

    private fun skipStep() {
        val exo = player ?: return
        val id = current?.videoId ?: return
        if (exo.currentMediaItem?.mediaId != id) return
        val pos = exo.currentPosition
        if (id != skipId) {
            // Ganti lagu: simpan kebiasaan intro lagu sebelumnya.
            skipId?.let { old -> if (pendingIntro > 0) com.neta.player.data.SkipMemory.learnIntro(old, pendingIntro) }
            skipId = id
            pendingIntro = 0L
            autoIntroAt = 0L
            introDone = false
            outroDone = false
            lastSkipPos = pos
        }
        if (!introDone) {
            val intro = com.neta.player.data.SkipMemory.intro(id)
            if (intro != null && pos < 5_000L && pos < intro - 2_000L) {
                introDone = true
                autoSkipping = true
                autoIntroAt = intro
                exo.seekTo(intro)
                autoSkipping = false
                lastSkipPos = intro
                return
            }
            if (pos >= 5_000L) introDone = true
        }
        val outro = com.neta.player.data.SkipMemory.outro(id)
        // Hanya bila titik outro dilewati secara alami, bukan karena digeser.
        if (!outroDone && outro != null && lastSkipPos < outro && pos >= outro && pos - lastSkipPos < 3_000L &&
            !fading && repeatMode != 2 && !sleepAtTrackEnd
        ) {
            outroDone = true
            autoSkipping = true
            next()
            autoSkipping = false
            return
        }
        lastSkipPos = pos
    }

    private fun userSeek(from: Long, to: Long) {
        if (autoSkipping || !com.neta.player.data.UiPrefs.skipIntroOutro) return
        val id = current?.videoId ?: return
        if (to < from) {
            // Mundur ke intro yang tadi dilewati otomatis = koreksi, jadi dilupakan.
            if (autoIntroAt > 0 && to < autoIntroAt - 5_000L && from < autoIntroAt + 20_000L) {
                com.neta.player.data.SkipMemory.forgetIntro(id)
                autoIntroAt = 0L
            }
            if (to < pendingIntro - 5_000L) pendingIntro = 0L
            return
        }
        val early = from < 30_000L || (pendingIntro > 0 && from < pendingIntro + 5_000L)
        if (early && to - from >= 4_000L && to <= 90_000L) pendingIntro = to
    }

    // Menekan Next di menit terakhir lagu berarti outro-nya tidak didengar.
    private fun rememberOutro() {
        if (autoSkipping || !com.neta.player.data.UiPrefs.skipIntroOutro) return
        val exo = player ?: return
        val id = current?.videoId ?: return
        if (exo.currentMediaItem?.mediaId != id) return
        val pos = exo.currentPosition
        val duration = exo.duration
        if (duration == C.TIME_UNSET || pos < duration / 2) return
        if (duration - pos in 8_000L..60_000L) com.neta.player.data.SkipMemory.learnOutro(id, pos)
    }

    // ---- Headset dicabut / dipasang lagi ----
    private var noisyAt = 0L
    private var headsetWatched = false

    private fun watchHeadset(context: Context) {
        if (headsetWatched) return
        headsetWatched = true
        val types = setOf(
            android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
            android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            android.media.AudioDeviceInfo.TYPE_USB_HEADSET,
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
        )
        val audio = context.getSystemService(android.media.AudioManager::class.java) ?: return
        audio.registerAudioDeviceCallback(object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) {
                val stamp = noisyAt
                if (stamp == 0L || !com.neta.player.data.UiPrefs.headsetResume) return
                // Lewat 10 menit dianggap sudah selesai mendengarkan.
                if (android.os.SystemClock.elapsedRealtime() - stamp > 10 * 60_000L) return
                if (added.none { it.isSink && it.type in types }) return
                sleepHandler.postDelayed({ if (noisyAt == stamp) player?.play() }, 1_000L)
            }
        }, sleepHandler)
    }

    // Dipanggil dari halaman Playback setelah saklar diubah.
    fun applyPlaybackToggles() {
        listOfNotNull(player, standby, outgoing).forEach {
            it.setHandleAudioBecomingNoisy(com.neta.player.data.UiPrefs.headsetPause)
            it.skipSilenceEnabled = com.neta.player.data.UiPrefs.skipSilence
        }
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
