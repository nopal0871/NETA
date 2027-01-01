@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.neta.player.ui

import android.content.Context
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.neta.player.data.BookCovers
import com.neta.player.data.Downloads
import com.neta.player.data.LibraryStore
import com.neta.player.data.LyricCard
import com.neta.player.data.Lyrics
import com.neta.player.data.LyricsRepo
import com.neta.player.data.PlayStats
import com.neta.player.data.Track
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.withContext

private const val PER_VOLUME = 30

private class Book(
    val key: String, val title: String, val tracks: List<Track>,
    val playlistId: String? = null, val offline: Boolean = false, val yearbook: Boolean = false
)

private val Paper = Color(0xFFD6D5D0)
private val Ink = Color(0xFF242424)
private val Faded = Color(0xFF5C5C59)
private val Ribbon = Color(0xFFC62F3A)

// Jilid 1 berisi lagu paling lama, jadi isi jilid tidak bergeser saat ada like baru.
private fun volumes(prefix: String, name: String, tracks: List<Track>, offline: Boolean = false): List<Book> {
    val parts = tracks.asReversed().chunked(PER_VOLUME)
    return parts.mapIndexed { i, part ->
        Book("$prefix-$i", if (parts.size == 1) name else "$name ${i + 1}", part.reversed(), offline = offline)
    }
}

private fun shelfBooks(): List<Book> {
    PlayStats.version // rak digambar ulang saat hitungan putar berubah
    return volumes("like", "Liked", LibraryStore.favorites) +
        LibraryStore.playlists.map { Book("pl-${it.id}", it.name, it.tracks, playlistId = it.id) } +
        volumes("off", "Offline", Downloads.tracks, offline = true) +
        listOfNotNull(LibraryStore.history.takeIf { it.isNotEmpty() }?.let { Book("recent", "Recent", it) }) +
        PlayStats.yearbooks().map { (year, tracks) -> Book("year-$year", "Yearbook $year", tracks, yearbook = true) }
}

private fun dustOf(book: Book): Float =
    if (book.key == "recent" || book.yearbook) 0f
    else PlayStats.dust(book.key, book.tracks, book.playlistId?.toLongOrNull() ?: 0L)

// Susunan buatan pengguna; buku yang belum pernah digeser ada di belakang.
private fun arrange(books: List<Book>, order: List<String>): List<Book> =
    books.sortedBy { b -> order.indexOf(b.key).let { if (it < 0) order.size else it } }

private val spineColors = mutableStateMapOf<String, Color>()
private val cloth = listOf(0xFF7B2D35, 0xFF23465C, 0xFF2F5A41, 0xFF6B4A23, 0xFF4B3666, 0xFF1F5B5E).map { Color(it) }

