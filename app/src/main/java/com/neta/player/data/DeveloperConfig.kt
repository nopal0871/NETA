package com.neta.player.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

private const val CONFIG_URL =
    "https://raw.githubusercontent.com/nopal0871/neta-public-config/main/developer.json"

data class DeveloperConfig(
    val name: String = "COLA",
    val role: String = "Developer of NETA",
    val bio: String = "",
    val avatarUrl: String? = null,
    val posterUrl: String? = null,
    val videoUrl: String? =
        "https://videotourl.com/videos/1796715008215-024c332b-b700-4068-bc75-043df3837fa9.mp4",
    val muted: Boolean = true,
    val loop: Boolean = true,
    val links: List<Pair<String, String>> = listOf(
        "Instagram" to "https://www.instagram.com/nopda1_",
        "TikTok" to "https://www.tiktok.com/@colaaselole"
    )
)

private fun https(value: String) = value.takeIf { it.startsWith("https://") }

private fun parse(text: String): DeveloperConfig {
    val root = JSONObject(text)
    require(root.getInt("schema_version") == 1)
    val dev = root.getJSONObject("developer")
    val hero = dev.optJSONObject("hero_media")
    val array = dev.optJSONArray("social_links")

    val links = (0 until (array?.length() ?: 0)).mapNotNull { i ->
        val item = array?.optJSONObject(i) ?: return@mapNotNull null
        val url = https(item.optString("url")) ?: return@mapNotNull null
        item.optString("label").ifBlank { item.optString("platform") } to url.substringBefore("?")
    }
    val support = https(dev.optString("support_url"))

    return DeveloperConfig(
        name = dev.getString("display_name").also { require(it.isNotBlank()) },
        role = dev.optString("role"),
        bio = dev.optString("bio"),
        avatarUrl = https(dev.optString("avatar_url")),
        posterUrl = https(hero?.optString("poster_url").orEmpty()),
        videoUrl = if (hero?.optString("type") == "video") https(hero.optString("url")) else null,
        muted = hero?.optBoolean("muted", true) ?: true,
        loop = hero?.optBoolean("loop", true) ?: true,
        links = if (support == null) links else links + ("Support" to support)
    )
}

private fun download(url: String, limit: Int): ByteArray {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 8000
    connection.readTimeout = 8000
    try {
        require(connection.responseCode == 200)
        return connection.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                require(out.size() <= limit)
            }
            out.toByteArray()
        }
    } finally {
        connection.disconnect()
    }
}

private fun prefs(context: Context) =
    context.getSharedPreferences("developer_config", Context.MODE_PRIVATE)

fun cachedConfig(context: Context): DeveloperConfig =
    prefs(context).getString("json", null)
        ?.let { runCatching { parse(it) }.getOrNull() }
        ?: DeveloperConfig()

fun fetchConfig(context: Context): DeveloperConfig? = runCatching {
    val text = download(CONFIG_URL, 64 * 1024).decodeToString()
    parse(text).also { prefs(context).edit().putString("json", text).apply() }
}.getOrNull()

private fun imageFile(context: Context, url: String) =
    File(context.filesDir, "dev_image_" + url.hashCode())

fun cachedImage(context: Context, url: String): Bitmap? =
    BitmapFactory.decodeFile(imageFile(context, url).path)

fun fetchImage(context: Context, url: String): Bitmap? = runCatching {
    val bytes = download(url, 5 * 1024 * 1024)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        ?.also { imageFile(context, url).writeBytes(bytes) }
}.getOrNull()
