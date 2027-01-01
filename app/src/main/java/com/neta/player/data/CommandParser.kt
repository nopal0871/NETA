package com.neta.player.data

// Memahami perintah bahasa Indonesia/Inggris sederhana. Tanpa model, tanpa internet.
object CommandParser {
    enum class Action { PLAY, QUEUE, PLAY_NEXT, PLAYLIST, SKIP, PREVIOUS, PAUSE, RESUME, SHUFFLE, REPEAT, TIMER, NOW, LIKE, BLOCK, ALLOW, HELP, UNKNOWN }

    data class Command(val action: Action, val subject: String = "", val count: Int? = null)

    private val polite = setOf("tolong", "dong", "donk", "deh", "cik", "bang", "coba", "ya", "yah", "aja", "please", "gw", "gue", "aku", "saya", "mau", "pengen", "neta")
    private val play = setOf("putar", "puter", "putarin", "puterin", "putarkan", "setel", "stel", "setelin", "mainkan", "mainin", "play", "dengerin", "nyalain")
    private val queue = setOf("antre", "antri", "antrekan", "antrikan", "antrein", "antriin", "antrean", "antrian", "queue", "susun", "susunin", "susunkan", "tambah", "tambahin", "tambahkan", "masukin", "masukkan")
    private val make = setOf("buat", "bikin", "buatin", "buatkan", "bikinin", "bikinkan", "create")
    private val controls = mapOf(
        Action.PAUSE to setOf("jeda", "pause", "stop", "berhenti", "matiin"),
        Action.RESUME to setOf("lanjut", "lanjutin", "lanjutkan", "resume", "terusin"),
        Action.SKIP to setOf("skip", "next", "ganti", "lewati", "lewatin", "selanjutnya", "berikutnya"),
        Action.PREVIOUS to setOf("sebelumnya", "previous", "prev", "balik", "kembali"),
        Action.SHUFFLE to setOf("acak", "shuffle"),
        Action.REPEAT to setOf("ulang", "ulangi", "repeat")
    )
    private val filler = setOf("lagu", "lagunya", "musik", "musiknya", "ini", "itu", "nya", "dulu", "lagi")
    private val after = listOf("setelah ini", "sehabis ini", "habis ini", "abis ini", "berikutnya", "selanjutnya")

