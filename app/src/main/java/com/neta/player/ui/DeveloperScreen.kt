package com.neta.player.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.neta.player.R
import com.neta.player.ui.components.NetaGlassSurface

private val socialLinks = listOf(
    "Instagram" to "https://www.instagram.com/nopda1_",
    "TikTok" to "https://www.tiktok.com/@colaaselole"
)

@Composable
fun DeveloperScreen(onBack: () -> Unit) {
    val uri = LocalUriHandler.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TextButton(onClick = onBack) { Text("‹  Back") }
        NetaGlassSurface(Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(R.drawable.dev_hero),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(360.dp)
            )
        }
        NetaGlassSurface(Modifier.fillMaxWidth(), raised = true) {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.dev_avatar),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(64.dp).clip(CircleShape)
                )
                Column {
                    Text("COLA", style = MaterialTheme.typography.headlineSmall)
                    Text("Developer of NETA", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(0.dp))
        socialLinks.forEach { (label, url) ->
            NetaGlassSurface(Modifier.fillMaxWidth()) {
                Text(label, Modifier.fillMaxWidth().clickable { uri.openUri(url) }.padding(18.dp))
            }
        }
    }
}
