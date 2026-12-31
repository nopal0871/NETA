package com.neta.player.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.neta.player.data.AppUpdate

@Composable
fun UpdateDialog() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        AppUpdate.init(context)
        AppUpdate.check(context, false)
    }
    val release = AppUpdate.found ?: return
    AlertDialog(
        onDismissRequest = { AppUpdate.found = null },
        title = { Text("Update available") },
        text = { Text("NETA build ${release.build} is ready. Download it, then open the file to install.") },
        confirmButton = {
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.url))) }
                AppUpdate.found = null
            }) { Text("Download") }
        },
        dismissButton = { TextButton(onClick = { AppUpdate.found = null }) { Text("Later") } }
    )
}
