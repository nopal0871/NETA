package com.neta.player.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.neta.player.data.Cutout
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

private const val MAX_CARDS = 5

private data class Sticker(
    val track: Track?, val x: Float = 0.5f, val y: Float = 0.75f, val scale: Float = 1f,
    val angle: Float = 0f, val big: Boolean = false, val behind: Boolean = false
)

private fun Sticker.item(arts: Map<String, Bitmap?>): PhotoCard.Item? = track?.let {
    PhotoCard.Item(it.title, it.artist, arts[it.videoId], x, y, scale, angle, big, behind)
}

@Composable
fun PhotoSongScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var stamp by rememberSaveable { mutableIntStateOf(0) }
    var base by remember { mutableStateOf<Bitmap?>(null) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var soft by remember { mutableStateOf<Bitmap?>(null) }
    val cards = remember { mutableStateListOf(Sticker(NetaPlayer.current)) }
    var selected by remember { mutableIntStateOf(0) }
    val arts = remember { mutableStateMapOf<String, Bitmap?>() }
    var mask by remember { mutableStateOf<Bitmap?>(null) }
    var front by remember { mutableStateOf<Bitmap?>(null) }
    var finding by remember { mutableStateOf(false) }
    var exposure by remember { mutableFloatStateOf(0f) }
    var gamma by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var filter by remember { mutableIntStateOf(0) }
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

    val openCamera = { runCatching { camera.launch(cameraUri) }.onFailure { note = "No camera app" }; Unit }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) note = "Camera permission is needed"
        if (ok) openCamera()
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
    LaunchedEffect(cards.map { it.track?.videoId }) {
        cards.mapNotNull { it.track }.forEach { t ->
            if (arts[t.videoId] == null) {
                arts[t.videoId] = withContext(Dispatchers.IO) { LyricCard.cover(t.thumbnailUrl) }
            }
        }
    }
    // Orang hanya dicari kalau ada kartu yang diminta di belakangnya.
    val wantCut = cards.any { it.behind }
    LaunchedEffect(base) { mask = null }
    LaunchedEffect(base, wantCut) {
        val b = base ?: return@LaunchedEffect
        if (!wantCut) return@LaunchedEffect
        finding = true
        note = "Finding people..."
        mask = withContext(Dispatchers.Default) { runCatching { Cutout.mask(b) }.getOrNull() }
        note = if (mask == null) "No person found in this photo" else ""
        finding = false
    }
    LaunchedEffect(photo, mask) {
        val p = photo
        val m = mask
        front = if (p == null || m == null) null else withContext(Dispatchers.Default) { Cutout.apply(p, m) }
    }

    fun edit(change: (Sticker) -> Sticker) {
        if (selected in cards.indices) cards[selected] = change(cards[selected])
    }

    // Kartu teratas di bawah jari: kartu depan dulu, baru yang di belakang orang.
    fun pick(x: Float, y: Float, w: Float, h: Float) {
        val order = cards.indices.reversed().sortedBy { cards[it].behind }
        val found = order.firstOrNull { n -> cards[n].item(arts)?.let { PhotoCard.hit(it, x, y, w, h) } == true }
        if (found != null) selected = found
    }

    // kind: 0 PNG, 1 JPG, 2 Live, 3 Video, 4 bagikan foto, 5 bagikan video.
    fun export(kind: Int) {
        val p = photo ?: return
        val s = soft ?: return
        if (busy || finding) return
        busy = true
        note = "Rendering..."
        val scene = MotionPhoto.Scene(p, if (wantCut) front else null, cards.mapNotNull { it.item(arts) })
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
                TextButton(onClick = {
                    val granted = context.checkSelfPermission(android.Manifest.permission.CAMERA) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (granted) openCamera() else askCamera.launch(android.Manifest.permission.CAMERA)
                }) { Text("Camera") }
                TextButton(onClick = { gallery.launch("image/*") }) { Text("Gallery") }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val p = photo
                val s = soft
                if (p == null || s == null) {
                    Text("Take or choose a photo", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Canvas(
                        Modifier.aspectRatio(p.width.toFloat() / p.height)
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    pick(down.position.x, down.position.y, size.width.toFloat(), size.height.toFloat())
                                }
                            }
                            .pointerInput(Unit) {
                                // satu jari geser, dua jari perbesar dan putar
                                detectTransformGestures { _, pan, zoom, rotation ->
                                    edit {
                                        it.copy(
                                            x = (it.x + pan.x / size.width).coerceIn(0f, 1f),
                                            y = (it.y + pan.y / size.height).coerceIn(0f, 1f),
                                            scale = (it.scale * zoom).coerceIn(0.25f, 3f),
                                            angle = (it.angle + rotation + 540f) % 360f - 180f
                                        )
                                    }
                                }
                            }
                    ) {
                        val items = cards.mapNotNull { it.item(arts) }
                        val current = cards.getOrNull(selected)?.item(arts)
                        drawIntoCanvas {
                            PhotoCard.draw(
                                it.nativeCanvas, size.width, size.height, p, s, items,
                                if (wantCut) front else null
                            )
                            if (cards.size > 1 && current != null) {
                                PhotoCard.outline(it.nativeCanvas, current, size.width, size.height)
                            }
                        }
                    }
                }
            }
            if (note.isNotEmpty()) Text(note, color = MaterialTheme.colorScheme.primary)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cards.indices.forEach { n ->
                    FilterChip(selected = selected == n, onClick = { selected = n }, label = { Text("${n + 1}") })
                }
                if (cards.size < MAX_CARDS) AssistChip(
                    onClick = {
                        cards.add(Sticker(null, y = 0.15f + 0.15f * cards.size))
                        selected = cards.lastIndex
                        tab = 0
                        note = "Pick a song for card ${cards.size}"
                    },
                    label = { Text("+ Card") }
                )
                if (cards.size > 1) AssistChip(
                    onClick = {
                        cards.removeAt(selected)
                        selected = selected.coerceAtMost(cards.lastIndex)
                    },
                    label = { Text("Remove") }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Song", "Card", "Photo").forEachIndexed { i, name ->
                    FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(name) })
                }
            }
            val card = cards.getOrNull(selected) ?: cards.first()
            Box(Modifier.height(210.dp).fillMaxWidth()) {
                when (tab) {
                    0 -> SongPicker(card.track) { t ->
                        edit { it.copy(track = t) }
                        note = ""
                    }
                    1 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !card.big, onClick = { edit { it.copy(big = false) } }, label = { Text("Small") })
                            FilterChip(selected = card.big, onClick = { edit { it.copy(big = true) } }, label = { Text("Large") })
                            FilterChip(selected = card.behind, onClick = { edit { it.copy(behind = !it.behind) } }, label = { Text("Behind person") })
                        }
                        Line("Size", card.scale, 0.25f..3f) { v -> edit { it.copy(scale = v) } }
                        Line("Rotate", card.angle, -180f..180f) { v -> edit { it.copy(angle = v) } }
                        TextButton(onClick = { edit { it.copy(angle = 0f) } }) { Text("Straighten") }
                        Text("On the photo: drag to move, pinch to resize, twist to rotate", style = MaterialTheme.typography.bodySmall)
                    }
                    else -> Column(Modifier.fillMaxSize()) {
                        Line("Exposure", exposure, -1f..1f) { exposure = it }
                        Line("Gamma", gamma, 0.5f..2f) { gamma = it }
                        Line("Saturation", saturation, 0f..2f) { saturation = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Normal", "Mono", "Sepia").forEachIndexed { i, name ->
                                FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(name) })
                            }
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
