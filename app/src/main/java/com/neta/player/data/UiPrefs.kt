package com.neta.player.data

import com.neta.player.playback.CurvePreset
import com.neta.player.playback.FadeCurve

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Pengaturan tampilan. theme: 0 = ikuti sistem, 1 = terang, 2 = gelap.
// Blur dalam dp (0 = tanpa blur); dim = kepekatan lapisan di bawah bar (0f..1f).
object UiPrefs {
    const val NAV_BLUR = 12f
    const val NAV_DIM = 0.7f
    const val MINI_BLUR = 16f
    const val MINI_DIM = 0.82f

    private var prefs: SharedPreferences? = null

    var theme by mutableStateOf(0)
    var style by mutableStateOf(0)
        private set
    var navBlur by mutableStateOf(NAV_BLUR)
        private set
    var navDim by mutableStateOf(NAV_DIM)
        private set
    var miniBlur by mutableStateOf(MINI_BLUR)
        private set
    var miniDim by mutableStateOf(MINI_DIM)
        private set
    // Ukuran rak Home: 0 = kecil, 1 = sedang, 2 = besar.
    var shelfSize by mutableStateOf(1)
        private set
    // Kualitas audio: 0 = Standard, 1 = High.
    var qualityWifi by mutableStateOf(1)
        private set
    var qualityData by mutableStateOf(0)
        private set
    var qualityDownload by mutableStateOf(1)
        private set
    var skipSec by mutableStateOf(10)
        private set
    var showBestPart by mutableStateOf(true)
        private set
    var showQuality by mutableStateOf(true)
        private set
    // Tampilan cover di Now Playing: 0 = Cover, 1 = CD.
    var coverStyle by mutableStateOf(0)
        private set
    var showHero by mutableStateOf(true)
        private set
    var hideAi by mutableStateOf(true)
        private set
    var skipIntroOutro by mutableStateOf(true)
        private set
    var headsetPause by mutableStateOf(true)
        private set
    var headsetResume by mutableStateOf(true)
        private set
    var skipSilence by mutableStateOf(false)
        private set
    // Posisi lirik: 0 kiri, 1 tengah, 2 kanan.
    var lyricsAlign by mutableStateOf(0)
    var lyricsStyle by mutableStateOf(0)
    var crossfadeOn by mutableStateOf(false)
    var crossfadeSec by mutableStateOf(5)
    var crossfadeStyle by mutableStateOf(0) // 0 = Fade, 1 = Sweep, 2 = Curve crossfade
    var crossfadeCurve by mutableStateOf(0) // indeks preset FadeCurve
        private set
    var crossfadeBezier by mutableStateOf(FadeCurve.Bezier(0.61f, 1f, 0.88f, 1f))
        private set
    var curvePresets by mutableStateOf<List<CurvePreset>>(emptyList())
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)
        prefs = p
        theme = p.getInt("theme", 0)
        style = p.getInt("style", 0)
        navBlur = p.getFloat("navBlurDp", NAV_BLUR)
        navDim = p.getFloat("navDim", NAV_DIM)
        miniBlur = p.getFloat("miniBlurDp", MINI_BLUR)
        miniDim = p.getFloat("miniDim", MINI_DIM)
        shelfSize = p.getInt("shelfSize", 1)
        qualityWifi = p.getInt("qWifi", 1)
        qualityData = p.getInt("qData", 0)
        qualityDownload = p.getInt("qDownload", 1)
        showBestPart = p.getBoolean("bestPart", true)
        skipSec = p.getInt("skipSec", 10).coerceIn(5, 30)
        showQuality = p.getBoolean("showQuality", true)
        coverStyle = p.getInt("coverStyle", 0)
        showHero = p.getBoolean("showHero", true)
        hideAi = p.getBoolean("hideAi", true)
        skipIntroOutro = p.getBoolean("skipIntroOutro", true)
        headsetPause = p.getBoolean("headsetPause", true)
        headsetResume = p.getBoolean("headsetResume", true)
        skipSilence = p.getBoolean("skipSilence", false)
        lyricsAlign = p.getInt("lyricsAlign", 0)
        lyricsStyle = p.getInt("lyricsStyle", 0)
        crossfadeOn = p.getBoolean("crossfadeOn", false)
        crossfadeSec = p.getInt("crossfadeSec", 5)
        crossfadeStyle = p.getInt("crossfadeStyle", 0)
        crossfadeCurve = p.getInt("crossfadeCurve", 0).coerceIn(-1, 4)
        p.getString("crossfadeBezier", null)?.split(",")?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 4 }?.let { crossfadeBezier = FadeCurve.Bezier(it[0], it[1], it[2], it[3]) }
        FadeCurve.custom = crossfadeBezier
        curvePresets = runCatching {
            val arr = org.json.JSONArray(p.getString("curvePresets", "[]"))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val a = o.optJSONArray("b") ?: return@mapNotNull null
                if (a.length() != 4) return@mapNotNull null
                CurvePreset(
                    o.optString("n", "Custom"),
                    FadeCurve.Bezier(a.optDouble(0).toFloat(), a.optDouble(1).toFloat(), a.optDouble(2).toFloat(), a.optDouble(3).toFloat())
                )
            }
        }.getOrDefault(emptyList())
    }

    fun chooseTheme(value: Int) {
        theme = value
        prefs?.edit()?.putInt("theme", value)?.apply()
    }

    // Gaya tampilan: 0 = NETA, 1 = Neo-brutal.
    fun chooseStyle(value: Int) {
        style = value
        prefs?.edit()?.putInt("style", value)?.apply()
    }

    fun chooseNavBlur(value: Float) {
        navBlur = value
        prefs?.edit()?.putFloat("navBlurDp", value)?.apply()
    }

    fun chooseNavDim(value: Float) {
        navDim = value
        prefs?.edit()?.putFloat("navDim", value)?.apply()
    }

    fun chooseMiniBlur(value: Float) {
        miniBlur = value
        prefs?.edit()?.putFloat("miniBlurDp", value)?.apply()
    }

    fun chooseMiniDim(value: Float) {
        miniDim = value
        prefs?.edit()?.putFloat("miniDim", value)?.apply()
    }

    fun chooseShelfSize(value: Int) {
        shelfSize = value
        prefs?.edit()?.putInt("shelfSize", value)?.apply()
    }

    fun chooseQualityWifi(value: Int) {
        qualityWifi = value
        prefs?.edit()?.putInt("qWifi", value)?.apply()
    }

    fun chooseQualityData(value: Int) {
        qualityData = value
        prefs?.edit()?.putInt("qData", value)?.apply()
    }

    fun chooseQualityDownload(value: Int) {
        qualityDownload = value
        prefs?.edit()?.putInt("qDownload", value)?.apply()
    }

    fun chooseSkipSec(value: Int) {
        skipSec = value.coerceIn(5, 30)
        prefs?.edit()?.putInt("skipSec", skipSec)?.apply()
    }

    fun chooseShowBestPart(value: Boolean) {
        showBestPart = value
        prefs?.edit()?.putBoolean("bestPart", value)?.apply()
    }

    fun chooseShowQuality(value: Boolean) {
        showQuality = value
        prefs?.edit()?.putBoolean("showQuality", value)?.apply()
    }

    fun chooseCoverStyle(value: Int) {
        coverStyle = value
        prefs?.edit()?.putInt("coverStyle", value)?.apply()
    }

    fun chooseShowHero(value: Boolean) {
        showHero = value
        prefs?.edit()?.putBoolean("showHero", value)?.apply()
    }

    fun chooseHideAi(value: Boolean) {
        hideAi = value
        prefs?.edit()?.putBoolean("hideAi", value)?.apply()
    }

    fun chooseSkipIntroOutro(value: Boolean) {
        skipIntroOutro = value
        prefs?.edit()?.putBoolean("skipIntroOutro", value)?.apply()
    }

    fun chooseHeadsetPause(value: Boolean) {
        headsetPause = value
        prefs?.edit()?.putBoolean("headsetPause", value)?.apply()
    }

    fun chooseHeadsetResume(value: Boolean) {
        headsetResume = value
        prefs?.edit()?.putBoolean("headsetResume", value)?.apply()
    }

    fun chooseSkipSilence(value: Boolean) {
        skipSilence = value
        prefs?.edit()?.putBoolean("skipSilence", value)?.apply()
    }

    fun chooseLyricsAlign(value: Int) {
        lyricsAlign = value
        prefs?.edit()?.putInt("lyricsAlign", value)?.apply()
    }

    fun chooseLyricsStyle(value: Int) {
        lyricsStyle = value
        prefs?.edit()?.putInt("lyricsStyle", value)?.apply()
    }

    // Crossfade: sakelar dan durasi (0-10 detik) disimpan terpisah.
    fun chooseCrossfadeOn(value: Boolean) {
        crossfadeOn = value
        prefs?.edit()?.putBoolean("crossfadeOn", value)?.apply()
    }

    fun chooseCrossfadeCurve(value: Int) {
        crossfadeCurve = value.coerceIn(0, 4)
        prefs?.edit()?.putInt("crossfadeCurve", crossfadeCurve)?.apply()
    }

    // Kurva sendiri (Bezier). preview = tanpa simpan (saat menggeser); saveCustomCurve = simpan.
    fun previewCustomCurve(b: FadeCurve.Bezier) {
        crossfadeCurve = FadeCurve.CUSTOM
        crossfadeBezier = b
        FadeCurve.custom = b
    }

    fun saveCustomCurve() {
        val b = crossfadeBezier
        prefs?.edit()
            ?.putInt("crossfadeCurve", crossfadeCurve)
            ?.putString("crossfadeBezier", "${b.x1},${b.y1},${b.x2},${b.y2}")
            ?.apply()
    }

    fun addCurvePreset(name: String, b: FadeCurve.Bezier) {
        val clean = name.trim().ifEmpty { "Custom ${curvePresets.size + 1}" }.take(24)
        curvePresets = curvePresets + CurvePreset(clean, b)
        previewCustomCurve(b)
        saveCustomCurve()
        persistCurvePresets()
    }

    fun deleteCurvePreset(index: Int) {
        if (index !in curvePresets.indices) return
        curvePresets = curvePresets.filterIndexed { i, _ -> i != index }
        persistCurvePresets()
    }

    private fun persistCurvePresets() {
        val arr = org.json.JSONArray()
        curvePresets.forEach { p ->
            arr.put(
                org.json.JSONObject()
                    .put("n", p.name)
                    .put("b", org.json.JSONArray(listOf(p.b.x1.toDouble(), p.b.y1.toDouble(), p.b.x2.toDouble(), p.b.y2.toDouble())))
            )
        }
        prefs?.edit()?.putString("curvePresets", arr.toString())?.apply()
    }

    fun chooseCrossfadeStyle(value: Int) {
        crossfadeStyle = value
        prefs?.edit()?.putInt("crossfadeStyle", value)?.apply()
    }

    fun chooseCrossfadeSec(value: Int) {
        crossfadeSec = value
        prefs?.edit()?.putInt("crossfadeSec", value)?.apply()
    }

    fun qualitySummary(): String {
        fun name(v: Int) = if (v == 1) "High" else "Standard"
        return "Wi-Fi " + name(qualityWifi) + " \u00B7 Data " + name(qualityData)
    }

    fun crossfadeSummary(): String = if (crossfadeOn) "On \u00B7 ${if (crossfadeStyle == 2) 10 else crossfadeSec} s" else "Off"

    fun resetBars() {
        chooseNavBlur(NAV_BLUR)
        chooseNavDim(NAV_DIM)
        chooseMiniBlur(MINI_BLUR)
        chooseMiniDim(MINI_DIM)
    }

    fun summary(): String {
        val t = when (theme) {
            1 -> "Light"
            2 -> "Dark"
            else -> "System theme"
        }
        return t + " · glass bars adjustable"
    }
}
