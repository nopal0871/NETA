package com.neta.player.ui
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.sp

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.neta.player.R
import com.neta.player.data.LibraryStore
import com.neta.player.data.Track
import com.neta.player.playback.NetaPlayer
import java.net.URL
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

private val faded = Color.White.copy(alpha = 0.65f)

@Composable
private fun artworkOf(track: Track): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, track.videoId) {
        value = null
        val video = "https://i.ytimg.com/vi/${track.videoId}"
        val candidates = buildList {
            if (track.isVideo) add("$video/hq720.jpg")
            track.thumbnailUrl?.let { add(it.replace(Regex("w\\d+-h\\d+"), "w800-h800")) }
            add("$video/hqdefault.jpg")
        }
        value = withContext(Dispatchers.IO) {
            candidates.firstNotNullOfOrNull { url ->
                runCatching {
                    com.neta.player.data.CoverDisk.open(url).use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    return image
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NowPlayingScreen(onClose: () -> Unit) {
    val track = NetaPlayer.current ?: return
    val items = NetaPlayer.items
    val index = NetaPlayer.index
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    val backdrop = rememberLayerBackdrop()
    val barShape = RoundedCornerShape(36.dp)
    val image = artworkOf(track)

    BackHandler(onBack = onClose)
    val slowIn = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(600)) +
        androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(600))
    val slowOut = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(600)) +
        androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(600))

    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var volume by remember { mutableFloatStateOf(0f) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var showSource by remember { mutableStateOf(true) }
    var showMenu by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var lyrics by remember(track.videoId) { mutableStateOf<com.neta.player.data.Lyrics?>(null) }
    var lyricsLoading by remember(track.videoId) { mutableStateOf(true) }
    var chrome by remember { mutableStateOf(true) }
    var touch by remember { mutableStateOf(0) }
    var swipeUp by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(track.videoId) {
        drag = null
        while (true) {
            position = NetaPlayer.position()
            duration = NetaPlayer.duration()
            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume
            delay(500)
        }
    }
    LaunchedEffect(track.videoId) {
        showSource = true
        delay(5000)
        showSource = false
    }

    BackHandler(enabled = showLyrics) { showLyrics = false }
    com.neta.player.data.LyricsPrefs.init(context)
    LaunchedEffect(track.videoId, com.neta.player.data.LyricsPrefs.version) {
        lyricsLoading = true
        lyrics = null
        lyrics = com.neta.player.data.LyricsRepo.load(track)
        lyricsLoading = false
    }
    LaunchedEffect(showLyrics, touch) {
        chrome = true
        if (showLyrics) {
            delay(4000)
            chrome = false
        }
    }

    val ready = duration > 0 && !NetaPlayer.loading
    val progress = drag ?: if (ready) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val shown = if (ready) (drag?.let { (it * duration).toLong() } ?: position) else 0L
    val label = when {
        !showSource -> "Playing from NETA"
        track.isVideo -> "Playing from Video musik"
        else -> "Playing from Musik"
    }

    val pager = rememberPagerState(initialPage = index.coerceAtLeast(0)) { items.size.coerceAtLeast(1) }
    val skipFlash = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // Pager hanya boleh memutar lagu bila PENGGUNA yang menggesernya atau mengetuk cover samping.
    // Gerakan yang dipicu pemutar (menyusul lagu otomatis) tidak boleh memutar apa pun.
    val userAt = remember { LongArray(1) }
    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collect {
            if (it is androidx.compose.foundation.interaction.DragInteraction) {
                userAt[0] = android.os.SystemClock.uptimeMillis()
            }
        }
    }
    // Saat lirik terbuka pager tidak tampil: jangan digeser (akan menggantung menunggu layout).
    LaunchedEffect(index) {
        if (!showLyrics && index >= 0 && pager.currentPage != index) pager.animateScrollToPage(index)
    }
    // Begitu lirik ditutup, langsung loncat ke lagu yang sedang diputar.
    LaunchedEffect(showLyrics) {
        if (!showLyrics && index >= 0 && pager.currentPage != index) pager.scrollToPage(index)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            val target = NetaPlayer.items.getOrNull(page)
            if (target != null && target.videoId != NetaPlayer.current?.videoId) {
                if (android.os.SystemClock.uptimeMillis() - userAt[0] > 3000L) {
                    NetaPlayer.dbg("pager: abaikan page=$page ${target.videoId} (bukan gerakan pengguna)")
                } else {
                    NetaPlayer.dbg("pager: putar ${target.videoId} (gerakan pengguna)")
                    NetaPlayer.play(context, target)
                }
            }
        }
    }

    val titleRow: @Composable (Boolean) -> Unit = { compact ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (compact) {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.1f))
                        ) {
                            image?.let {
                                Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            track.title, Modifier.basicMarquee(),
                            style = if (compact) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, maxLines = 1
                        )
                        Text(
                            NetaPlayer.shownError ?: track.artist,
                            style = if (compact) MaterialTheme.typography.bodyMedium
                                else MaterialTheme.typography.titleMedium,
                            color = if (NetaPlayer.shownError != null) Color(0xFFFFB4AB) else faded,
                            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                    val favorite = LibraryStore.isFavorite(track.videoId)
                    RoundButton(
                        if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline, "Favorite"
                    ) { LibraryStore.toggleFavorite(track) }
                    Spacer(Modifier.width(10.dp))
                    Box {
                        RoundButton(R.drawable.ic_more, "More") { TrackMenu.show(track) }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Add to playlist") },
                                onClick = {
                                    showMenu = false
                                    showAdd = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share link") },
                                onClick = {
                                    showMenu = false
                                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                        .putExtra(Intent.EXTRA_TEXT, "https://music.youtube.com/watch?v=${track.videoId}")
                                    context.startActivity(Intent.createChooser(send, null))
                                }
                            )
                        }
                    }
                }
    }

    Surface(Modifier.fillMaxSize(), color = Color(0xFF141416), contentColor = Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val screenWidth = maxWidth
            val cardSize = screenWidth * 0.62f
            val cd = com.neta.player.data.UiPrefs.coverStyle == 1
            val caseWidth = screenWidth * 0.84f
            val caseHeight = caseWidth * (264f / 314f)
            val discHeld = remember { BooleanArray(1) }

            Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                image?.let {
                    Image(it, null, Modifier.fillMaxSize().blur(90.dp), contentScale = ContentScale.Crop)
                }
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
            }

            Column(
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .pointerInput(showLyrics) {
                        awaitPointerEventScope {
                            var startX = 0f
                            var startY = 0f
                            var armed = false
                            var counted = false
                            while (true) {
                                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                val change = event.changes.firstOrNull() ?: continue
                                when (event.type) {
                                    androidx.compose.ui.input.pointer.PointerEventType.Press -> {
                                        counted = false
                                        startX = change.position.x
                                        startY = change.position.y
                                        // Mode lirik: hanya dari header; mode kartu: dari 45% bagian atas.
                                        val zone = if (showLyrics) 100.dp.toPx() else size.height * 0.45f
                                        armed = startY < zone
                                    }
                                    androidx.compose.ui.input.pointer.PointerEventType.Move -> {
                                        val dy = change.position.y - startY
                                        val dx = change.position.x - startX
                                        if (showLyrics && !counted && Math.abs(dy) > 24.dp.toPx() && Math.abs(dy) > Math.abs(dx)) {
                                            counted = true
                                            touch++
                                        }
                                        if (discHeld[0]) armed = false
                                        if (armed && dy > 120.dp.toPx() && dy > Math.abs(dx) * 2) {
                                            armed = false
                                            onClose()
                                        }
                                    }
                                    androidx.compose.ui.input.pointer.PointerEventType.Release -> armed = false
                                    else -> {}
                                }
                            }
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    Modifier.clickable(onClick = onClose).padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(Color.White))
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !showLyrics, enter = slowIn, exit = slowOut
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Spacer(Modifier.height(8.dp))
                            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showLyrics, enter = slowIn, exit = slowOut
                ) { titleRow(true) }
                Box(
                    Modifier.weight(1f).fillMaxWidth().pointerInput(com.neta.player.data.UiPrefs.skipSec, showLyrics, cd) {
                        if (!showLyrics) {
                            // 0 = di luar kartu, -1/1 = kartu samping, 2 = di dalam cover tengah.
                            fun zone(o: androidx.compose.ui.geometry.Offset): Int {
                                val half = cardSize.toPx() / 2f
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                if (cd) return if (kotlin.math.abs(o.y - cy) > caseHeight.toPx() / 2f) 0 else 2
                                if (kotlin.math.abs(o.y - cy) > half) return 0
                                return when {
                                    o.x < cx - half -> -1
                                    o.x > cx + half -> 1
                                    else -> 2
                                }
                            }
                            fun pick(z: Int) {
                                val target = (pager.currentPage + z).coerceIn(0, items.size - 1)
                                if (target != pager.currentPage) {
                                    userAt[0] = android.os.SystemClock.uptimeMillis()
                                    scope.launch { pager.animateScrollToPage(target) }
                                }
                            }
                            detectTapGestures(
                                onTap = { o ->
                                    val z = zone(o)
                                    if (z == -1 || z == 1) pick(z)
                                },
                                onDoubleTap = { o ->
                                    val z = zone(o)
                                    if (z == -1 || z == 1) {
                                        pick(z)
                                    } else if (z == 2) {
                                        val back = o.x < size.width / 2f
                                        val sec = com.neta.player.data.UiPrefs.skipSec
                                        NetaPlayer.skipBy(if (back) -sec * 1000L else sec * 1000L)
                                        skipFlash.value = (if (back) "-" else "+") + sec + " s"
                                        scope.launch {
                                            kotlinx.coroutines.delay(700)
                                            skipFlash.value = null
                                        }
                                    }
                                }
                            )
                        }
                    }.pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { swipeUp = 0f },
                            onDragEnd = { if (swipeUp > 80.dp.toPx()) showQueue = true }
                        ) { _, amount -> swipeUp -= amount }
                    },
                    contentAlignment = Alignment.Center
                ) {
                androidx.compose.animation.Crossfade(
                    targetState = showLyrics,
                    animationSpec = androidx.compose.animation.core.tween(600),
                    label = "lyricsSwap"
                ) { lyricsOn ->
                if (lyricsOn) {
                    LyricsView(lyrics, lyricsLoading, Modifier.fillMaxSize())
                } else HorizontalPager(
                    state = pager,
                    contentPadding = PaddingValues(horizontal = (screenWidth - if (cd) caseWidth else cardSize) / 2),
                    pageSpacing = if (cd) (screenWidth - caseWidth) / 2 else (-cardSize * 0.18f),
                    modifier = Modifier.fillMaxWidth().height(if (cd) caseHeight else cardSize + 24.dp)
                ) { page ->
                    val item = items.getOrNull(page)
                    if (item != null) {
                        val offset = (pager.currentPage - page) + pager.currentPageOffsetFraction
                        val away = offset.absoluteValue.coerceAtMost(1.5f)
                        val art = artworkOf(item)
                        val mine = item.videoId == track.videoId
                        if (cd) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CdCase(
                                track = item,
                                art = art,
                                length = if (mine && duration > 0) time(shown) + " / " + time(duration) else "NETA",
                                playing = mine && NetaPlayer.isPlaying,
                                active = mine && ready,
                                position = { NetaPlayer.position() },
                                duration = if (mine) duration else 0L,
                                onHold = { discHeld[0] = it },
                                onScrub = { target, moved ->
                                    if (NetaPlayer.current?.videoId == item.videoId && duration > 0) {
                                        drag = (target.toFloat() / duration).coerceIn(0f, 1f)
                                        val sec = moved / 1000
                                        skipFlash.value = (if (sec < 0) "-" else "+") + kotlin.math.abs(sec) + " s"
                                    }
                                },
                                onScrubEnd = { target ->
                                    if (NetaPlayer.current?.videoId == item.videoId) {
                                        position = target
                                        NetaPlayer.seekTo(target)
                                    }
                                    drag = null
                                    skipFlash.value = null
                                }
                            )
                        } else Box(
                            Modifier
                                .size(cardSize)
                                .graphicsLayer {
                                    cameraDistance = 14f * density
                                    rotationY = (offset * 35f).coerceIn(-50f, 50f)
                                    val scale = 1f - 0.16f * away
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = 1f - 0.3f * away.coerceAtMost(1f)
                                }
                                .clip(RoundedCornerShape(26.dp))
                                .background(Color.White.copy(alpha = 0.1f))
                                
                        ) {
                            art?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                    }
                }
                }
                skipFlash.value?.let { label ->
                    Text(
                        label,
                        color = Color.White,
                        modifier = Modifier
                            .align(if (label.startsWith("-")) Alignment.CenterStart else Alignment.CenterEnd)
                            .padding(horizontal = 28.dp)
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                }

                Spacer(Modifier.height(16.dp))

                androidx.compose.animation.AnimatedVisibility(
                    visible = !showLyrics, enter = slowIn, exit = slowOut
                ) { titleRow(false) }

                androidx.compose.animation.AnimatedVisibility(
                    visible = !showLyrics, enter = slowIn, exit = slowOut
                ) { LyricPreview(lyrics) { showLyrics = true } }
                androidx.compose.animation.AnimatedVisibility(
                    visible = !showLyrics, enter = slowIn, exit = slowOut
                ) { BestPartRow(track, position, duration) }
                Spacer(Modifier.height(18.dp))
                Column(Modifier.padding(horizontal = 24.dp)) {
                    ThinBar(
                        value = progress, enabled = ready,
                        onChange = { drag = it },
                        onDone = {
                            drag?.let {
                                position = (it * duration).toLong()
                                NetaPlayer.seekTo(position)
                            }
                            drag = null
                        }
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(time(shown), style = MaterialTheme.typography.labelMedium, color = faded)
                        Text(
                            "-" + time(if (ready) duration - shown else 0L),
                            style = MaterialTheme.typography.labelMedium, color = faded
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = !showLyrics || chrome,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(900)) +
                        androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(900)),
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(900)) +
                        androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(900))
                ) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlainButton(R.drawable.ic_rewind, "Previous", 48) { NetaPlayer.previous() }
                    if (NetaPlayer.loading) {
                        CircularProgressIndicator(Modifier.padding(12.dp).size(48.dp), color = Color.White)
                    } else {
                        PlainButton(
                            if (NetaPlayer.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                            if (NetaPlayer.isPlaying) "Pause" else "Play", 60
                        ) { NetaPlayer.play(context, track) }
                    }
                    PlainButton(R.drawable.ic_forward, "Next", 48) { NetaPlayer.next() }
                }

                Row(
                    Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(painterResource(R.drawable.ic_volume_low), null, Modifier.size(18.dp))
                    ThinBar(
                        value = volume, enabled = true,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        onChange = {
                            volume = it
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * maxVolume).roundToInt(), 0)
                        },
                        onDone = {}
                    )
                    Icon(painterResource(R.drawable.ic_volume_high), null, Modifier.size(20.dp))
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Box(
                    Modifier.clip(RoundedCornerShape(14.dp))
                        .background(if (showLyrics) Color.White.copy(alpha = 0.22f) else Color.Transparent)
                ) {
                    PlainButton(R.drawable.ic_lyrics, if (showLyrics) "Hide lyrics" else "Lyrics", 26) {
                        showLyrics = !showLyrics
                    }
                }
                PlainButton(R.drawable.ic_output, "Audio output", 26) {
                    val opened = Build.VERSION.SDK_INT >= 34 &&
                        MediaRouter2.getInstance(context).showSystemOutputSwitcher()
                    if (!opened) Toast.makeText(context, "Tidak didukung di HP ini", Toast.LENGTH_SHORT).show()
                }
                PlainButton(R.drawable.ic_queue, "Queue", 26) { showQueue = true }
                }
                }
                }
                if (showQueue) QueueSheet { showQueue = false }
                if (showAdd) AddToPlaylistDialog(track) { showAdd = false }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val current = NetaPlayer.current
    val upNext = NetaPlayer.upNext
    val autoList = NetaPlayer.autoPlay
    val removed = NetaPlayer.lastRemoved
    // Bar Undo hilang sendiri setelah 5 detik.
    androidx.compose.runtime.LaunchedEffect(removed?.token) {
        if (removed != null) {
            kotlinx.coroutines.delay(5000)
            if (NetaPlayer.lastRemoved?.token == removed.token) NetaPlayer.dismissUndo()
        }
    }
    // Selama sebuah baris sedang digeser, usap ke bawah untuk menutup sheet dimatikan.
    var swiping by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        TrackMenu.markSheet(true)
        onDispose {
            TrackMenu.markSheet(false)
            TrackMenu.hide()
        }
    }
    androidx.compose.runtime.LaunchedEffect(upNext.isEmpty() && autoList.isEmpty()) {
        if (upNext.isEmpty() && autoList.isEmpty()) NetaPlayer.ensureQueue()
    }
    val soft = Color.White.copy(alpha = 0.65f)

    // Nuansa: warna dominan cover lagu yang sedang diputar.
    val tint by androidx.compose.runtime.produceState<Color?>(null, current?.thumbnailUrl) {
        value = current?.thumbnailUrl?.let { coverTint(it) }
    }
    val base = Color(0xFF16141A)
    val container by androidx.compose.animation.animateColorAsState(
        tint?.let { androidx.compose.ui.graphics.lerp(base, it, 0.45f) } ?: base,
        androidx.compose.animation.core.tween(600),
        label = "queueTint"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = container,
        contentColor = Color.White,
        sheetGesturesEnabled = !swiping
    ) {
        TrackMenuHost(inSheet = true)
        if (current != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TrackCover(current.thumbnailUrl, 56.dp, 12.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        current.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        current.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, color = soft
                    )
                }
                Text("Now playing", style = MaterialTheme.typography.labelMedium, color = soft)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Queue", Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
            )
            ModePill(NetaPlayer.shuffle, NetaPlayer.repeatMode, NetaPlayer.autoplayOn)
        }
        Box(Modifier.fillMaxHeight(0.8f)) {
        LazyColumn(Modifier.fillMaxSize().trackTouchProbe()) {
            if (upNext.isEmpty()) {
                item(key = "queue-empty") {
                    Text(
                        if (autoList.isEmpty()) {
                            if (NetaPlayer.autoplayOn) "Queue is being prepared" else "Queue is empty"
                        } else "Nothing queued, AutoPlay continues below",
                        Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = soft
                    )
                }
            }
            items(upNext, key = { it.videoId }) { entry ->
                QueueRow(
                    entry, soft, container, "Play next",
                    onRemove = { NetaPlayer.removeFromQueue(entry.videoId) },
                    onAdd = { NetaPlayer.playNext(entry.videoId) },
                    onSwiping = { swiping = it }
                ) {
                    NetaPlayer.play(context, entry)
                }
            }
            if (autoList.isNotEmpty()) {
                item(key = "autoplay-header") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("∞", fontSize = 26.sp, modifier = Modifier.width(44.dp))
                        Column {
                            Text("AutoPlay", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Similar music, picked to play next",
                                style = MaterialTheme.typography.bodySmall, color = soft
                            )
                        }
                    }
                }
                items(autoList, key = { it.videoId }) { entry ->
                    QueueRow(
                        entry, soft, container, "Add to queue",
                        onRemove = { NetaPlayer.removeFromQueue(entry.videoId) },
                        onAdd = { NetaPlayer.addToQueue(entry.videoId) },
                        onSwiping = { swiping = it }
                    ) {
                        NetaPlayer.play(context, entry)
                    }
                }
            }
            item(key = "queue-end") { Spacer(Modifier.height(32.dp)) }
        }
        if (removed != null) {
            UndoBar(
                removed.track.title,
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                NetaPlayer.undoRemove()
            }
        }
        }
    }
}

