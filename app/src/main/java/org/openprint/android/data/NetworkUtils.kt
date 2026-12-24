package org.openprint.android.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

object NetworkUtils {

    fun getLocalWifiIpv4(context: Context): String? {
        // 1) Modern ConnectivityManager LinkProperties lookup
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm != null) {
            val active = cm.activeNetwork
            val caps = cm.getNetworkCapabilities(active)
            if (active != null && caps != null &&
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
            ) {
                val props = cm.getLinkProperties(active)
                val v4 = props?.linkAddresses
                    ?.map { it.address }
                    ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
                if (v4 != null) return v4.hostAddress
            }
        }

        // 2) Fallback: enumerate active non-loopback site-local IPv4 interfaces (wlan0 / eth0)
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            interfaces
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }

    fun getLocalInetAddress(context: Context): InetAddress? {
        val ip = getLocalWifiIpv4(context) ?: return null
        return runCatching { InetAddress.getByName(ip) }.getOrNull()
    }

    fun acquireMulticastLock(context: Context): WifiManager.MulticastLock? {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return null
        return runCatching {
            wm.createMulticastLock("openprint_mdns").apply {
                setReferenceCounted(true)
                acquire()
            }
        }.getOrNull()
    }

    fun releaseMulticastLock(lock: WifiManager.MulticastLock?) {
        runCatching {
            if (lock != null && lock.isHeld) lock.release()
        }
    }
}
