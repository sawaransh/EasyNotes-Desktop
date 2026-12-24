package com.sawaransh.lilacnotes.sync

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection

internal val relayAddress = Regex("""https://[a-z0-9-]+(?:\.[a-z0-9-]+)+(?::[0-9]{1,5})?/api""")

internal class LibraryTooLarge : Exception("Library exceeds the 12 MiB limit. Your changes are still saved locally.")

internal class CloudRelay(private val config: JSONObject) {
    private val endpoint = config.getString("cloud")
    val server = URL(endpoint).authority
    private val key: SecretKeySpec
    init {
        require(endpoint.matches(relayAddress) && (URL(endpoint).port.let { it == -1 || it in 1..65535 }))
        val raw = config.getString("key")
        require(raw.matches(Regex("[a-f0-9]{64}")))
        key = SecretKeySpec(raw.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), "AES")
    }

    private fun seal(notes: JSONArray): String {
        val data = JSONObject().put("schema", 1).put("notes", notes).toString().toByteArray()
        if (data.size > 12 * 1024 * 1024) throw LibraryTooLarge()
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        return Base64.encodeToString(nonce + cipher.doFinal(data), Base64.NO_WRAP)
    }

    private fun open(box: String): JSONArray {
        val bytes = Base64.decode(box, Base64.NO_WRAP)
        require(bytes.size in 28..(12 * 1024 * 1024 + 28))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        val data = JSONObject(String(cipher.doFinal(bytes, 12, bytes.size-12), Charsets.UTF_8))
        require(data.getInt("schema") == 1)
        return data.getJSONArray("notes")
    }

    private fun call(action: String, version: String?, box: String? = null): JSONObject? {
        var lastError: Exception? = null
        repeat(3) { attempt ->
            val url = URL(endpoint).openConnection() as HttpsURLConnection
            try {
                url.instanceFollowRedirects = false
                url.connectTimeout = 10000
                url.readTimeout = 20000
                url.requestMethod = "POST"
                url.doOutput = true
                url.setRequestProperty("Content-Type", "application/json")
                val data = JSONObject().put("action",action).put("token",config.getString("token"))
                    .put("version",version).put("box",box).toString().toByteArray()
                url.setFixedLengthStreamingMode(data.size)
                url.outputStream.use { it.write(data) }
                val code = url.responseCode
                if (code == 409) return null
                if (code in listOf(429, 502, 503, 504) && attempt < 2) {
                    Thread.sleep(160L * (attempt + 1))
                    return@repeat
                }
                check(code == 200) { "Cloud sync failed ($code)" }
                return url.inputStream.readResponse()
            } catch (e: java.io.IOException) {
                lastError = e
                if (attempt < 2) Thread.sleep(160L * (attempt + 1))
            } finally { url.disconnect() }
        }
        throw lastError ?: java.io.IOException("Cloud sync failed")
    }

    fun exchange(payload: JSONObject, previous: String?, validate: (JSONArray) -> Unit): JSONObject {
        val changes = payload.getJSONArray("changes")
        repeat(8) { attempt ->
            val remote = call("read", if(changes.length()==0) previous else null) ?: run {
                Thread.sleep(80L * (attempt + 1))
                return@repeat
            }
            require(remote.getString("version").matches(Regex("[0-9a-f]{32}")))
            if (!remote.has("box")) {
                require(changes.length()==0 && previous != null && remote.getString("version")==previous)
                return remote
            }
            val notes = open(remote.getString("box"))
            validate(notes)
            val result = if (mergeChanges(notes,changes))
                call("write",remote.getString("version"),seal(notes)) ?: run {
                    val jitter = (java.util.concurrent.ThreadLocalRandom.current().nextLong(90)) + 60L * (attempt + 1)
                    Thread.sleep(jitter)
                    return@repeat
                }
            else remote
            require(result.getString("version").matches(Regex("[0-9a-f]{32}")))
            return JSONObject().put("notes",notes).put("version",result.getString("version"))
        }
        error("Cloud library busy")
    }
}
