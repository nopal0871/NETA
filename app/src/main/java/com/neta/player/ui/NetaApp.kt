package com.neta.player.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.neta.player.R
import com.neta.player.playback.NetaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

private enum class NetaTab(val label: String, @DrawableRes val icon: Int) {
    Home("Home", R.drawable.ic_home),
    Search("Search", R.drawable.ic_search),
    Library("Library", R.drawable.ic_library),
    Profile("Profile", R.drawable.ic_profile)
}

@Composable
fun NetaApp() {
    var selected by rememberSaveable { mutableStateOf(NetaTab.Home) }
    BackHandler(enabled = selected != NetaTab.Home) { selected = NetaTab.Home }
    var showPlayer by rememberSaveable { mutableStateOf(false) }

    val colors = MaterialTheme.colorScheme
    val backdrop = rememberLayerBackdrop()
    val barShape = RoundedCornerShape(36.dp)

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Box {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(backdrop)
                    .background(colors.background)
                    .statusBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                if (selected == NetaTab.Profile) ProfileScreen()
                else if (selected == NetaTab.Search) SearchScreen()
                else if (selected == NetaTab.Library) LibraryScreen()
                else if (selected == NetaTab.Home) HomeScreen()
                else Text(selected.label, style = MaterialTheme.typography.headlineMedium)
            }

            if (!developerOpen) {
                MiniPlayer(
                    backdrop,
                    onOpen = { showPlayer = true },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, bottom = 90.dp)
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { barShape },
                        effects = {
                            vibrancy()
                            blur(4.dp.toPx())
                            lens(16.dp.toPx(), 32.dp.toPx())
                        },
                        onDrawSurface = { drawRect(colors.surface.copy(alpha = 0.4f)) }
                    )
                    .padding(6.dp)
            ) {
                NetaTab.entries.forEach { tab ->
                    val active = selected == tab
                    val tint = if (active) colors.onSurface else colors.onSurfaceVariant
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(30.dp))
                            .background(if (active) colors.onSurface.copy(alpha = 0.12f) else Color.Transparent)
                            .selectable(selected = active, role = Role.Tab) { selected = tab }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(painterResource(tab.icon), contentDescription = null, tint = tint)
                        Text(tab.label, color = tint, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (showPlayer && NetaPlayer.current != null) {
                NowPlayingScreen(onClose = { showPlayer = false })
            }
        }
    }
}
