package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

object LibraryStore {
    var favorites by mutableStateOf(emptyList<Track>())
        private set
    var history by mutableStateOf(emptyList<Track>())
        private set

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("library", Context.MODE_PRIVATE)
        prefs = store
        favorites = read(store, "favorites")
        history = read(store, "history")
    }

    fun isFavorite(videoId: String) = favorites.any { it.videoId == videoId }

    fun toggleFavorite(track: Track) {
        favorites = if (isFavorite(track.videoId)) {
            favorites.filter { it.videoId != track.videoId }
        } else {
            listOf(track) + favorites
        }
        write("favorites", favorites)
    }

    fun addHistory(track: Track) {
        if (history.firstOrNull()?.videoId == track.videoId) return
        history = (listOf(track) + history.filter { it.videoId != track.videoId }).take(100)
        write("history", history)
    }

    private fun write(key: String, tracks: List<Track>) {
        val array = JSONArray()
        tracks.forEach {
            array.put(
                JSONObject()
                    .put("videoId", it.videoId)
                    .put("title", it.title)
                    .put("artist", it.artist)
                    .put("duration", it.duration)
                    .put("thumbnailUrl", it.thumbnailUrl)
                    .put("isVideo", it.isVideo)
            )
        }
        prefs?.edit()?.putString(key, array.toString())?.apply()
    }

    private fun read(store: SharedPreferences, key: String): List<Track> = runCatching {
        val array = JSONArray(store.getString(key, "[]"))
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            Track(
                videoId = item.getString("videoId"),
                title = item.getString("title"),
                artist = item.optString("artist"),
                duration = item.optString("duration"),
                thumbnailUrl = item.optString("thumbnailUrl").ifBlank { null },
                isVideo = item.optBoolean("isVideo")
            )
        }
    }.getOrDefault(emptyList())
}
