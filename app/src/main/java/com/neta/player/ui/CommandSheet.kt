package com.neta.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.neta.player.R
import com.neta.player.data.Commander
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// Riwayat chat bertahan selama aplikasi hidup. true = pesan pengguna.
private object CommandChat {
    val lines = mutableStateListOf(false to "Mau denger apa?")
}

// Ombak NETA satu warna; bagian terang logo dibuat agak tembus supaya garisnya tetap terlihat.
@Composable
private fun rememberMark(): ImageBitmap {
    val resources = LocalContext.current.resources
    return remember {
        val source = BitmapFactory.decodeResource(resources, R.drawable.logo_neta)
        val w = source.width
        val h = source.height
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val c = px[i]
            val light = (((c shr 16) and 255) * 299 + ((c shr 8) and 255) * 587 + (c and 255) * 114) / 1000
            val keep = 1f - 0.6f * ((light - 90) / 140f).coerceIn(0f, 1f)
            px[i] = (((c ushr 24) * keep).toInt() shl 24) or 0xFFFFFF
        }
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

@Composable
internal fun CommandButton() {
    var open by remember { mutableStateOf(false) }
    val mark = rememberMark()
    Box(
        Modifier.size(52.dp).clip(CircleShape).clickable { open = true },
        contentAlignment = Alignment.Center
    ) {
        Image(
            mark, "Perintah NETA", Modifier.size(44.dp),
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onBackground)
        )
    }
    if (open) CommandSheet { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommandSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberLazyListState()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun send(message: String) {
        val clean = message.trim()
        if (clean.isEmpty() || busy) return
        text = ""
        busy = true
        CommandChat.lines.add(true to clean)
        scope.launch {
            try {
                CommandChat.lines.add(false to Commander.run(context, clean))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CommandChat.lines.add(false to "Gagal: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(CommandChat.lines.size, busy) {
        state.animateScrollToItem(CommandChat.lines.size)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.75f).imePadding().padding(horizontal = 16.dp)) {
            Text("NETA", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
                state = state,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(CommandChat.lines) { (mine, line) ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                        Text(
                            line,
                            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (mine) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            color = if (mine) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                item {
                    if (busy) CircularProgressIndicator(Modifier.size(24.dp)) else Spacer(Modifier.height(1.dp))
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("putar lagu", "buat antrean santai", "timer 30 menit", "lagi muter apa", "ini lagu AI", "buat playlist galau").forEach { example ->
                    SuggestionChip(onClick = { send(example) }, label = { Text(example) })
                }
            }
            Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    modifier = Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("putar, antrekan, buat playlist") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send(text) })
                )
                TextButton(onClick = { send(text) }, enabled = !busy && text.isNotBlank()) { Text("Kirim") }
            }
        }
    }
}
