package com.neta.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            NetaTheme {
                NetaApp()
            }
        }
    }
}

private val NetaColors = darkColorScheme(
    primary = Color(0xFFD0BCFF),
    background = Color(0xFF101014),
    surface = Color(0xFF19191F),
    onBackground = Color(0xFFF4F0FA),
    onSurface = Color(0xFFF4F0FA)
)

@Composable
private fun NetaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NetaColors,
        content = content
    )
}

@Composable
private fun NetaApp() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "NETA",
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 5.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Text(
                    text = "Your space, your sound.",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(
                        alpha = 0.58f
                    )
                )

                Text(
                    text = "A new listening experience is taking shape.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(
                        alpha = 0.38f
                    )
                )
            }
        }
    }
}
