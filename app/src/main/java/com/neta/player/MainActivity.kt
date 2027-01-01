package com.neta.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.neta.player.data.LibraryStore
import com.neta.player.ui.NetaApp
import com.neta.player.ui.theme.NetaTheme

class MainActivity : ComponentActivity() {
    // Link YouTube / YouTube Music yang diketuk atau dibagikan ke NETA.
    private fun handleLink(intent: android.content.Intent?) {
        if (intent == null || intent.getBooleanExtra("neta_handled", false)) return
        val text = when (intent.action) {
            android.content.Intent.ACTION_VIEW -> intent.dataString
            android.content.Intent.ACTION_SEND -> intent.getStringExtra(android.content.Intent.EXTRA_TEXT)
            else -> null
        } ?: return
        intent.putExtra("neta_handled", true)
        com.neta.player.data.LinkOpen.open(applicationContext, text)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLink(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleLink(intent)
        LibraryStore.init(this)
        com.neta.player.data.LyricCard.init(this)
        com.neta.player.data.YtAuth.init(this)
        com.neta.player.data.YtSync.init(this)
        com.neta.player.data.UiPrefs.init(this)
        com.neta.player.data.AiFilter.init(this)
        com.neta.player.playback.NetaPlayer.restore(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        com.neta.player.data.FontStore.init(this)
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
            NetaTheme(
                darkTheme = dark,
                brutal = com.neta.player.data.UiPrefs.style == 1,
                fontFamily = com.neta.player.data.FontStore.family
            ) {
                NetaApp()
                com.neta.player.ui.UpdateDialog()
            }
        }
    }
}