@Composable
private fun UndoBar(title: String, modifier: Modifier, onUndo: () -> Unit) {
    Row(
        modifier.fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .background(Color(0xFF2E2B36))
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Removed from queue",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f)
            )
            Text(
                title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        androidx.compose.material3.TextButton(onClick = onUndo) {
            Text("UNDO", fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun QueueRow(
    track: com.neta.player.data.Track,
    soft: Color,
    surface: Color,
    addLabel: String,
    onRemove: () -> Unit,
    onAdd: () -> Unit,
    onSwiping: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    val removeNow by androidx.compose.runtime.rememberUpdatedState(onRemove)
    val addNow by androidx.compose.runtime.rememberUpdatedState(onAdd)
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                androidx.compose.material3.SwipeToDismissBoxValue.EndToStart -> removeNow()
                androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd -> addNow()
                else -> {}
            }
            false // baris kembali ke tempat; daftar sendiri yang berubah
        }
    )
    val swipingNow = state.dismissDirection != androidx.compose.material3.SwipeToDismissBoxValue.Settled
    val report by androidx.compose.runtime.rememberUpdatedState(onSwiping)
    androidx.compose.runtime.LaunchedEffect(swipingNow) { report(swipingNow) }
    // Baris yang hilang di tengah geseran tidak boleh meninggalkan sheet dalam keadaan terkunci.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { report(false) } }
    androidx.compose.material3.SwipeToDismissBox(
        state = state,
        backgroundContent = {
            val direction = state.dismissDirection
            val add = direction == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
            val remove = direction == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart
            Box(
                Modifier.fillMaxSize()
                    .background(
                        when {
                            add -> Color(0xFF2E7D32)
                            remove -> Color(0xFFC62828)
                            else -> Color.Transparent
                        }
                    )
                    .padding(horizontal = 24.dp),
                contentAlignment = if (add) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                if (add) Text(addLabel, fontWeight = FontWeight.Bold)
                if (remove) Text("Remove", fontWeight = FontWeight.Bold)
            }
        }
    ) {
        Row(
            Modifier.fillMaxWidth().background(surface).menuHighlight(track, 12.dp)
                .combinedClickable(onClick = onClick, onLongClick = { TrackMenu.show(track) })
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackCover(track.thumbnailUrl, 52.dp, 10.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = soft
                )
            }
            Text(
                "⋮", color = soft, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.clickable { TrackMenu.show(track) }
                    .padding(start = 8.dp, top = 8.dp, bottom = 8.dp)
            )
        }
    }
}

