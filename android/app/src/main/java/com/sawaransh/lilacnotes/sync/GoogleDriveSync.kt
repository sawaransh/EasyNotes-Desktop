package com.sawaransh.lilacnotes.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.net.ssl.HttpsURLConnection

// Built-in Google Cloud Android OAuth Client ID (public, bound to package + SHA-1, uses PKCE).
internal const val DEFAULT_GDRIVE_CLIENT_ID = "774354739849-665ov60hvq2pr46pgk3g65vqod1krio3.apps.googleusercontent.com"

private const val DRIVE_FILE_NAME = "lilac-notes-library.json"
private const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.appdata https://www.googleapis.com/auth/userinfo.email"

internal object GoogleDriveAuth {
    @Volatile private var pendingVerifier: String? = null
    @Volatile private var pendingState: String? = null
    @Volatile private var pendingClientId: String? = null
    @Volatile private var pendingRedirect: String? = null

    fun hasDefaultClient() = DEFAULT_GDRIVE_CLIENT_ID.isNotBlank()

    fun redirectUriFor(clientId: String): String {
        val prefix = clientId.substringBefore(".apps.googleusercontent.com")
        return "com.googleusercontent.apps.$prefix:/oauth2redirect"
    }

    fun startSignIn(context: Context, customClientId: String = ""): Boolean {
        val clientId = customClientId.trim().ifEmpty { DEFAULT_GDRIVE_CLIENT_ID }
        if (clientId.isBlank()) return false
        val verifierBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val stateBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val state = stateBytes.joinToString("") { "%02x".format(it) }
        val redirect = redirectUriFor(clientId)
        pendingVerifier = verifier
        pendingState = state
        pendingClientId = clientId
        pendingRedirect = redirect

        val uri = Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", redirect)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", DRIVE_SCOPE)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .build()
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    suspend fun handleCallback(uri: Uri): String? = withContext(Dispatchers.IO) {
        val code = uri.getQueryParameter("code") ?: return@withContext null
        val state = uri.getQueryParameter("state") ?: return@withContext null
        val expectedState = pendingState
        val verifier = pendingVerifier
        val clientId = pendingClientId
        val redirect = pendingRedirect
        pendingState = null
        pendingVerifier = null
        if (expectedState == null || state != expectedState || verifier == null || clientId == null || redirect == null) {
            return@withContext null
        }

        val form = mapOf(
            "code" to code,
            "client_id" to clientId,
            "redirect_uri" to redirect,
            "grant_type" to "authorization_code",
            "code_verifier" to verifier
        )
        val tok = postForm("https://oauth2.googleapis.com/token", form)
        val access = tok.getString("access_token")
        val refresh = tok.optString("refresh_token").ifBlank { error("Missing refresh token") }
        val expiresIn = tok.optLong("expires_in", 3600L)
        val expiresAt = System.currentTimeMillis() + (expiresIn - 60L).coerceAtLeast(60L) * 1000L
        val email = runCatching {
            getJson("https://www.googleapis.com/oauth2/v2/userinfo", access).optString("email", "")
        }.getOrDefault("")

        JSONObject()
            .put("gdrive", true)
            .put("clientId", clientId)
            .put("accessToken", access)
            .put("refreshToken", refresh)
            .put("expiresAt", expiresAt)
            .put("email", email)
            .put("fileId", "")
            .toString()
    }
}

internal class GoogleDriveRelay(private val config: JSONObject) {
    val email: String get() = config.optString("email", "")
    val scopeKey: String get() = "gdrive:" + email.ifBlank { config.optString("clientId", "default") }
    fun updatedConfigJson(): String = config.toString()

    private fun ensureToken(): String {
        val expiresAt = config.optLong("expiresAt", 0L)
        val cached = config.optString("accessToken", "")
        if (cached.isNotBlank() && System.currentTimeMillis() < expiresAt) return cached
        val clientId = config.optString("clientId", DEFAULT_GDRIVE_CLIENT_ID)
        val refresh = config.getString("refreshToken")
        val tok = postForm(
            "https://oauth2.googleapis.com/token",
            mapOf("client_id" to clientId, "refresh_token" to refresh, "grant_type" to "refresh_token")
        )
        val access = tok.getString("access_token")
        val expiresIn = tok.optLong("expires_in", 3600L)
        config.put("accessToken", access)
        config.put("expiresAt", System.currentTimeMillis() + (expiresIn - 60L).coerceAtLeast(60L) * 1000L)
        return access
    }

