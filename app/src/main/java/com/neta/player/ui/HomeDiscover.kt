package com.neta.player.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.neta.player.data.Track
import com.neta.player.data.searchSongs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object Discover {
    private val topics = listOf(
        "Top hits Indonesia" to "lagu indonesia terpopuler",
        "Global pop" to "pop hits",
        "Chill vibes" to "chill songs",
        "Workout" to "workout music",
        "Focus" to "lofi focus music",
        "Throwback" to "throwback hits 2000s"
    )

    var shelves by mutableStateOf(emptyList<Pair<String, List<Track>>>())
        private set

    private var running = false

    suspend fun load() {
        if (running || shelves.size == topics.size) return
        running = true
        try {
            for ((title, query) in topics) {
                if (shelves.any { it.first == title }) continue
                val found = withContext(Dispatchers.IO) {
                    runCatching { searchSongs(query, false) }.getOrDefault(emptyList())
                }
                if (found.isNotEmpty()) shelves = shelves + (title to found.take(15))
            }
        } finally {
            running = false
        }
    }
}
