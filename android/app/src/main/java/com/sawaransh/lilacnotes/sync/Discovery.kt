package com.sawaransh.lilacnotes.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address

// Only reconnect an already paired host. Service names are hints, never credentials.
// The original TLS certificate pin and token still apply to every attempt.
@Suppress("DEPRECATION")
internal suspend fun discover(context: Context, paired: Pairing): String? {
    val manager = context.getSystemService(NsdManager::class.java) ?: return null
    val found = CompletableDeferred<String?>()
    val name = "Lilac Notes " + paired.pin.take(12)
    val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type: String) {}
        override fun onDiscoveryStopped(type: String) {}
        override fun onServiceLost(info: NsdServiceInfo) {}
        override fun onStartDiscoveryFailed(type: String, error: Int) { found.complete(null) }
        override fun onStopDiscoveryFailed(type: String, error: Int) {}
        override fun onServiceFound(info: NsdServiceInfo) {
            if (!info.serviceName.startsWith(name) || found.isCompleted) return
            runCatching {
                manager.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(service: NsdServiceInfo, error: Int) {}
                    override fun onServiceResolved(service: NsdServiceInfo) {
                        val addresses = if (android.os.Build.VERSION.SDK_INT >= 34) service.hostAddresses else listOfNotNull(service.host)
                        val host = addresses.firstOrNull { it is Inet4Address && it.isSiteLocalAddress && it.hostAddress != paired.address }
                        if (host != null && service.port == 47321) found.complete(host.hostAddress)
                    }
                })
            }
        }
    }
    return try {
        manager.discoverServices("_lilacnotes._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        withTimeoutOrNull(3500) { found.await() }
    } finally {
        found.cancel()
        runCatching { manager.stopServiceDiscovery(listener) }
    }
}
