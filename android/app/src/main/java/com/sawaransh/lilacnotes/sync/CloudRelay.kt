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
        require(data.size <= 12 * 1024 * 1024)
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        return Base64.encodeToString(nonce + cipher.doFinal(data), Base64.NO_WRAP)
    }

    private fun open(box: String): JSONArray {
        val bytes = Base64.decode(box, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        val data = JSONObject(String(cipher.doFinal(bytes, 12, bytes.size-12), Charsets.UTF_8))
        require(data.getInt("schema") == 1)
        return data.getJSONArray("notes")
    }

    private fun call(action: String, version: String?, box: String? = null): JSONObject? {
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
            if(url.responseCode == 409) return null
            check(url.responseCode == 200) { "Cloud sync failed (${url.responseCode})" }
            return JSONObject(url.inputStream.bufferedReader().use { it.readText() })
        } finally { url.disconnect() }
    }

    private fun equal(a: JSONObject, b: JSONObject) =
        if (a.getBoolean("deleted") || b.getBoolean("deleted"))
            a.getBoolean("deleted") == b.getBoolean("deleted")
        else a.optLong("rank") == b.optLong("rank") && listOf("title","body","pinned","created").all { a.get(it).toString() == b.get(it).toString() }

    // An operation's stable ID also identifies its conflict copy after a retry.
    private fun merge(notes: JSONArray, changes: JSONArray): Boolean {
        val indices = (0 until notes.length()).associateBy { notes.getJSONObject(it).getString("id") }.toMutableMap()
        var changed = false
        for (i in 0 until changes.length()) {
            val row = JSONObject(changes.getJSONObject(i).toString())
            val id = row.getString("id")
            val index = indices[id]
            val old = index?.let { notes.getJSONObject(it) }
            val rev = old?.getInt("rev") ?: 0
            if (old != null && equal(old, row)) continue
            val op = row.remove("op").toString()
            if (old != null && row.getInt("rev") != rev) {
                val copy = op.take(36)
                if (row.getBoolean("deleted") || indices.containsKey(copy)) continue
                row.put("id",copy).put("rev",1).put("title",row.getString("title").ifBlank { "Untitled" } + " (conflict copy)")
                indices[copy] = notes.length()
                notes.put(row)
            } else {
                val next = if (row.getBoolean("deleted")) JSONObject().put("id",id).put("deleted",true) else row
                next.put("rev", rev + 1)
                notes.put(index ?: notes.length(),next)
            }
            changed = true
        }
        return changed
    }

    fun exchange(payload: JSONObject, previous: String?): JSONObject {
        val changes = payload.getJSONArray("changes")
        repeat(5) {
            val remote = checkNotNull(call("read", if(changes.length()==0) previous else null))
            if (!remote.has("box")) return remote
            val notes = open(remote.getString("box"))
            val result = if (merge(notes,changes))
                call("write",remote.getString("version"),seal(notes)) ?: return@repeat
            else remote
            return JSONObject().put("notes",notes).put("version",result.getString("version"))
        }
        error("Cloud library busy")
    }
}
