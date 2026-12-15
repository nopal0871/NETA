package com.neta.player.ui

import com.neta.player.ui.theme.brutal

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
import androidx.compose.foundation.clickable
import androidx.compose.runtime.remember
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
private fun GlassCircle(
    backdrop: com.kyant.backdrop.Backdrop,
    icon: Int,
    description: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val blurDp = com.neta.player.data.UiPrefs.navBlur
    val dim = if (com.neta.player.ui.theme.LocalBrutal.current) 1f else com.neta.player.data.UiPrefs.navDim
    Box(
        modifier = Modifier
            .size(56.dp)
            .brutal(androidx.compose.foundation.shape.CircleShape)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { androidx.compose.foundation.shape.CircleShape },
                effects = {
                    if (blurDp > 0f) {
                        vibrancy()
                        blur(blurDp.dp.toPx())
                    }
                    lens(16.dp.toPx(), 32.dp.toPx())
                },
                onDrawSurface = {
                    drawRect(colors.surface.copy(alpha = dim))
                }
            )
            .clip(androidx.compose.foundation.shape.CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(icon), contentDescription = description, tint = colors.onSurface)
    }
}

@Composable
fun NetaApp() {
    var selected by rememberSaveable { mutableStateOf(NetaTab.Home) }
    BackHandler(enabled = selected != NetaTab.Home) { selected = NetaTab.Home }
    var showPlayer by rememberSaveable { mutableStateOf(false) }

    val colors = MaterialTheme.colorScheme
    val backdrop = rememberLayerBackdrop()
    val barShape = RoundedCornerShape(36.dp)
    val navBlur = com.neta.player.data.UiPrefs.navBlur
    val navDim = if (com.neta.player.ui.theme.LocalBrutal.current) 1f else com.neta.player.data.UiPrefs.navDim

    // Gulir ke bawah: bar mengecil. Gulir ke atas: kembali normal.
    val compact = remember { mutableStateOf(false) }
    val scrollWatcher = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                if (available.y < -12f) compact.value = true
                else if (available.y > 12f) compact.value = false
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    val enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(350)) +
        androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(350)) { it / 2 }
    val exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250)) +
        androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(250)) { it / 2 }

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Box(Modifier.trackTouchProbe()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollWatcher)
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

            // ----- Tampilan normal: mini player di atas, navbar di bawah -----
            androidx.compose.animation.AnimatedVisibility(
                visible = !compact.value && !developerOpen,
                enter = enter, exit = exit,
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                MiniPlayer(
                    backdrop,
                    onOpen = { showPlayer = true },
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, bottom = 90.dp)
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = !compact.value,
                enter = enter, exit = exit,
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Row(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .fillMaxWidth()
                        .brutal(barShape)
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { barShape },
                            effects = {
                                if (navBlur > 0f) {
                                    vibrancy()
                                    blur(navBlur.dp.toPx())
                                }
                                lens(16.dp.toPx(), 32.dp.toPx())
                            },
                            onDrawSurface = {
                                drawRect(colors.surface.copy(alpha = navDim))
                            }
                        )
                        .padding(6.dp)
                ) {
                    NetaTab.entries.forEach { tab ->
                        val active = selected == tab
                        val brutal = com.neta.player.ui.theme.LocalBrutal.current
                        val tint = if (active) (if (brutal) colors.onPrimary else colors.onSurface) else colors.onSurfaceVariant
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(30.dp))
                                .background(if (active) (if (brutal) colors.primary else colors.onSurface.copy(alpha = 0.12f)) else Color.Transparent)
                                .selectable(selected = active, role = Role.Tab) { selected = tab }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(painterResource(tab.icon), contentDescription = null, tint = tint)
                            Text(tab.label, color = tint, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // ----- Tampilan ringkas: [tab aktif] | mini player | [Search atau Home] -----
            androidx.compose.animation.AnimatedVisibility(
                visible = compact.value,
                enter = enter, exit = exit,
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                // Kanan selalu Search; bila Search sedang aktif, kanan jadi Home.
                val other = if (selected == NetaTab.Search) NetaTab.Home else NetaTab.Search
                Row(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassCircle(backdrop, selected.icon, selected.label) {
                        compact.value = false
                    }
                    if (!developerOpen) {
                        MiniPlayer(
                            backdrop,
                            onOpen = { showPlayer = true },
                            modifier = Modifier.weight(1f),
                            compact = true
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    GlassCircle(backdrop, other.icon, other.label) {
                        selected = other
                    }
                }
            }

            if (showPlayer && NetaPlayer.current != null) {
                NowPlayingScreen(onClose = { showPlayer = false })
            }
            TrackMenuHost()
        TrackMenu.addState.value?.let { picked ->
            AddToPlaylistDialog(picked) { TrackMenu.addState.value = null }
        }
        }
    }
}
