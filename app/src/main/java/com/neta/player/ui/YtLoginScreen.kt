package com.neta.player.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.neta.player.data.YtAuth

private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"

// Masuk lewat halaman resmi Google. NETA hanya mengambil cookie sesi, password tidak pernah disentuh.
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YtLoginScreen(onClose: () -> Unit) {
    val close by rememberUpdatedState(onClose)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "Cancel",
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { close() }.padding(end = 20.dp)
            )
            Text("Sign in to YouTube Music", color = MaterialTheme.colorScheme.onBackground)
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = YtAuth.UA
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (url != null && url.startsWith(YtAuth.ORIGIN)) {
                                cm.flush()
                                val ck = cm.getCookie(YtAuth.ORIGIN)
                                if (YtAuth.looksSignedIn(ck)) {
                                    YtAuth.save(ck!!)
                                    close()
                                }
                            }
                        }
                    }
                    loadUrl(LOGIN_URL)
                }
            },
            onRelease = { it.destroy() }
        )
    }
}
