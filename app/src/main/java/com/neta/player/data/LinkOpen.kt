package com.neta.player.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.neta.player.playback.NetaPlayer
import kotlin.concurrent.thread

// Membuka link YouTube / YouTube Music (diketuk atau dibagikan) langsung di NETA.
object LinkOpen {
    private val idRe = Regex("^[A-Za-z0-9_-]{11}$")

    // Cari videoId dari teks yang berisi link. null bila tidak ada yang dikenali.
    fun videoIdFrom(text: String): String? {
        val urls = Regex("https?://[^\\s]+").findAll(text).map { it.value }.toList()
        for (raw in urls) {
            val uri = runCatching { android.net.Uri.parse(raw.trimEnd('.', ',', ')', ']')) }.getOrNull() ?: continue
            val host = (uri.host ?: "").lowercase().removePrefix("www.").removePrefix("m.")
            val segs = uri.pathSegments
            val id = when {
                host == "youtu.be" -> segs.firstOrNull()
                host == "youtube.com" || host == "music.youtube.com" -> when (segs.firstOrNull()) {
                    "watch" -> uri.getQueryParameter("v")
                    "shorts", "embed", "live" -> segs.getOrNull(1)
                    else -> null
                }
                else -> null
            }
            if (id != null && idRe.matches(id)) return id
        }
        return null
    }

    private fun toast(app: Context, message: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(app, message, Toast.LENGTH_SHORT).show() }
    }

    fun open(context: Context, text: String) {
        val app = context.applicationContext
        val videoId = videoIdFrom(text)
        if (videoId == null) {
            toast(app, "NETA can't open this link yet. Only single songs and videos are supported.")
            return
        }
        toast(app, "Opening song\u2026")
        thread {
            val list = runCatching { radioFor(videoId) }.getOrDefault(emptyList())
            val seed = list.firstOrNull { it.videoId == videoId } ?: list.firstOrNull()
                ?: Track(
                    videoId = videoId,
                    title = "YouTube link",
                    artist = "",
                    duration = "",
                    thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                )
            Handler(Looper.getMainLooper()).post { NetaPlayer.play(app, seed) }
        }
    }
}
