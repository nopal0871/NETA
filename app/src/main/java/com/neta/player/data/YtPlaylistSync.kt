package com.neta.player.data

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

// Sinkron playlist dua arah. Per playlist disimpan: r = id di akun, s = lagu yang sudah
// terlihat di kedua sisi, w = lagu terkirim yang belum terlihat di akun.
object YtPlaylistSync {
    private val lock = Any()
    private const val WAIT_DELETE = 10 * 60_000L

    private fun obj(p: SharedPreferences, key: String): JSONObject =
        runCatching { JSONObject(p.getString(key, "{}") ?: "{}") }.getOrDefault(JSONObject())

    private fun store(p: SharedPreferences, key: String, value: JSONObject) {
        p.edit().putString(key, value.toString()).apply()
    }

    private fun set(o: JSONObject, key: String): Set<String> {
        val a = o.optJSONArray(key) ?: return emptySet()
        return (0 until a.length()).map { a.getString(it) }.toSet()
    }

    private fun link(remote: String, synced: Collection<String>, waiting: Collection<String>) =
        JSONObject().put("r", remote).put("s", JSONArray(synced)).put("w", JSONArray(waiting))

    private fun put(p: SharedPreferences, local: String, value: JSONObject) = synchronized(lock) {
        if (!obj(p, "plDead").has(value.optString("r"))) store(p, "plLinks", obj(p, "plLinks").put(local, value))
    }

    private fun unlink(p: SharedPreferences, local: String) = synchronized(lock) {
        val links = obj(p, "plLinks")
        links.remove(local)
        store(p, "plLinks", links)
    }

    // Playlist dihapus pengguna di NETA: catat supaya ikut dihapus di akun.
    fun deleted(p: SharedPreferences, local: String) = synchronized(lock) {
        val l = obj(p, "plLinks").optJSONObject(local)
        if (l != null) {
            store(p, "plDead", obj(p, "plDead").put(l.getString("r"), false))
            unlink(p, local)
        }
    }

    fun run(p: SharedPreferences) {
        for (id in obj(p, "plDead").keys().asSequence().toList()) {
            if (obj(p, "plDead").optBoolean(id)) continue
            if (YtAccount.deleteRemote(id) || YtAccount.lastCode in 400..404) {
                synchronized(lock) { store(p, "plDead", obj(p, "plDead").put(id, true)) }
            }
        }
        val (remote, complete) = YtAccount.library() ?: return
        val remoteIds = remote.map { it.id }.toSet()

        for (local in LibraryStore.playlists) {
            val l = obj(p, "plLinks").optJSONObject(local.id)
            val localIds = local.tracks.map { it.videoId }
            if (l == null) {
                val links = obj(p, "plLinks")
                val used = links.keys().asSequence().mapNotNull { links.optJSONObject(it)?.optString("r") }.toSet()
                val dead = obj(p, "plDead")
                val same = remote.firstOrNull {
                    it.title.equals(local.name, true) && it.id !in used && !dead.has(it.id)
                }
                if (same != null) {
                    put(p, local.id, link(same.id, emptyList(), emptyList()))
                    merge(p, local, same.id)
                } else {
                    val made = YtAccount.create(local.name, localIds) ?: continue
                    put(p, local.id, link(made, emptyList(), localIds))
                }
                continue
            }
            val rid = l.getString("r")
            if (rid in remoteIds) {
                merge(p, local, rid)
            } else if (complete && remote.isNotEmpty()) {
                // Hilang dari akun: hapus di NETA hanya bila tetap hilang cukup lama.
                val since = l.optLong("m")
                if (since == 0L) put(p, local.id, l.put("m", System.currentTimeMillis()))
                else if (System.currentTimeMillis() - since >= WAIT_DELETE) {
                    LibraryStore.syncDrop(local.id)
                    unlink(p, local.id)
                }
            }
        }

        val links = obj(p, "plLinks")
        val used = links.keys().asSequence().mapNotNull { links.optJSONObject(it)?.optString("r") }.toSet()
        for (r in remote) {
            if (r.id in used || obj(p, "plDead").has(r.id)) continue
            val full = YtAccount.playlistAll(r.id) ?: continue
            val local = "yt" + r.id
            LibraryStore.syncImport(local, r.title, full.tracks)
            val ids = full.tracks.map { it.videoId }
            put(p, local, link(r.id, ids, emptyList()))
        }
    }

    private fun merge(p: SharedPreferences, local: Playlist, rid: String) {
        val l = obj(p, "plLinks").optJSONObject(local.id) ?: return
        val full = YtAccount.playlistAll(rid) ?: return
        val synced = set(l, "s")
        val waiting = set(l, "w")
        val known = synced + waiting
        val mine = local.tracks.map { it.videoId }
        val mineSet = mine.toSet()
        val theirs = full.tracks.map { it.videoId }.toSet()

        val send = mine.filter { it !in known && it !in theirs }
        val drop = theirs.filter { it in known && it !in mineSet }
        val take = full.tracks.filter { it.videoId !in known && it.videoId !in mineSet }
        var lose = if (full.complete) mineSet.filter { it in synced && it !in theirs }.toSet() else emptySet()
        if (lose.size > maxOf(5, mine.size / 2)) lose = emptySet()

        val sent = send.isEmpty() || YtAccount.addTo(rid, send)
        if (drop.isNotEmpty()) YtAccount.removeFrom(rid, drop, full.setIds)
        LibraryStore.syncApply(local.id, take, lose)

        val now = mineSet - lose + take.map { it.videoId }
        val both = now.intersect(theirs)
        val newSynced = if (full.complete) both + synced.filter { it in now || it in theirs } else synced + both
        val newWaiting = (waiting + if (sent) send else emptyList()) - theirs
        put(p, local.id, link(rid, newSynced, newWaiting))
    }
}