    private fun findFile(token: String): Pair<String, String>? {
        val q = URLEncoder.encode("name='$DRIVE_FILE_NAME' and trashed=false", "UTF-8")
        val r = getJson(
            "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$q&fields=files(id,headRevisionId,modifiedTime)&pageSize=1",
            token
        )
        val files = r.optJSONArray("files") ?: return null
        if (files.length() == 0) return null
        val f = files.getJSONObject(0)
        val id = f.optString("id", "")
        if (id.isBlank()) return null
        val ver = f.optString("headRevisionId", "").ifBlank { f.optString("modifiedTime", "") }
        return id to ver
    }

    private fun createFile(token: String, body: ByteArray): Pair<String, String> {
        val boundary = "lilac_${System.nanoTime()}"
        val meta = JSONObject()
            .put("name", DRIVE_FILE_NAME)
            .put("parents", JSONArray().put("appDataFolder"))
            .put("mimeType", "application/json")
            .toString()
        val head = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/json\r\n\r\n"
        val tail = "\r\n--$boundary--\r\n"
        val bytes = head.toByteArray() + body + tail.toByteArray()

        val conn = openHttps("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,headRevisionId,modifiedTime")
        try {
            conn.requestMethod = "POST"
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            check(conn.responseCode in 200..299) { "Google Drive create failed (${conn.responseCode})" }
            val r = conn.inputStream.readResponse()
            val id = r.getString("id")
            val ver = r.optString("headRevisionId", "").ifBlank { r.optString("modifiedTime", "") }
            return id to ver
        } finally {
            conn.disconnect()
        }
    }

    private fun updateFile(token: String, fileId: String, body: ByteArray): String {
        val conn = openHttps("https://www.googleapis.com/upload/drive/v3/files/$fileId?uploadType=media&fields=id,headRevisionId,modifiedTime")
        try {
            conn.requestMethod = "PATCH"
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            check(conn.responseCode in 200..299) { "Google Drive update failed (${conn.responseCode})" }
            val r = conn.inputStream.readResponse()
            return r.optString("headRevisionId", "").ifBlank { r.optString("modifiedTime", "") }
        } finally {
            conn.disconnect()
        }
    }

    fun exchange(payload: JSONObject, previous: String?): JSONObject {
        val token = ensureToken()
        val changes = payload.getJSONArray("changes")
        val found = findFile(token)

        // Fast path: nothing changed locally or remotely.
        if (found != null && changes.length() == 0 && !previous.isNullOrBlank() && found.second == previous) {
            return JSONObject().put("version", found.second)
        }

        val notes = if (found != null) {
            config.put("fileId", found.first)
            val conn = openHttps("https://www.googleapis.com/drive/v3/files/${found.first}?alt=media")
            try {
                conn.requestMethod = "GET"
                conn.setRequestProperty("Authorization", "Bearer $token")
                check(conn.responseCode == 200) { "Google Drive read failed (${conn.responseCode})" }
                conn.inputStream.readResponse().optJSONArray("notes") ?: JSONArray()
            } finally {
                conn.disconnect()
            }
        } else {
            JSONArray()
        }

        val changed = mergeChanges(notes, changes)
        val version = if (found == null || changed) {
            val data = JSONObject().put("schema", 1).put("notes", notes).toString().toByteArray(Charsets.UTF_8)
            if (found != null) {
                updateFile(token, found.first, data)
            } else {
                val (fid, ver) = createFile(token, data)
                config.put("fileId", fid)
                ver
            }
        } else {
            found.second
        }
        return JSONObject().put("notes", notes).put("version", version)
    }
}

private fun openHttps(url: String): HttpsURLConnection =
    (URL(url).openConnection() as HttpsURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 10000
        readTimeout = 20000
    }

private fun getJson(url: String, bearer: String): JSONObject {
    val conn = openHttps(url)
    try {
        conn.requestMethod = "GET"
        conn.setRequestProperty("Authorization", "Bearer $bearer")
        check(conn.responseCode == 200) { "Google request failed (${conn.responseCode})" }
        return conn.inputStream.readResponse()
    } finally {
        conn.disconnect()
    }
}

private fun postForm(url: String, params: Map<String, String>): JSONObject {
    val encoded = params.entries.joinToString("&") { (k, v) ->
        "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
    }.toByteArray(Charsets.UTF_8)
    val conn = openHttps(url)
    try {
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.doOutput = true
        conn.setFixedLengthStreamingMode(encoded.size)
        conn.outputStream.use { it.write(encoded) }
        check(conn.responseCode == 200) { "Google OAuth failed (${conn.responseCode})" }
        return conn.inputStream.readResponse()
    } finally {
        conn.disconnect()
    }
}
