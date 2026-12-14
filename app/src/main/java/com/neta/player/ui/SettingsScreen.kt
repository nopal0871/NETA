package com.neta.player.ui

import kotlinx.coroutines.withContext

import kotlinx.coroutines.launch

import kotlinx.coroutines.Dispatchers

import com.neta.player.data.FontStore

import androidx.compose.ui.platform.LocalContext

import androidx.compose.runtime.rememberCoroutineScope

import androidx.activity.result.contract.ActivityResultContracts

import androidx.activity.compose.rememberLauncherForActivityResult

import android.widget.Toast

import com.neta.player.ui.theme.brutal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.neta.player.data.UiPrefs

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "←",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.clickable(onClick = onBack).padding(end = 16.dp)
            )
            Text(
                "Appearance",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Group("Theme") {
            Option("Follow system", UiPrefs.theme == 0) { UiPrefs.chooseTheme(0) }
            Option("Light", UiPrefs.theme == 1) { UiPrefs.chooseTheme(1) }
            Option("Dark", UiPrefs.theme == 2) { UiPrefs.chooseTheme(2) }
        }

        Group("Style") {
            Option("NETA", UiPrefs.style == 0) { UiPrefs.chooseStyle(0) }
            Option("Neo-brutal", UiPrefs.style == 1) { UiPrefs.chooseStyle(1) }
        }

        FontGroup()

        Group("Shelf size") {
            Option("Small (compact)", UiPrefs.shelfSize == 0) { UiPrefs.chooseShelfSize(0) }
            Option("Medium", UiPrefs.shelfSize == 1) { UiPrefs.chooseShelfSize(1) }
            Option("Large", UiPrefs.shelfSize == 2) { UiPrefs.chooseShelfSize(2) }
        }

        Group("Navigation bar") {
            SliderRow("Blur", UiPrefs.navBlur, 0f..30f, "${UiPrefs.navBlur.toInt()} dp") {
                UiPrefs.chooseNavBlur(it)
            }
            SliderRow("Darkness", UiPrefs.navDim, 0f..1f, "${(UiPrefs.navDim * 100).toInt()}%") {
                UiPrefs.chooseNavDim(it)
            }
        }

        Group("Mini player") {
            SliderRow("Blur", UiPrefs.miniBlur, 0f..30f, "${UiPrefs.miniBlur.toInt()} dp") {
                UiPrefs.chooseMiniBlur(it)
            }
            SliderRow("Darkness", UiPrefs.miniDim, 0f..1f, "${(UiPrefs.miniDim * 100).toInt()}%") {
                UiPrefs.chooseMiniDim(it)
            }
        }

        Text(
            "Blur 0 and Darkness 0% make a bar fully clear. The bars below update as you drag.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        TextButton(onClick = { UiPrefs.resetBars() }) { Text("Reset bars to default") }
        Spacer(Modifier.height(200.dp))
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp)
        )
        Column(
            Modifier.fillMaxWidth()
                .brutal(RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (com.neta.player.ui.theme.LocalBrutal.current) 1f else 0.5f))
        ) { content() }
    }
}

@Composable
private fun Option(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
        RadioButton(selected = selected, onClick = null)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
            Text(
                valueText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun FontGroup() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val message = withContext(Dispatchers.IO) { FontStore.import(context, uris) }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    Group("Font") {
        Option("NETA (default)", FontStore.selected == null) { FontStore.choose(null) }
        FontStore.fonts.forEach { font ->
            Row(
                Modifier.fillMaxWidth().clickable { FontStore.choose(font.id) }
                    .padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    font.name,
                    Modifier.weight(1f).padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = FontStore.familyOf(font.id)
                )
                RadioButton(selected = FontStore.selected == font.id, onClick = null)
                Text(
                    "\u2715",
                    Modifier.clickable { FontStore.remove(font.id) }.padding(horizontal = 14.dp, vertical = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            "Import fonts (.ttf, .otf)",
            Modifier.fillMaxWidth().clickable { picker.launch(arrayOf("*/*")) }
                .padding(horizontal = 18.dp, vertical = 12.dp),
            color = MaterialTheme.colorScheme.primary
        )
    }
}
