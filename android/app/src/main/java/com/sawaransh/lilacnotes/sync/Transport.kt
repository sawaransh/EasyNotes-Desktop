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
    val cloud = if (config.has("cloud")) CloudRelay(config) else null
    val address = if (cloud == null) config.getString("address") else cloud.server
    val pin = config.getString("pin")
    private val token = config.getString("token")
    private val port = if(cloud == null) config.getInt("port") else 443

    init {
        if(cloud == null) {
        val parts = address.split(".").map { it.toInt() }
        require(parts.size == 4 && parts.all { it in 0..255 } && parts.joinToString(".") == address)
        require(parts[0] == 10 || parts.take(2) == listOf(192,168) ||
            (parts[0] == 172 && parts[1] in 16..31))
        }
        require(port in 1..65535 && listOf(pin, token).all { it.matches(Regex("[0-9a-f]{64}")) })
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
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
}
