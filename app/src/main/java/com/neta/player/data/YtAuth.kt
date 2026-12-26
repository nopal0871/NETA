package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.webkit.CookieManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Login YouTube Music (opsional). Cookie = kredensial: disimpan terenkripsi, tidak pernah dicatat di log.
object YtAuth {
    const val ORIGIN = "https://music.youtube.com"
    const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val ALIAS = "neta_yt_auth"

    private var prefs: SharedPreferences? = null
    var cookie by mutableStateOf<String?>(null)
        private set
    var name by mutableStateOf<String?>(null)
        private set
    val loggedIn: Boolean get() = cookie != null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("neta_auth", Context.MODE_PRIVATE)
        prefs = p
        cookie = p.getString("c", null)?.let { runCatching { decrypt(it) }.getOrNull() }
    }

    fun summary(): String = when {
        !loggedIn -> "Optional. Sign in for personal Home and library"
        name != null -> "Signed in as $name"
        else -> "Signed in"
    }

    fun value(cookies: String, key: String): String? =
        cookies.split(";").map { it.trim() }.firstOrNull { it.startsWith("$key=") }?.substringAfter("=")

    fun looksSignedIn(cookies: String?): Boolean =
        cookies != null && (value(cookies, "SAPISID") != null || value(cookies, "__Secure-3PAPISID") != null)

    fun save(cookies: String) {
        runCatching { prefs?.edit()?.putString("c", encrypt(cookies))?.apply() }
        cookie = cookies
        YtSync.kick()
    }

    fun logout() {
        prefs?.edit()?.remove("c")?.apply()
        cookie = null
        name = null
        YtSync.reset()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }

    // Pasang header sesi pada permintaan ke music.youtube.com. Tanpa login: tidak melakukan apa pun.
    fun apply(c: HttpURLConnection) {
        val ck = cookie ?: return
        val sid = value(ck, "SAPISID") ?: value(ck, "__Secure-3PAPISID") ?: return
        val ts = System.currentTimeMillis() / 1000
        val hash = MessageDigest.getInstance("SHA-1").digest("$ts $sid $ORIGIN".toByteArray())
            .joinToString("") { "%02x".format(it) }
        c.setRequestProperty("Cookie", ck)
        c.setRequestProperty("Authorization", "SAPISIDHASH ${ts}_$hash")
        c.setRequestProperty("X-Goog-AuthUser", "0")
        c.setRequestProperty("X-Origin", ORIGIN)
        c.setRequestProperty("Referer", "$ORIGIN/")
        c.setRequestProperty("User-Agent", UA)
    }

    // Nama akun aktif: bukti bahwa sesi diterima YouTube.
    suspend fun refreshName() {
        if (!loggedIn) { name = null; return }
        name = withContext(Dispatchers.IO) { runCatching { fetchName() }.getOrNull() }
    }

    private fun fetchName(): String? {
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", "1.20250101.01.00")
            .put("hl", "en").put("gl", "ID")
        val body = JSONObject().put("context", JSONObject().put("client", client))
        val c = URL("$ORIGIN/youtubei/v1/account/account_menu?prettyPrint=false").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10000
            c.readTimeout = 10000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Origin", ORIGIN)
            c.setRequestProperty("X-YouTube-Client-Name", "67")
            c.setRequestProperty("X-YouTube-Client-Version", "1.20250101.01.00")
            apply(c)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode != 200) return null
            val text = c.inputStream.bufferedReader().use { it.readText() }
            return findName(JSONObject(text))
        } finally {
            c.disconnect()
        }
    }

    private fun findName(node: Any?): String? {
        if (node is JSONObject) {
            node.optJSONObject("activeAccountHeaderRenderer")?.let { h ->
                h.optJSONObject("accountName")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                    ?.takeIf { it.isNotBlank() }?.let { return it }
            }
            for (k in node.keys()) findName(node.opt(k))?.let { return it }
        } else if (node is org.json.JSONArray) {
            for (i in 0 until node.length()) findName(node.opt(i))?.let { return it }
        }
        return null
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return g.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(data: String): String {
        val (iv, ct) = data.split(":")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(ct, Base64.NO_WRAP)))
    }
}
