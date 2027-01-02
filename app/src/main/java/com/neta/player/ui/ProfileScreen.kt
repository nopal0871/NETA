package com.neta.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import com.neta.player.ui.components.NetaGlassSurface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen() {
    var showDeveloper by rememberSaveable { mutableStateOf(false) }

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showAudio by rememberSaveable { mutableStateOf(false) }
    var showPlayback by rememberSaveable { mutableStateOf(false) }
    var showCrossfade by rememberSaveable { mutableStateOf(false) }
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var showLogout by rememberSaveable { mutableStateOf(false) }
    var showEq by rememberSaveable { mutableStateOf(false) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    var showPhoto by rememberSaveable { mutableStateOf(false) }
    if (showPhoto) PhotoSongScreen { showPhoto = false }
    var showArena by rememberSaveable { mutableStateOf(false) }
    if (showArena) ArenaScreen { showArena = false }
    com.neta.player.data.YtAuth.init(androidx.compose.ui.platform.LocalContext.current)
    androidx.compose.runtime.LaunchedEffect(com.neta.player.data.YtAuth.loggedIn) {
        com.neta.player.data.YtAuth.refreshName()
    }

    BackHandler(enabled = showDeveloper) { showDeveloper = false }
    BackHandler(enabled = showSettings) { showSettings = false }
    BackHandler(enabled = showAudio) { showAudio = false }
    BackHandler(enabled = showPlayback) { showPlayback = false }
    BackHandler(enabled = showLogin) { showLogin = false }
    BackHandler(enabled = showEq) { showEq = false }
    BackHandler(enabled = showStats) { showStats = false }

    if (showLogout) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showLogout = false },
            title = { androidx.compose.material3.Text("YouTube Music") },
            text = { androidx.compose.material3.Text("Sign out? Your personal Home and library will be hidden. NETA keeps working without an account.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    com.neta.player.data.YtAuth.logout(); showLogout = false
                }) { androidx.compose.material3.Text("Sign out") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showLogout = false }) {
                    androidx.compose.material3.Text("Cancel")
                }
            }
        )
    }
    if (showDeveloper) {
        DeveloperScreen(onBack = { showDeveloper = false })
    } else if (showSettings) {
        SettingsScreen(onBack = { showSettings = false })
    } else if (showAudio) {
        AudioQualityScreen(onBack = { showAudio = false })
    } else if (showPlayback) {
        PlaybackScreen(onBack = { showPlayback = false })
    } else if (showEq) {
        EqualizerScreen(onBack = { showEq = false })
    } else if (showStats) {
        StatsScreen(onBack = { showStats = false })
    } else if (showLogin) {
        YtLoginScreen(onClose = { showLogin = false })
    } else if (showCrossfade) {
        CrossfadeScreen(onBack = { showCrossfade = false })
    } else {
        Page("Profile") {
            Item("Monthly stats", "Top songs, artists and listening time") { showStats = true }
            Item("Appearance", com.neta.player.data.UiPrefs.summary()) {
                showSettings = true
            }
            Item("Home video", if (com.neta.player.data.UiPrefs.showHero) "On: 16:9 photo or video on Home" else "Off") {
                com.neta.player.data.UiPrefs.chooseShowHero(!com.neta.player.data.UiPrefs.showHero)
            }
            Item("Audio quality", com.neta.player.data.UiPrefs.qualitySummary()) {
                showAudio = true
            }
            Item("Playback", "Best part, audio quality badge") {
                showPlayback = true
            }
            Item("Photo + song", "Put a song card on your photo") { showPhoto = true }
            Item("Arena", "Music challenge games") { showArena = true }
            Item("Equalizer", com.neta.player.playback.Eq.summary()) { showEq = true }
            Item("Crossfade", com.neta.player.data.UiPrefs.crossfadeSummary()) {
                showCrossfade = true
            }
            Item("YouTube Music", com.neta.player.data.YtAuth.summary()) {
                if (com.neta.player.data.YtAuth.loggedIn) showLogout = true else showLogin = true
            }
            if (com.neta.player.data.YtAuth.loggedIn) {
                Item(
                    "Sync with YouTube Music",
                    if (com.neta.player.data.YtSync.enabled) "On: likes and playlists sync both ways" else "Off: likes stay on this device"
                ) { com.neta.player.data.YtSync.turn(!com.neta.player.data.YtSync.enabled) }
            }
            val context = androidx.compose.ui.platform.LocalContext.current
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            Item("Check for updates", "Get the newest NETA build") {
                scope.launch {
                    val message = com.neta.player.data.AppUpdate.check(context, true)
                    if (message.isNotEmpty()) android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            Item("Automatic update check", if (com.neta.player.data.AppUpdate.auto) "On" else "Off") {
                com.neta.player.data.AppUpdate.toggle(context)
            }
            Item("Playback log", "Share events to track the repeat bug") {
                com.neta.player.playback.NetaPlayer.shareLog()
            }
            Item("About Developer", "Meet the maker of NETA") {
                showDeveloper = true
            }
        }
    }
}

@Composable
private fun Page(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        content()
    }
}

@Composable
private fun Item(title: String, subtitle: String, onClick: (() -> Unit)? = null) {
    NetaGlassSurface(modifier = Modifier.fillMaxWidth()) {
        val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
        Column(Modifier.fillMaxWidth().then(click).padding(18.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
