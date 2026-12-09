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
        setContent {
            NetaTheme {
                NetaApp()
            }
        }
    }
}
