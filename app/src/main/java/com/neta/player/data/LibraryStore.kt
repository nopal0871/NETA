package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class Playlist(val id: String, val name: String, val tracks: List<Track>)

object LibraryStore {
    var favorites by mutableStateOf(emptyList<Track>())
        private set
    var history by mutableStateOf(emptyList<Track>())
        private set
    var playlists by mutableStateOf(emptyList<Playlist>())
        private set

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        PlayStats.init(context)
        val store = context.applicationContext.getSharedPreferences("library", Context.MODE_PRIVATE)
        prefs = store
        favorites = read(store, "favorites")
        history = read(store, "history")
        playlists = readPlaylists(store)
    }

    fun isFavorite(videoId: String) = favorites.any { it.videoId == videoId }

    fun toggleFavorite(track: Track) {
        favorites = if (isFavorite(track.videoId)) {
            favorites.filter { it.videoId != track.videoId }
        } else {
            listOf(track) + favorites
        }
        write("favorites", favorites)
        YtSync.like(track.videoId, isFavorite(track.videoId))
    }

    // Dipakai sinkron YouTube Music: tambah/hapus favorit dari akun tanpa memicu sinkron balik.
    fun mergeFavorites(add: List<Track>, removeIds: Set<String>) {
        val keep = favorites.filter { it.videoId !in removeIds }
        val extra = add.filter { a -> keep.none { it.videoId == a.videoId } }
        if (extra.isEmpty() && keep.size == favorites.size) return
        favorites = keep + extra
        write("favorites", favorites)
    }

    // Dipakai sinkron akun; tidak memicu sinkron balik.
    fun syncImport(id: String, name: String, tracks: List<Track>) {
        if (playlists.any { it.id == id }) return
        playlists = playlists + Playlist(id, name, tracks)
        writePlaylists()
    }

    fun syncApply(id: String, add: List<Track>, removeIds: Set<String>) {
        if (add.isEmpty() && removeIds.isEmpty()) return
        playlists = playlists.map { pl ->
            if (pl.id != id) pl else {
                val keep = pl.tracks.filter { it.videoId !in removeIds }
                pl.copy(tracks = keep + add.filter { a -> keep.none { it.videoId == a.videoId } })
            }
        }
        writePlaylists()
    }

    fun syncDrop(id: String) {
        playlists = playlists.filter { it.id != id }
        writePlaylists()
    }

    fun addHistory(track: Track) {
        PlayStats.started(track)
        if (history.firstOrNull()?.videoId == track.videoId) return
        history = (listOf(track) + history.filter { it.videoId != track.videoId }).take(100)
        write("history", history)
    }

    fun createPlaylist(name: String, first: Track? = null): String {
        val id = System.currentTimeMillis().toString()
        playlists = playlists + Playlist(id, name.trim().ifEmpty { "Playlist" }, listOfNotNull(first))
        writePlaylists()
        YtSync.playlistsChanged()
        return id
    }

    fun addBook(name: String, tracks: List<Track>) {
        playlists = playlists + Playlist(System.currentTimeMillis().toString(), name, tracks)
        writePlaylists()
        YtSync.playlistsChanged()
    }

    fun addToPlaylist(id: String, track: Track): Boolean {
        var added = false
        playlists = playlists.map {
            if (it.id == id && it.tracks.none { t -> t.videoId == track.videoId }) {
                added = true
                it.copy(tracks = it.tracks + track)
            } else it
        }
        writePlaylists()
        YtSync.playlistsChanged()
        return added
    }

    fun removeFromPlaylist(id: String, videoId: String) {
        playlists = playlists.map {
            if (it.id == id) it.copy(tracks = it.tracks.filter { t -> t.videoId != videoId }) else it
        }
        writePlaylists()
        YtSync.playlistsChanged()
    }

    fun renamePlaylist(id: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        playlists = playlists.map { if (it.id == id) it.copy(name = clean) else it }
        writePlaylists()
    }

    fun deletePlaylist(id: String) {
        playlists = playlists.filter { it.id != id }
        writePlaylists()
        YtSync.playlistDeleted(id)
    }

    private fun toJson(track: Track) = JSONObject()
        .put("videoId", track.videoId)
        .put("title", track.title)
        .put("artist", track.artist)
        .put("duration", track.duration)
        .put("thumbnailUrl", track.thumbnailUrl)
        .put("isVideo", track.isVideo)

    private fun fromJson(item: JSONObject) = Track(
        videoId = item.getString("videoId"),
        title = item.getString("title"),
        artist = item.optString("artist"),
        duration = item.optString("duration"),
        thumbnailUrl = item.optString("thumbnailUrl").ifBlank { null },
        isVideo = item.optBoolean("isVideo")
    )

    private fun array(tracks: List<Track>) = JSONArray().also { a -> tracks.forEach { a.put(toJson(it)) } }

    private fun write(key: String, tracks: List<Track>) {
        prefs?.edit()?.putString(key, array(tracks).toString())?.apply()
    }

    private fun writePlaylists() {
        val all = JSONArray()
        playlists.forEach {
            all.put(JSONObject().put("id", it.id).put("name", it.name).put("tracks", array(it.tracks)))
        }
        prefs?.edit()?.putString("playlists", all.toString())?.apply()
    }

    private fun read(store: SharedPreferences, key: String): List<Track> = runCatching {
        val array = JSONArray(store.getString(key, "[]"))
        (0 until array.length()).map { fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun readPlaylists(store: SharedPreferences): List<Playlist> = runCatching {
        val all = JSONArray(store.getString("playlists", "[]"))
        (0 until all.length()).map { i ->
            val item = all.getJSONObject(i)
            val tracks = item.getJSONArray("tracks")
            Playlist(
                id = item.getString("id"),
                name = item.getString("name"),
                tracks = (0 until tracks.length()).map { fromJson(tracks.getJSONObject(it)) }
            )
        }
    }.getOrDefault(emptyList())
}