    fun words(text: String): List<String> =
        text.lowercase().replace("'", "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    // Beda paling banyak satu huruf (salah ketik, kurang, lebih, atau tertukar).
    fun near(a: String, b: String): Boolean {
        if (a == b) return true
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        if (a.length == b.length) {
            if (a.substring(i + 1) == b.substring(i + 1)) return true
            return i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.substring(i + 2) == b.substring(i + 2)
        }
        val long = if (a.length > b.length) a else b
        val short = if (a.length > b.length) b else a
        return long.substring(i + 1) == short.substring(i)
    }

    private fun isVerb(word: String, set: Set<String>) =
        word in set || (word.length >= 5 && set.any { it.length >= 5 && it[0] == word[0] && near(word, it) })

    private val lead = setOf("bisa", "bisakah", "kamu", "lu", "lo", "minta", "bantu", "bantuin")
    private val lineWords = setOf("antrean", "antrian", "antre", "antri", "queue")

    // "1 jam 30 menit", "setengah jam", "30m" -> menit.
    private fun minutes(line: String): Int? {
        var total = 0
        if ("setengah jam" in line) total += 30
        else if (Regex("\\b(sejam|satu jam)\\b").containsMatchIn(line)) total += 60
        Regex("(\\d{1,2}) ?jam").find(line)?.let { total += it.groupValues[1].toInt() * 60 }
        Regex("(\\d{1,3}) ?(menit|mnt|min|m)\\b").find(line)?.let { total += it.groupValues[1].toInt() }
        return if (total > 0) total.coerceAtMost(720) else null
    }

    private fun timer(all: List<String>): Command? {
        val line = all.joinToString(" ")
        val named = "timer" in all || "sleep" in all
        val starts = all.first() in play || all.first() in queue
        if (starts && "timer" !in all) return null
        var amount = minutes(line)
        val atEnd = Regex("(lagu ini|lagunya) (habis|abis|selesai)|(setelah|sehabis|habis|abis|selesai|akhir) lagu").containsMatchIn(line)
        val stops = all.any { it in setOf("matiin", "matikan", "mati", "stop", "berhenti", "jeda", "pause") }
        val sleeps = "tidur" in all && amount != null && "playlist" !in all && all.none { it in lineWords }
        if (!named && !sleeps && !(stops && (amount != null || atEnd))) return null
        if (amount == null && named) amount = Regex("\\b(\\d{1,3})\\b").find(line)?.value?.toInt()?.coerceIn(1, 720)
        val cancel = named && amount == null && !atEnd &&
            all.any { it in setOf("batal", "batalin", "batalkan", "matikan", "matiin", "hapus", "stop", "off", "cancel") }
        return Command(Action.TIMER, if (cancel) "cancel" else if (atEnd) "end" else "", amount)
    }

    private fun extra(all: List<String>): Command? {
        val line = all.joinToString(" ")
        if (Regex("^(lagi (muter|putar) apa|(ini )?lagu apa( ini)?|judulnya apa|apa judulnya)$").matches(line)) return Command(Action.NOW)
        if (Regex("^(like|suka|favoritkan|favoritin|simpan)( lagu)?( ini)?$|^(gw |aku )?suka (lagu )?ini$").matches(line)) return Command(Action.LIKE)
        if (Regex("^(ini )?(lagu )?ai$|^(ini )?lagu ai$").matches(line)) return Command(Action.BLOCK)
        val target = all.drop(1).filter { it !in setOf("artis", "artisnya", "ini", "penyanyi", "lagu") }.joinToString(" ")
        if (all.first() in setOf("blokir", "block")) return Command(Action.BLOCK, target)
        if (all.first() in setOf("izinkan", "izinin", "unblock")) return Command(Action.ALLOW, target)
        return timer(all)
    }

    fun parse(input: String): Command {
        val all = words(input).toMutableList()
        while (all.isNotEmpty() && all.first() in polite) all.removeAt(0)
        while (all.isNotEmpty() && all.last() in polite) all.removeAt(all.size - 1)
        if (all.isEmpty()) return Command(Action.UNKNOWN)
        if (all.joinToString(" ") in setOf("help", "bantuan", "bisa apa", "kamu bisa apa", "lu bisa apa")) return Command(Action.HELP)
        while (all.size > 1 && (all.first() in lead || all.first() in polite)) all.removeAt(0)
        extra(all)?.let { return it }

        // Kontrol pemutar: hanya bila tidak ada kata lain di luar pengisi.
        val core = all.filter { it !in filler && it !in polite }
        if (core.isNotEmpty() && core.size <= 2) {
            for ((action, set) in controls) {
                val rest = core.filterNot { it in set }
                if (rest.size < core.size && rest.all { it in play || it in controls.getValue(Action.RESUME) }) {
                    return Command(action)
                }
            }
        }
        if (all.size == 1 && all[0] in play) return Command(Action.RESUME)

        var text = all.joinToString(" ")
        var count: Int? = null
        Regex("\\b(?:isi )?(\\d{1,2}) (?:lagu|track|song)\\b|\\bisi (\\d{1,2})\\b").find(text)?.let {
            count = (it.groupValues[1].ifEmpty { it.groupValues[2] }).toInt().coerceIn(1, 50)
            text = text.removeRange(it.range)
        }
        val list = text.split(" ").filter { it.isNotEmpty() }.toMutableList()
        val first = list.firstOrNull().orEmpty()
        // "buat antrean santai", "antrean galau", "tambah X ke antrean".
        val line = list.any { it in lineWords } && (first in lineWords || isVerb(first, make) || isVerb(first, queue))
        var action = when {
            "playlist" in list && list.any { isVerb(it, make) } -> Action.PLAYLIST
            line -> Action.QUEUE
            isVerb(first, play) -> Action.PLAY
            isVerb(first, queue) || isVerb(first, make) -> Action.QUEUE
            else -> Action.UNKNOWN
        }
        if (action == Action.UNKNOWN) return Command(action)
        if (action == Action.PLAYLIST) {
            list.removeAll { isVerb(it, make) }
            list.remove("playlist")
        } else if (line) {
            list.removeAll { it in lineWords }
            if (list.isNotEmpty() && (isVerb(list[0], make) || isVerb(list[0], queue))) list.removeAt(0)
            while (list.isNotEmpty() && list.last() in setOf("ke", "di", "dalam")) list.removeAt(list.size - 1)
        } else list.removeAt(0)

        var subject = list.joinToString(" ")
        if (action != Action.PLAYLIST) {
            subject = subject.replace(Regex("\\b(ke|di) (antrean|antrian|queue)\\b"), " ").trim()
            val tail = after.firstOrNull { subject == it || subject.endsWith(" $it") }
            if (tail != null) {
                subject = subject.removeSuffix(tail).trim()
                action = Action.PLAY_NEXT
            }
        }
        val lead = setOf("lagu", "lagunya", "musik", "yang", "antrean", "antrian", "queue", "dong", "namanya", "nama", "dengan", "isi", "isinya", "buat", "untuk")
        val rest = subject.split(" ").filter { it.isNotEmpty() }.toMutableList()
        while (rest.isNotEmpty() && (rest.first() in lead || rest.first() in polite)) rest.removeAt(0)
        while (rest.isNotEmpty() && (rest.last() in polite || rest.last() in setOf("lagu", "lagunya"))) rest.removeAt(rest.size - 1)
        return Command(action, rest.joinToString(" "), count)
    }

    // Semua kata yang dicari harus ada di judul atau artis (awalan dan salah ketik ditoleransi).
    fun matches(query: String, text: String): Boolean {
        val wanted = words(query)
        val have = words(text)
        return wanted.isNotEmpty() && wanted.all { q ->
            have.any { w -> w == q || (q.length >= 3 && w.startsWith(q)) || (q.length >= 3 && w.length >= 4 && near(q, w)) }
        }
    }
}
