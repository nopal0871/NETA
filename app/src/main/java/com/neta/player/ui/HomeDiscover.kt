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
    private var personal = false
    private val topicTitles by lazy { topics.map { it.first }.toSet() }

    suspend fun load() {
        if (running) return
        val login = com.neta.player.data.YtAuth.loggedIn
        if (login && !personal) {
            val mine = withContext(Dispatchers.IO) {
                runCatching { com.neta.player.data.YtAccount.homeShelves() }.getOrDefault(emptyList())
            }
            if (mine.isNotEmpty()) {
                personal = true
                shelves = mine.filter { it.first !in topicTitles }.distinctBy { it.first } +
                    shelves.filter { it.first in topicTitles }
            }
        } else if (!login && personal) {
            personal = false
            shelves = shelves.filter { it.first in topicTitles }
        }
        if (shelves.count { it.first in topicTitles } == topics.size) return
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
