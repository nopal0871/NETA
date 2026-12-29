package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// Sinkron like dua arah NETA <-> YouTube Music. Antrean aksi tersimpan; snapshot membedakan
// "baru ditambah di sana" dari "sudah kuhapus di sini".
object YtSync {
    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    @Volatile private var busy = false
    @Volatile private var dirty = false
    @Volatile private var pullWanted = false
    @Volatile private var plWanted = false

    var enabled by mutableStateOf(true)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("ytsync", Context.MODE_PRIVATE)
        prefs = p
        enabled = p.getBoolean("on", true)
        scope.launch {
            delay(4000)
            while (true) {
                kick()
                delay(5 * 60_000L)
            }
        }
    }

    fun turn(on: Boolean) {
        enabled = on
        prefs?.edit()?.putBoolean("on", on)?.apply()
        if (on) kick()
    }

    // Keluar akun: lupakan snapshot dan antrean supaya akun lain mulai bersih.
    fun reset() {
        synchronized(lock) { prefs?.edit()?.remove("likesSnap")?.remove("q")?.remove("plLinks")?.remove("plDead")?.apply() }
    }

    private fun active() = prefs != null && enabled && YtAuth.loggedIn

    private fun readQueue(): JSONArray =
        runCatching { JSONArray(prefs?.getString("q", "[]")) }.getOrDefault(JSONArray())

    private fun writeQueue(a: JSONArray) {
        prefs?.edit()?.putString("q", a.toString())?.apply()
    }

    private fun queueSize() = synchronized(lock) { readQueue().length() }

    fun playlistsChanged() {
        if (!active()) return
        plWanted = true
        kick(pull = false)
    }

    fun playlistDeleted(localId: String) {
        val p = prefs ?: return
        YtPlaylistSync.deleted(p, localId)
        playlistsChanged()
    }

    fun like(videoId: String, on: Boolean) {
        if (!active()) return
        enqueue(videoId, on)
        kick(pull = false)
    }

    private fun enqueue(videoId: String, on: Boolean) = synchronized(lock) {
        val old = readQueue()
        val next = JSONArray()
        for (i in 0 until old.length()) {
            val o = old.getJSONObject(i)
            if (o.optString("v") != videoId) next.put(o)
        }
        next.put(JSONObject().put("v", videoId).put("l", on).put("n", 0))
        writeQueue(next)
    }

    fun kick(pull: Boolean = true) {
        if (!active()) return
        if (pull) {
            pullWanted = true
            plWanted = true
        }
        dirty = true
        if (busy) return
        busy = true
        scope.launch {
            try {
                runCatching { run() }
            } finally {
                busy = false
            }
        }
    }

    private fun run() {
        do {
            dirty = false
            flush()
            if (pullWanted && queueSize() == 0) {
                pullWanted = false
                pull()
            }
            if (plWanted) {
                plWanted = false
                prefs?.let { YtPlaylistSync.run(it) }
            }
        } while (dirty)
    }

    private fun flush() {
        while (true) {
            val op = synchronized(lock) { readQueue().optJSONObject(0) } ?: return
            val v = op.getString("v")
            val l = op.getBoolean("l")
            val ok = YtAccount.rate(v, l)
            val rejected = !ok && (YtAccount.lastCode == 400 || YtAccount.lastCode == 404)
            synchronized(lock) {
                val q = readQueue()
                val next = JSONArray()
                for (i in 0 until q.length()) {
                    val o = q.getJSONObject(i)
                    if (i == 0 && o.optString("v") == v && o.optBoolean("l") == l) {
                        if (!ok) {
                            o.put("n", o.optInt("n") + if (rejected) 1 else 0)
                            if (o.optInt("n") < 5) next.put(o)
                        }
                    } else next.put(o)
                }
                writeQueue(next)
            }
            if (!ok) return
        }
    }

    private fun pull() {
        val p = prefs ?: return
        val (remote, complete) = YtAccount.likedAll()
        if (remote.isEmpty() && !complete) return
        val rIds = remote.map { it.videoId }.toSet()
        val local = LibraryStore.favorites
        val lIds = local.map { it.videoId }.toSet()
        val snap = p.getStringSet("likesSnap", null)
        if (snap == null) {
            // Sinkron pertama: gabungan, tidak ada yang dihapus.
            LibraryStore.mergeFavorites(remote.filter { it.videoId !in lIds }, emptySet())
            for (t in local) if (t.videoId !in rIds) enqueue(t.videoId, true)
            flush()
            if (queueSize() == 0) p.edit().putStringSet("likesSnap", HashSet(rIds + lIds)).apply()
            return
        }
        val added = rIds - snap
        var gone: Set<String> = if (complete && remote.isNotEmpty()) snap - rIds else emptySet()
        if (gone.size > maxOf(5, local.size / 2)) gone = emptySet()
        LibraryStore.mergeFavorites(remote.filter { it.videoId in added && it.videoId !in lIds }, gone)
        p.edit().putStringSet("likesSnap", HashSet(snap + rIds - gone)).apply()
    }
}
