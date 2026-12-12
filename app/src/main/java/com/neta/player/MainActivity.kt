package com.neta.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.neta.player.data.LibraryStore
import com.neta.player.ui.NetaApp
import com.neta.player.ui.theme.NetaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        LibraryStore.init(this)
        com.neta.player.data.UiPrefs.init(this)
        com.neta.player.playback.NetaPlayer.restore(this)
        setContent {
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val dark = when (com.neta.player.data.UiPrefs.theme) {
                1 -> false
                2 -> true
                else -> systemDark
            }
            // Ikon bar status/navigasi mengikuti tema yang dipilih, bukan tema sistem.
            androidx.compose.runtime.DisposableEffect(dark) {
                this@MainActivity.enableEdgeToEdge(
                    statusBarStyle = androidx.activity.SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT
                    ) { _ -> dark },
                    navigationBarStyle = androidx.activity.SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT
                    ) { _ -> dark }
                )
                onDispose { }
            }
            NetaTheme(darkTheme = dark) {
                NetaApp()
            }
        }
    }
}
