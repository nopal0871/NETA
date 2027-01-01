package com.neta.player.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Menjalankan perintah dari chat NETA. Dipanggil dari thread utama.
object Commander {
    private val moods = setOf("santai", "nyantai", "chill", "galau", "sedih", "semangat", "senang", "happy", "tidur", "fokus", "belajar", "kerja", "pagi", "malam", "hujan", "romantis", "party", "olahraga")
    private val liked = setOf("favorit", "favorite", "like", "disukai", "kesukaan")
    private val played = setOf("terbaru", "terakhir", "riwayat", "history")
    private val saved = setOf("download", "downloads", "unduhan", "offline")

    private const val HELP = "Contoh perintah:\n\u2022 putar komang\n\u2022 susun 10 lagu santai\n\u2022 antrekan lagu favorit\n\u2022 buat playlist galau isi 15 lagu\n\u2022 skip, jeda, lanjut, acak, ulang"

    private class Pick(val tracks: List<Track>, val broad: Boolean, val note: String = "")

    private fun online(context: Context): Boolean = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (_: Exception) {
        true
    }

    private suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        runCatching { searchSongs(query) }.getOrDefault(emptyList()).filter { !Dislikes.has(it.videoId) }
    }

    private suspend fun pick(context: Context, subject: String, want: Int): Pick {
        val online = online(context)
        fun usable(list: List<Track>) = list
            .filter { !Dislikes.has(it.videoId) && (online || Downloads.isDownloaded(it.videoId)) }
            .distinctBy { it.videoId }
        val all = usable(
            LibraryStore.favorites + LibraryStore.history + LibraryStore.playlists.flatMap { it.tracks } + Downloads.tracks
        )
        if (subject.isEmpty()) return Pick(all.shuffled(), true)

        val words = CommandParser.words(subject)
        val name = CommandParser.words(subject.removePrefix("playlist "))
        val playlist = LibraryStore.playlists.firstOrNull { CommandParser.words(it.name) == name }
        if (playlist != null) return Pick(usable(playlist.tracks), true)
        if (subject.startsWith("playlist ")) {
            return Pick(emptyList(), true, "Playlist \"${subject.removePrefix("playlist ")}\" tidak ada.")
        }
        if (words.any { it in liked }) return Pick(usable(LibraryStore.favorites).shuffled(), true)
        if (words.any { it in played }) return Pick(usable(LibraryStore.history), true)
        if (words.any { it in saved }) return Pick(usable(Downloads.tracks).shuffled(), true)

        val local = all.filter { CommandParser.matches(subject, "${it.title} ${it.artist}") }
        if (words.any { it in moods }) {
            if (online) {
                val found = search("lagu $subject")
                if (found.isNotEmpty()) return Pick(found, true)
            }
            return if (local.isNotEmpty()) Pick(local.shuffled(), true)
            else Pick(all.shuffled(), true, "Gak bisa nebak suasana tanpa internet, jadi dipilih acak.")
        }
        if (local.isNotEmpty()) {
            val byArtist = local.all { CommandParser.matches(subject, it.artist) }
            if (!byArtist) return Pick(local, false)
            val more = if (online && local.size < want) {
                search(subject).filter { CommandParser.matches(subject, it.artist) }
            } else emptyList()
            return Pick((local.shuffled() + more).distinctBy { it.videoId }, true)
        }
        if (!online) return Pick(emptyList(), false, "\"$subject\" belum ada di download, dan lagi offline.")
        val found = search(subject)
        val artist = found.filter { CommandParser.matches(subject, it.artist) }
        return if (found.isNotEmpty() && CommandParser.matches(subject, found[0].artist)) Pick(artist, true)
        else Pick(found.take(1), false)
    }

    // play() pada lagu yang sama berarti jeda/lanjut, jadi lagu yang sedang diputar dilewati.
    private fun start(context: Context, tracks: List<Track>) {
        val first = tracks.first()
        if (first.videoId != NetaPlayer.current?.videoId) {
            if (tracks.size == 1) NetaPlayer.select(context, first) else NetaPlayer.playAll(context, tracks)
        } else if (tracks.size > 1) {
            NetaPlayer.playAll(context, tracks.drop(1))
        } else if (!NetaPlayer.isPlaying) {
            NetaPlayer.play(context, first)
        }
    }

    private fun list(tracks: List<Track>) =
        tracks.take(3).joinToString("\n") { "\u2022 ${it.title} - ${it.artist}" } +
            if (tracks.size > 3) "\n+${tracks.size - 3} lagu lainnya" else ""

    suspend fun run(context: Context, text: String): String {
        Downloads.init(context)
        val command = CommandParser.parse(text)
        val subject = command.subject
        val nothing = "Belum ada lagu yang diputar."
        return when (command.action) {
            CommandParser.Action.PLAY -> {
                val p = pick(context, subject, 10)
                val tracks = p.tracks.take(command.count ?: 50)
                if (tracks.isEmpty()) p.note.ifEmpty { "Gak ketemu lagunya." }
                else {
                    start(context, tracks)
                    listOf(p.note, "Memutar:\n" + list(tracks)).filter { it.isNotEmpty() }.joinToString("\n")
                }
            }
            CommandParser.Action.QUEUE, CommandParser.Action.PLAY_NEXT -> {
                val next = command.action == CommandParser.Action.PLAY_NEXT
                val p = pick(context, subject, command.count ?: 10)
                val amount = command.count ?: if (p.broad && !next) 10 else 1
                val current = NetaPlayer.current?.videoId
                val tracks = p.tracks.filter { it.videoId != current }.take(amount)
                if (tracks.isEmpty()) p.note.ifEmpty { "Gak ketemu lagunya." }
                else {
                    if (current == null) start(context, tracks)
                    else if (next) tracks.asReversed().forEach { NetaPlayer.enqueue(it, true) }
                    else tracks.forEach { NetaPlayer.enqueue(it, false) }
                    val title = if (next) "Diputar setelah ini:" else "Masuk antrean (${tracks.size}):"
                    listOf(p.note, "$title\n" + list(tracks)).filter { it.isNotEmpty() }.joinToString("\n")
                }
            }
            CommandParser.Action.PLAYLIST -> {
                val amount = command.count ?: 15
                val p = pick(context, subject, amount)
                var tracks = p.tracks
                if (tracks.size < amount && subject.isNotEmpty() && online(context)) {
                    tracks = (tracks + search("lagu $subject")).distinctBy { it.videoId }
                }
                tracks = tracks.take(amount)
                if (tracks.isEmpty()) p.note.ifEmpty { "Belum ada lagu buat diisi." }
                else {
                    val name = subject.removePrefix("playlist ").ifEmpty { "Mix NETA" }.replaceFirstChar { it.uppercase() }
                    LibraryStore.addBook(name, tracks)
                    listOf(p.note, "Playlist \"$name\" dibuat, ${tracks.size} lagu:\n" + list(tracks))
                        .filter { it.isNotEmpty() }.joinToString("\n")
                }
            }
            CommandParser.Action.SKIP -> if (NetaPlayer.current == null) nothing else {
                NetaPlayer.next()
                "Lanjut ke lagu berikutnya."
            }
            CommandParser.Action.PREVIOUS -> if (NetaPlayer.current == null) nothing else {
                NetaPlayer.previous()
                "Balik ke lagu sebelumnya."
            }
            CommandParser.Action.PAUSE -> {
                if (NetaPlayer.isPlaying) NetaPlayer.toggle()
                "Dijeda."
            }
            CommandParser.Action.RESUME -> {
                val current = NetaPlayer.current
                if (current == null) nothing else {
                    if (!NetaPlayer.isPlaying) NetaPlayer.play(context, current)
                    "Lanjut: ${current.title}"
                }
            }
            CommandParser.Action.SHUFFLE -> {
                NetaPlayer.toggleShuffle()
                if (NetaPlayer.shuffle) "Acak: nyala." else "Acak: mati."
            }
            CommandParser.Action.REPEAT -> {
                NetaPlayer.cycleRepeat()
                when (NetaPlayer.repeatMode) { 1 -> "Ulang: semua."; 2 -> "Ulang: satu lagu."; else -> "Ulang: mati." }
            }
            CommandParser.Action.HELP -> HELP
            CommandParser.Action.UNKNOWN -> "Belum paham.\n$HELP"
        }
    }
}
