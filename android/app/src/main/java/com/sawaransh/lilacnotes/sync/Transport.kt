package com.sawaransh.lilacnotes.sync

import org.json.JSONObject
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

private const val HEX = "0123456789abcdef"
internal fun digest(bytes: ByteArray): String = buildString(64) {
    for (byte in MessageDigest.getInstance("SHA-256").digest(bytes)) {
        val value = byte.toInt() and 255
        append(HEX[value ushr 4])
        append(HEX[value and 15])
    }
}

internal class Pairing(text: String) {
    private val config = JSONObject(text)
    val gdrive = if (config.optBoolean("gdrive")) GoogleDriveRelay(config) else null
    val cloud = if (gdrive == null && config.has("cloud")) CloudRelay(config) else null
    val address = when {
        gdrive != null -> gdrive.email.ifBlank { "Google Drive" }
        cloud != null -> cloud.server
        else -> config.getString("address")
    }
    val pin = if (gdrive != null) "gdrive" else config.getString("pin")
    private val token = if (gdrive != null) "" else config.getString("token")
    private val port = if (cloud == null && gdrive == null) config.getInt("port") else 443

    val scope = when {
        gdrive != null -> gdrive.scopeKey
        cloud != null -> digest(token.toByteArray())
        else -> pin
    }
    val verification: String by lazy {
        val canonical = listOf("cloud","address","port","pin","token","key").joinToString("\n") { config.optString(it,"") }
        (digest(canonical.toByteArray()).take(8).toLong(16) % 1000000L).toString().padStart(6,'0').chunked(3).joinToString(" ")
    }

    init {
        if (gdrive == null) {
            if (cloud == null) {
                val parts = address.split(".").map { it.toInt() }
                require(parts.size == 4 && parts.all { it in 0..255 } && parts.joinToString(".") == address)
                require(parts[0] == 10 || parts.take(2) == listOf(192,168) ||
                    (parts[0] == 172 && parts[1] in 16..31))
            }
            require(port in 1..65535 && listOf(pin, token).all { it.matches(Regex("[0-9a-f]{64}")) })
        }
    }

    fun exchange(payload: JSONObject): JSONObject {
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) =
                throw CertificateException()
            override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) {
                if (chain.isEmpty() || digest(chain[0].encoded) != pin) throw CertificateException()
                chain[0].checkValidity()
            }
        }
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        val url = URL("https://$address:$port/v1/sync")
        val connection = url.openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        return try {
            connection.apply {
                sslSocketFactory = tls.socketFactory
                setHostnameVerifier { host, session ->
                    host == address && digest(session.peerCertificates[0].encoded) == pin
                }
                instanceFollowRedirects = false
                connectTimeout = 5000
                readTimeout = 15000
                requestMethod = "POST"
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                outputStream.use { it.write(payload.toString().toByteArray()) }
                check(responseCode == 200) { "Desktop returned $responseCode" }
            }
            connection.inputStream.readResponse()
        } finally {
            connection.disconnect()
        }
    }
}

internal fun java.io.InputStream.readResponse(): JSONObject = use { input ->
    val bytes = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        require(bytes.size() + n <= 18 * 1024 * 1024)
        bytes.write(buf, 0, n)
    }
    JSONObject(bytes.toString("UTF-8"))
}