// Pil tiga tombol: shuffle, repeat (mati / semua / satu lagu), AutoPlay.
@Composable
private fun ModePill(shuffle: Boolean, repeat: Int, autoplay: Boolean) {
    Row(
        Modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ModeButton("⇄", null, shuffle) { NetaPlayer.toggleShuffle() }
        ModeButton("↻", if (repeat == 2) "1" else null, repeat != 0) { NetaPlayer.cycleRepeat() }
        ModeButton("∞", null, autoplay) { NetaPlayer.toggleAutoplay() }
    }
}

@Composable
private fun ModeButton(glyph: String, badge: String?, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 52.dp, height = 40.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(19.dp))
            .background(if (on) Color.White.copy(alpha = 0.3f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(glyph, fontSize = 20.sp, color = if (on) Color.White else Color.White.copy(alpha = 0.6f))
        if (badge != null) {
            Text(
                badge, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 8.dp)
            )
        }
    }
}

@Composable
private fun RoundButton(icon: Int, label: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f))
    ) {
        Icon(painterResource(icon), label, Modifier.size(22.dp), tint = Color.White)
    }
}

@Composable
private fun PlainButton(icon: Int, label: String, size: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size((size + 20).dp)) {
        Icon(painterResource(icon), label, Modifier.size(size.dp), tint = Color.White)
    }
}

@Composable
private fun ThinBar(
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(enabled) {
                if (enabled) detectTapGestures {
                    change((it.x / size.width).coerceIn(0f, 1f))
                    done()
                }
            }
            .pointerInput(enabled) {
                if (enabled) detectHorizontalDragGestures(
                    onDragEnd = { done() },
                    onDragCancel = { done() }
                ) { pointer, _ -> change((pointer.position.x / size.width).coerceIn(0f, 1f)) }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f)))
        Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).height(7.dp).clip(CircleShape).background(Color.White))
    }
}
