package com.suwayomi.go

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object ServerAddress {
    // WebView may not expand VPN search domains even when the system resolver does.
    fun shortHttp(url: HttpUrl) = !url.isHttps && '.' !in url.host && ':' !in url.host &&
        url.host != "localhost" && url.host.any { it.isLetter() }

    fun webAddress(url: HttpUrl, dns: okhttp3.Dns = okhttp3.Dns.SYSTEM): HttpUrl {
        if (!shortHttp(url)) return url
        val addresses = try { dns.lookup(url.host) } catch (_: java.net.UnknownHostException) { return url }
        val ip = addresses.filterIsInstance<java.net.Inet4Address>().firstOrNull() ?: return url
        val bytes = ip.address
        // Only substitute a short name in the shared 100.64.0.0/10 IPv4 range.
        if (bytes[0].toInt() != 100 || bytes[1].toInt() !in 64..127) return url
        return url.newBuilder().host(ip.hostAddress!!).build()
    }

    fun parse(input: String): HttpUrl? {
        val raw = input.trim().replace('：', ':').replace("\r", "").replace("\n", "")
        val url = (if (raw.contains("://")) raw else "http://$raw").toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        return url.newBuilder().encodedPath("/").query(null).fragment(null).build()
    }

    // A bare address on Suwayomi's usual HTTP port should not mask DNS or network errors with a TLS retry.
    fun canRetryHttps(input: String, address: HttpUrl): Boolean =
        !input.replace('：', ':').contains("://") && address.port != 4567
}
