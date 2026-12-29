package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

object IpTracker {
    suspend fun getIpAddress(): String = withContext(Dispatchers.IO) {
        val ipServices = listOf(
            "https://api.ipify.org",
            "https://checkip.amazonaws.com",
            "https://icanhazip.com",
            "https://ifconfig.me/ip"
        )
        for (service in ipServices) {
            try {
                val url = URL(service)
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 2500
                conn.readTimeout = 2500
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "Zelox-Security/1.0")
                if (conn.responseCode == 200) {
                    val ip = conn.inputStream.bufferedReader().use { it.readText().trim() }
                    if (ip.isNotBlank() && ip.length <= 45 && !ip.contains("<html", ignoreCase = true)) {
                        return@withContext ip
                    }
                }
            } catch (e: Throwable) {
                // Try next service
            }
        }
        // Fallback: local network interface IP (e.g. 192.168.x.x or 10.0.2.15 in emulator)
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (!address.isLoopbackAddress && address is Inet4Address) {
                        val host = address.hostAddress
                        if (!host.isNullOrBlank()) {
                            return@withContext host
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            // fallback
        }
        return@withContext "127.0.0.1"
    }
}
