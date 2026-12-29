package com.neta.player.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.neta.player.data.LibraryStore
import com.neta.player.data.LyricCard
import com.neta.player.data.MotionPhoto
import com.neta.player.data.PhotoCard
import com.neta.player.data.Track
import com.neta.player.data.searchSongs
import com.neta.player.playback.NetaPlayer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PhotoSongScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var stamp by rememberSaveable { mutableIntStateOf(0) }
    var base by remember { mutableStateOf<Bitmap?>(null) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var soft by remember { mutableStateOf<Bitmap?>(null) }
    var track by remember { mutableStateOf(NetaPlayer.current) }
    var art by remember { mutableStateOf<Bitmap?>(null) }
    var exposure by remember { mutableFloatStateOf(0f) }
    var gamma by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var filter by remember { mutableIntStateOf(0) }
    var cardScale by remember { mutableFloatStateOf(1f) }
    var cx by remember { mutableFloatStateOf(0.5f) }
    var cy by remember { mutableFloatStateOf(0.75f) }
    var tab by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val cameraUri = remember {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        FileProvider.getUriForFile(context, context.packageName + ".share", File(dir, "camera.jpg"))
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        if (it != null) {
            source = it.toString()
            stamp++
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) {
            source = cameraUri.toString()
            stamp++
        }
    }

    LaunchedEffect(source, stamp) {
        val s = source ?: return@LaunchedEffect
        base = withContext(Dispatchers.IO) { PhotoCard.load(context, Uri.parse(s)) }
        if (base == null) note = "Could not open that photo"
    }
    LaunchedEffect(base, exposure, gamma, saturation, filter) {
        val b = base ?: return@LaunchedEffect
        delay(80)
        val done = withContext(Dispatchers.Default) {
            val p = PhotoCard.adjust(b, exposure, gamma, saturation, filter)
            p to PhotoCard.blur(p)
        }
        soft = done.second
        photo = done.first
    }
    LaunchedEffect(track?.videoId) {
        art = null
        art = withContext(Dispatchers.IO) { LyricCard.cover(track?.thumbnailUrl) }
    }

    // kind: 0 PNG, 1 JPG, 2 Live, 3 Video, 4 bagikan foto, 5 bagikan video.
    fun export(kind: Int) {
        val p = photo ?: return
        val s = soft ?: return
        if (busy) return
        busy = true
        note = "Rendering..."
        val scene = MotionPhoto.Scene(p, art, track?.title, track?.artist.orEmpty(), cx, cy, cardScale)
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    when (kind) {
                        0, 1 -> {
                            if (PhotoCard.save(context, MotionPhoto.still(scene, s), kind == 0)) "Saved to Pictures/NETA"
                            else "Saving needs Android 10, use Share"
                        }
                        2 -> MotionPhoto.saveLive(context, scene, s)
                        3 -> MotionPhoto.saveVideo(context, scene)
                        4 -> {
                            MotionPhoto.sharePhoto(context, MotionPhoto.still(scene, s))
                            ""
                        }
                        else -> {
                            MotionPhoto.shareVideo(context, scene)
                            ""
                        }
                    }
                }.getOrElse { "Failed: ${it.message}" }
            }
            note = result
            busy = false
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("\u2190 Back") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { runCatching { camera.launch(cameraUri) }.onFailure { note = "No camera app" } }) { Text("Camera") }
                TextButton(onClick = { gallery.launch("image/*") }) { Text("Gallery") }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val p = photo
                val s = soft
                if (p == null || s == null) {
                    Text("Take or choose a photo", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Canvas(
                        Modifier.aspectRatio(p.width.toFloat() / p.height).pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                cx = (cx + drag.x / size.width).coerceIn(0f, 1f)
                                cy = (cy + drag.y / size.height).coerceIn(0f, 1f)
                            }
                        }
                    ) {
                        val t = track
                        drawIntoCanvas {
                            PhotoCard.draw(
                                it.nativeCanvas, size.width, size.height, p, s, art,
                                t?.title, t?.artist.orEmpty(), cx, cy, cardScale
                            )
                        }
                    }
                }
            }
            if (note.isNotEmpty()) Text(note, color = MaterialTheme.colorScheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Song") })
                FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Adjust") })
            }
            Box(Modifier.height(210.dp).fillMaxWidth()) {
                if (tab == 0) SongPicker(track) { track = it }
                else Column(Modifier.fillMaxSize()) {
                    Line("Exposure", exposure, -1f..1f) { exposure = it }
                    Line("Gamma", gamma, 0.5f..2f) { gamma = it }
                    Line("Saturation", saturation, 0f..2f) { saturation = it }
                    Line("Card size", cardScale, 0.6f..1.25f) { cardScale = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Normal", "Mono", "Sepia").forEachIndexed { i, name ->
                            FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(name) })
                        }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                listOf("PNG", "JPG", "Live", "Video", "Share", "Share video").forEachIndexed { i, name ->
                    TextButton(enabled = !busy && photo != null, onClick = { export(i) }) { Text(name) }
                }
            }
        }
    }
}

@Composable
private fun Line(name: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(90.dp), style = MaterialTheme.typography.bodySmall)
        Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SongPicker(current: Track?, onPick: (Track) -> Unit) {
    var from by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<Track>()) }
    LaunchedEffect(query) {
        if (query.isBlank()) return@LaunchedEffect
        delay(400)
        found = withContext(Dispatchers.IO) { runCatching { searchSongs(query.trim(), false) }.getOrDefault(emptyList()) }
    }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Playing", "Library", "Search").forEachIndexed { i, name ->
                FilterChip(selected = from == i, onClick = { from = i }, label = { Text(name) })
            }
        }
        if (from == 2) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Search songs") }, modifier = Modifier.fillMaxWidth()
            )
        }
        val list = when (from) {
            0 -> listOfNotNull(NetaPlayer.current)
            1 -> (LibraryStore.favorites + LibraryStore.playlists.flatMap { it.tracks }).distinctBy { it.videoId }
            else -> found
        }
        if (current != null) Text("Selected: ${current.title}", maxLines = 1, style = MaterialTheme.typography.bodySmall)
        LazyColumn {
            items(list, key = { it.videoId }) { t -> TrackRow(t, onPlay = { onPick(t) }) }
        }
    }
}