private fun tint(url: String): Color? {
    val cover = LyricCard.cover(url) ?: return null
    val small = android.graphics.Bitmap.createScaledBitmap(cover, 8, 8, true)
    var r = 0
    var g = 0
    var b = 0
    for (x in 0 until 8) for (y in 0 until 8) {
        val c = small.getPixel(x, y)
        r += android.graphics.Color.red(c)
        g += android.graphics.Color.green(c)
        b += android.graphics.Color.blue(c)
    }
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV(r / 64, g / 64, b / 64, hsv)
    if (hsv[1] > 0.12f) hsv[1] = hsv[1].coerceIn(0.4f, 0.85f)
    hsv[2] = hsv[2].coerceIn(0.3f, 0.6f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

@Composable
private fun spineColor(book: Book): Color {
    val url = if (book.yearbook) null else book.tracks.firstOrNull()?.thumbnailUrl
    LaunchedEffect(url) {
        if (url != null && spineColors[url] == null) {
            val found = withContext(Dispatchers.IO) { runCatching { tint(url) }.getOrNull() }
            if (found != null) spineColors[url] = found
        }
    }
    if (book.yearbook) return Color(0xFF8C6A1F)
    return url?.let { spineColors[it] } ?: cloth[(book.key.hashCode() and 0x7fffffff) % cloth.size]
}

private fun spineWidth(book: Book): Dp = (32 + minOf(book.tracks.size, 40)).dp
private fun spineHeight(book: Book): Dp = (148 + (book.key.hashCode() and 0x7fffffff) % 5 * 8).dp

@Composable
fun BookshelfScreen(onManage: (String) -> Unit, onList: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    var origin by remember { mutableStateOf(TransformOrigin.Center) }
    var query by rememberSaveable { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    val store = remember { context.getSharedPreferences("shelf", Context.MODE_PRIVATE) }
    // pembatas buku: lagu terakhir yang diputar di tiap buku
    val marks = remember {
        mutableStateMapOf<String, String>().apply {
            store.all.forEach { (k, v) -> if (k.startsWith("mark:") && v is String) put(k.removePrefix("mark:"), v) }
        }
    }
    fun mark(key: String, videoId: String) {
        marks[key] = videoId
        store.edit().putString("mark:$key", videoId).apply()
    }

    var order by remember { mutableStateOf(store.getString("order", "").orEmpty().split("\n").filter { it.isNotEmpty() }) }
    val books = arrange(shelfBooks(), order)
    var plant by remember { mutableStateOf(store.getBoolean("plant", true)) }
    var vinyl by remember { mutableStateOf(store.getBoolean("vinyl", true)) }
    var lamp by remember { mutableStateOf(store.getBoolean("lamp", true)) }
    var decorating by remember { mutableStateOf(false) }
    var shelfName by remember { mutableStateOf(store.getString("title", "Library") ?: "Library") }
    var renaming by remember { mutableStateOf(false) }
    var shakeOn by remember { mutableStateOf(store.getBoolean("shake", true)) }
    if (renaming) {
        var draft by remember { mutableStateOf(shelfName) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Shelf name") },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it.take(30) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    shelfName = draft.trim().ifEmpty { "Library" }
                    store.edit().putString("title", shelfName).apply()
                    renaming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } }
        )
    }
    if (decorating) {
        fun save(key: String, value: Boolean) = store.edit().putBoolean(key, value).apply()
        AlertDialog(
            onDismissRequest = { decorating = false },
            title = { Text("Shelf decorations") },
            text = {
                Column {
                    @Composable
                    fun Choice(name: String, value: Boolean, set: (Boolean) -> Unit) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f))
                            Switch(checked = value, onCheckedChange = set)
                        }
                    }
                    Choice("Plant", plant) { plant = it; save("plant", it) }
                    Choice("Vinyl record", vinyl) { vinyl = it; save("vinyl", it) }
                    Choice("Beat lamp", lamp) { lamp = it; save("lamp", it) }
                    Choice("Shake to drop a book", shakeOn) { shakeOn = it; save("shake", it) }
                }
            },
            confirmButton = { TextButton(onClick = { decorating = false }) { Text("Done") } }
        )
    }
    // posisi tiap buku di layar, untuk geser-susun
    val places = remember { mutableMapOf<String, Rect>() }
    var held by remember { mutableStateOf<String?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var corner by remember { mutableStateOf(Offset.Zero) }

    fun drop() {
        val key = held ?: return
        held = null
        val target = places.filterKeys { it != key }.minByOrNull { (_, r) ->
            val dx = r.center.x - finger.x
            val dy = r.center.y - finger.y
            dx * dx + dy * dy * 4
        } ?: return
        val own = places[key]
        if (own != null && own.contains(finger)) return
        val keys = books.map { it.key }.filter { it != key }.toMutableList()
        val at = keys.indexOf(target.key)
        if (at < 0) return
        keys.add(if (finger.x > target.value.center.x) at + 1 else at, key)
        order = keys
        store.edit().putString("order", keys.joinToString("\n")).apply()
    }
    val open = books.firstOrNull { it.key == openKey }
    BackHandler(enabled = open != null) { openKey = null }

    var falling by remember { mutableStateOf<String?>(null) }
    var boxHeight by remember { mutableStateOf(0) }
    val fallY = remember { Animatable(0f) }
    val fallTurn = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    ShakeEffect(shakeOn && open == null && query.isBlank()) {
        val book = books.filter { it.tracks.isNotEmpty() && it.key in places }.randomOrNull()
        if (book != null && falling == null && held == null) {
            val rect = places.getValue(book.key)
            falling = book.key
            scope.launch {
                try {
                    val density = view.resources.displayMetrics.density
                    val top = rect.top - corner.y
                    val floor = (boxHeight - 200 * density - (rect.height + rect.width) / 2).coerceAtLeast(top)
                    val side = if (rect.center.x > view.width / 2) -1f else 1f
                    fallY.snapTo(top)
                    fallTurn.snapTo(0f)
                    coroutineScope {
                        launch { fallTurn.animateTo(90f * side, tween(700)) }
                        fallY.animateTo(floor, tween(700, easing = FastOutLinearInEasing))
                    }
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    fallY.animateTo(floor - 34 * density, tween(150, easing = LinearOutSlowInEasing))
                    fallY.animateTo(floor, tween(150, easing = FastOutLinearInEasing))
                    delay(250)
                    if (openKey == null) {
                        origin = TransformOrigin(
                            (rect.center.x / view.width.coerceAtLeast(1)).coerceIn(0f, 1f), 0.85f
                        )
                        focus = null
                        openKey = book.key
                    }
                } finally {
                    falling = null
                }
            }
        }
    }

    if (open != null) {
        OpenBook(
            open, spineColor(open), origin, focus ?: marks[open.key],
            onMark = { mark(open.key, it) },
            onManage = onManage,
            onClose = { openKey = null }
        )
        return
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned {
        corner = it.boundsInRoot().topLeft
        boxHeight = it.size.height
    }) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$shelfName \u270E", style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable { renaming = true }.padding(vertical = 12.dp)
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { creating = true }) { Text("+ Book") }
            ScanButton()
            TextButton(onClick = { decorating = true }) { Text("Decor") }
            TextButton(onClick = onList) { Text("List") }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search your shelf") },
            trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("✕") } },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))

        val q = query.trim()
        if (q.isNotEmpty()) {
            // playlist didahulukan supaya hasil menunjuk ke buku yang paling berarti
            val hits = books.sortedBy { if (it.playlistId != null) 0 else 1 }
                .flatMap { b ->
                    b.tracks.filter {
                        it.title.contains(q, true) || it.artist.contains(q, true) || b.title.contains(q, true)
                    }.map { b to it }
                }
                .distinctBy { it.second.videoId }
            if (hits.isEmpty()) Text("Nothing on the shelf matches", color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(contentPadding = PaddingValues(bottom = 210.dp)) {
                items(hits, key = { it.second.videoId }) { (book, track) ->
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(
                            onClick = {
                                origin = TransformOrigin.Center
                                focus = track.videoId
                                openKey = book.key
                            },
                            onLongClick = { TrackMenu.show(track) }
                        ).padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TrackCover(track.thumbnailUrl, 46.dp, 8.dp)
                        Column(Modifier.weight(1f)) {
                            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${track.artist} · in ${book.title}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints {
                val room = maxWidth - 20.dp
                val rows = mutableListOf<MutableList<Book>>()
                var used = 0.dp
                books.forEach { b ->
                    val w = spineWidth(b) + 3.dp
                    if (rows.isEmpty() || used + w > room) {
                        rows.add(mutableListOf())
                        used = 0.dp
                    }
                    rows.last().add(b)
                    used += w
                }
                while (rows.size < 3) rows.add(mutableListOf())
                LazyColumn(contentPadding = PaddingValues(bottom = 210.dp)) {
                    if (plant || vinyl || lamp) item { Ornaments(plant, vinyl, lamp) }
                    items(rows.size) { n ->
                        Column(Modifier.fillMaxWidth().background(Color(0xFF2A1D14))) {
                            Row(
                                Modifier.fillMaxWidth().height(192.dp).padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                rows[n].forEach { book ->
                                    Spine(
                                        book, marks[book.key] != null, dustOf(book), held == book.key || falling == book.key, places,
                                        onHold = { held = book.key; finger = it },
                                        onDrag = { finger += it },
                                        onDrop = { drop() }
                                    ) { at ->
                                        origin = TransformOrigin(
                                            (at.x / view.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                            (at.y / view.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        )
                                        focus = null
                                        openKey = book.key
                                    }
                                }
                            }
                            Box(
                                Modifier.fillMaxWidth().height(14.dp)
                                    .background(Brush.verticalGradient(listOf(Color(0xFFA77B55), Color(0xFF5A3D28))))
                            )
                        }
                    }
                }
            }
        }
    }

    // buku yang sedang jatuh
    books.firstOrNull { it.key == falling }?.let { book ->
        val color = spineColor(book)
        val left = (places[book.key]?.left ?: corner.x) - corner.x
        Box(
            Modifier.graphicsLayer {
                translationX = left
                translationY = fallY.value
                rotationZ = fallTurn.value
            }.width(spineWidth(book)).height(spineHeight(book)).clip(RoundedCornerShape(5.dp)).background(color)
        ) {
            BookCovers.images[book.key]?.let {
                androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }

    // bayangan buku yang sedang dipegang
    books.firstOrNull { it.key == held }?.let { book ->
        val color = spineColor(book)
        Box(
            Modifier.graphicsLayer {
                translationX = finger.x - corner.x - size.width / 2
                translationY = finger.y - corner.y - size.height * 0.75f
                rotationZ = -6f
            }.width(spineWidth(book)).height(spineHeight(book)).clip(RoundedCornerShape(5.dp))
                .background(color.copy(alpha = 0.92f))
        )
    }
    }

    if (creating) {
        NewPlaylistDialog(
            onCreate = { name ->
                LibraryStore.createPlaylist(name)
                creating = false
            },
            onDismiss = { creating = false }
        )
    }
}

@Composable
private fun Spine(
    book: Book, marked: Boolean, dust: Float, lifted: Boolean, places: MutableMap<String, Rect>,
    onHold: (Offset) -> Unit, onDrag: (Offset) -> Unit, onDrop: () -> Unit, onOpen: (Offset) -> Unit
) {
    val color = spineColor(book)
    val photo = bookCover(book.key)
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val tap by rememberUpdatedState(onOpen)
    val hold by rememberUpdatedState(onHold)
    val move by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onDrop)
    DisposableEffect(book.key) { onDispose { places.remove(book.key) } }
    Canvas(
        Modifier.width(spineWidth(book)).height(spineHeight(book))
            .onGloballyPositioned {
                bounds = it.boundsInRoot()
                places[book.key] = bounds
            }
            .graphicsLayer { alpha = if (lifted) 0.25f else 1f }
            .pointerInput(book.key) {
                detectTapGestures(onTap = { tap(bounds.center) }, onLongPress = {})
            }
            .pointerInput(book.key) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { hold(bounds.topLeft + it) },
                    onDrag = { change, amount ->
                        change.consume()
                        move(amount)
                    },
                    onDragEnd = { release() },
                    onDragCancel = { release() }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val r = CornerRadius(5.dp.toPx())
        drawRoundRect(color, cornerRadius = r)
        if (photo != null) coverCrop(photo, r)
        drawRoundRect(
            Brush.horizontalGradient(listOf(Color(0x55000000), Color(0x33FFFFFF), Color.Transparent, Color(0x66000000))),
            cornerRadius = r
        )
        val gold = Color(0xFFD9BC7A)
        for (y in floatArrayOf(14.dp.toPx(), 19.dp.toPx(), h - 30.dp.toPx())) {
            drawRect(gold, Offset(0f, y), Size(w, 1.5.dp.toPx()))
        }
        val text = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.White.toArgb()
            textSize = 13.dp.toPx()
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val room = h - 60.dp.toPx()
        val title = TextUtils.ellipsize(book.title, text, room, TextUtils.TruncateAt.END).toString()
        drawIntoCanvas {
            val c = it.nativeCanvas
            val mid = (24.dp.toPx() + (h - 34.dp.toPx())) / 2
            c.save()
            c.rotate(90f, w / 2, mid)
            c.drawText(title, w / 2, mid + text.textSize * 0.35f, text)
            c.restore()
            text.textSize = 10.dp.toPx()
            c.drawText(book.tracks.size.toString(), w / 2, h - 12.dp.toPx(), text)
        }
        if (marked) {
            val left = w * 0.62f
            val wide = 7.dp.toPx()
            val long = 30.dp.toPx()
            val tail = Path().apply {
                moveTo(left, 0f)
                lineTo(left + wide, 0f)
                lineTo(left + wide, long)
                lineTo(left + wide / 2, long - wide * 0.8f)
                lineTo(left, long)
                close()
            }
            drawPath(tail, Ribbon)
        }
        if (dust > 0f) dustLayer(dust, book.key.hashCode())
    }
}

@Composable
private fun bookCover(key: String): ImageBitmap? {
    val context = LocalContext.current
    LaunchedEffect(key) { BookCovers.load(context, key) }
    return BookCovers.images[key]
}

// Foto dipotong di tengah mengikuti bentuk punggung buku, agak digelapkan agar judul terbaca.
private fun DrawScope.coverCrop(photo: ImageBitmap, radius: CornerRadius) {
    val shape = Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, radius))
    }
    val scale = maxOf(size.width / photo.width, size.height / photo.height)
    val w = (size.width / scale).toInt().coerceIn(1, photo.width)
    val h = (size.height / scale).toInt().coerceIn(1, photo.height)
    clipPath(shape) {
        drawImage(
            photo,
            srcOffset = IntOffset((photo.width - w) / 2, (photo.height - h) / 2),
            srcSize = IntSize(w, h),
            dstSize = IntSize(size.width.toInt(), size.height.toInt())
        )
        drawRect(Color(0x4D000000))
    }
}

private fun DrawScope.dustLayer(amount: Float, seed: Int) {
    drawRect(Color(0xFFB9AD9B).copy(alpha = 0.42f * amount))
    val random = kotlin.random.Random(seed)
    val count = (size.width * size.height / 260f * amount).toInt().coerceIn(20, 2500)
    repeat(count) {
        drawCircle(
            Color(0xFFE8E0D0).copy(alpha = 0.25f + random.nextFloat() * 0.5f),
            radius = 1f + random.nextFloat() * 3f,
            center = Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
        )
    }
}

@Composable
private fun OpenBook(
    book: Book, color: Color, origin: TransformOrigin, start: String?,
    onMark: (String) -> Unit, onManage: (String) -> Unit, onClose: () -> Unit
) {
    val context = LocalContext.current
    val zoom = remember { Animatable(0f) }
    val flip = remember { Animatable(0f) }
    val dust = remember { dustOf(book) }
    var clean by remember { mutableStateOf(dust == 0f) }
    val wipes = remember { mutableStateListOf<Pair<Offset, Offset>>() }
    var travelled by remember { mutableFloatStateOf(0f) }
    var moving by remember { mutableStateOf<Track?>(null) }
    var lending by remember { mutableStateOf(false) }
    if (lending) LendDialog(book.title, book.tracks) { lending = false }
    var renamingList by remember { mutableStateOf(false) }
    if (renamingList && book.playlistId != null) {
        RenamePlaylistDialog(book.playlistId, book.title) { renamingList = false }
    }
    val photo = bookCover(book.key)
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            if (!BookCovers.save(context, book.key, uri)) {
                android.widget.Toast.makeText(context, "Could not use that photo", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun pickPhoto() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Book cover") },
        text = { Text("Change the photo or go back to the default cover?") },
        confirmButton = { TextButton(onClick = { choosing = false; pickPhoto() }) { Text("Change photo") } },
        dismissButton = {
            TextButton(onClick = { choosing = false; BookCovers.remove(context, book.key) }) { Text("Remove") }
        }
    )
    var receipt by remember { mutableStateOf(false) }
    if (receipt) ReceiptDialog(book.title, book.tracks) { receipt = false }
    LaunchedEffect(Unit) { zoom.animateTo(1f, tween(320)) }
    LaunchedEffect(clean) {
        if (clean) {
            delay(280)
            flip.animateTo(1f, tween(520))
        }
    }

    val playing = NetaPlayer.current
    val inBook = playing != null && book.tracks.any { it.videoId == playing.videoId }
    LaunchedEffect(playing?.videoId) { if (inBook) onMark(playing!!.videoId) }
    val shown = if (inBook) playing else book.tracks.firstOrNull { it.videoId == start } ?: book.tracks.firstOrNull()

    var lyrics by remember { mutableStateOf<Lyrics?>(null) }
    var line by remember { mutableStateOf("") }
    LaunchedEffect(playing?.videoId, inBook) {
        lyrics = null
        line = ""
        if (inBook && playing != null) lyrics = runCatching { LyricsRepo.load(playing) }.getOrNull()
    }
    LaunchedEffect(lyrics) {
        val l = lyrics ?: return@LaunchedEffect
        if (!l.synced) return@LaunchedEffect
        while (true) {
            val at = NetaPlayer.position()
            line = l.lines.lastOrNull { it.timeMs <= at }?.text.orEmpty()
            delay(400)
        }
    }

    fun play(index: Int) {
        if (book.offline) NetaPlayer.playCycle(context, book.tracks, index)
        else NetaPlayer.playAll(context, book.tracks, index)
        onMark(book.tracks[index].videoId)
    }

    Box(
        Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 190.dp)
            .graphicsLayer {
                val t = zoom.value
                scaleX = 0.15f + 0.85f * t
                scaleY = 0.15f + 0.85f * t
                alpha = t
                transformOrigin = origin
            }
    ) {
        Column(
            Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Paper).padding(horizontal = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("‹ Shelf", color = Ink) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { if (photo == null) pickPhoto() else choosing = true }) { Text("Cover", color = Ink) }
                if (book.playlistId != null) {
                    TextButton(onClick = { onManage(book.playlistId) }) { Text("Manage", color = Ink) }
                }
                TextButton(onClick = { play(0) }, enabled = book.tracks.isNotEmpty()) { Text("Play all", color = Ink) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (book.playlistId != null) "${book.title} \u270E" else book.title,
                    style = MaterialTheme.typography.titleLarge, color = Ink, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable(enabled = book.playlistId != null) { renamingList = true }
                )
                TextButton(onClick = { receipt = true }, enabled = book.tracks.isNotEmpty()) { Text("Receipt", color = Ink) }
                TextButton(onClick = { lending = true }, enabled = book.tracks.isNotEmpty()) { Text("Lend (QR)", color = Ink) }
            }
            if (shown != null) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackCover(shown.thumbnailUrl, 104.dp, 8.dp, 544)
                    Column(Modifier.weight(1f)) {
                        Text(shown.title, color = Ink, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(shown.artist, color = Faded, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (line.isNotBlank()) Text(
                            line, color = Ink, fontStyle = FontStyle.Italic, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x33000000)))

            if (book.tracks.isEmpty()) {
                Text(
                    "This book is still empty. Use ··· in Now Playing → Add to playlist",
                    color = Faded, modifier = Modifier.padding(vertical = 16.dp)
                )
            } else BoxWithConstraints(Modifier.weight(1f)) {
                val perPage = ((maxHeight - 26.dp) / 50.dp).toInt().coerceAtLeast(2)
                val pages = book.tracks.chunked(perPage)
                val first = book.tracks.indexOfFirst { it.videoId == start }.coerceAtLeast(0) / perPage
                val pager = rememberPagerState(initialPage = first) { pages.size }
                Column {
                    HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
                        Column(
                            Modifier.fillMaxSize().graphicsLayer {
                                val off = (pager.currentPage - page) + pager.currentPageOffsetFraction
                                rotationY = -off.coerceIn(-1f, 1f) * 55f
                                transformOrigin = TransformOrigin(if (off > 0f) 1f else 0f, 0.5f)
                                cameraDistance = 16f * density
                            }.background(Paper).drawBehind {
                                val gap = 50.dp.toPx()
                                var y = gap
                                while (y <= size.height) {
                                    drawLine(Color(0x40000000), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                                    y += gap
                                }
                                val x = 43.dp.toPx()
                                drawLine(Color(0x66C62F3A), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                            }
                        ) {
                            pages.getOrElse(page) { emptyList() }.forEachIndexed { i, track ->
                                val active = track.videoId == playing?.videoId
                                Row(
                                    Modifier.fillMaxWidth().height(50.dp)
                                        .background(if (track.videoId == start || active) Color(0x14000000) else Color.Transparent)
                                        .combinedClickable(
                                            onClick = { play(page * perPage + i) },
                                            onLongClick = { TrackMenu.show(track) }
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(Modifier.width(4.dp).fillMaxHeight().background(if (active) Ribbon else Color.Transparent))
                                    Text("${page * perPage + i + 1}", color = Faded, modifier = Modifier.width(24.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(track.title, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            track.artist, color = Faded, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    TextButton(onClick = { moving = track }) { Text("⇄", color = Faded) }
                                }
                            }
                        }
                    }
                    Text(
                        "Page ${pager.currentPage + 1} of ${pages.size}", color = Faded, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    )
                }
            }
        }
        moving?.let { track ->
            val others = LibraryStore.playlists.filter { it.id != book.playlistId }
            AlertDialog(
                onDismissRequest = { moving = null },
                title = { Text(if (book.playlistId != null) "Move to which book?" else "Copy to which book?") },
                text = {
                    if (others.isEmpty()) Text("Make another book first with + Book on the shelf")
                    else LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(others, key = { it.id }) { target ->
                            Text(
                                target.name,
                                Modifier.fillMaxWidth().clickable {
                                    LibraryStore.addToPlaylist(target.id, track)
                                    book.playlistId?.let { LibraryStore.removeFromPlaylist(it, track.videoId) }
                                    moving = null
                                }.padding(vertical = 12.dp)
                            )
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { moving = null }) { Text("Cancel") } }
            )
        }
        // sampul yang membuka
        if (flip.value < 1f) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    rotationY = -100f * flip.value
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    cameraDistance = 16f * density
                }.clip(RoundedCornerShape(14.dp)).background(color),
                contentAlignment = Alignment.Center
            ) {
                if (photo != null) {
                    androidx.compose.foundation.Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Color(0x59000000)))
                }
                Text(
                    book.title, color = Color.White, style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp)
                )
                if (!clean) {
                    Canvas(
                        Modifier.fillMaxSize()
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .pointerInput(Unit) {
                                detectDragGestures { change, amount ->
                                    change.consume()
                                    wipes.add(change.position - amount to change.position)
                                    travelled += amount.getDistance()
                                    if (travelled > size.width * 4f && !clean) {
                                        clean = true
                                        PlayStats.wiped(book.key)
                                    }
                                }
                            }
                    ) {
                        dustLayer(1f, book.key.hashCode())
                        wipes.forEach { (from, to) ->
                            drawLine(
                                Color.Transparent, from, to, strokeWidth = 56.dp.toPx(),
                                cap = StrokeCap.Round, blendMode = BlendMode.Clear
                            )
                        }
                    }
                    Text(
                        "Dusty book. Wipe it with your finger", color = Color.White,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)
                    )
                }
            }
        }
    }
}
