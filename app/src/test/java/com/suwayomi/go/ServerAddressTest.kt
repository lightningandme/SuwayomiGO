package com.suwayomi.go

import org.junit.Assert.*
import org.junit.Test

class ServerAddressTest {
    private fun resolve(input: String, ip: String?) = ServerAddress.webAddress(
        ServerAddress.parse(input)!!, object : okhttp3.Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> {
                assertEquals("nas-box", hostname)
                if (ip == null) throw java.net.UnknownHostException()
                return listOf(java.net.InetAddress.getByName(ip))
            }
        }
    ).toString()

    @Test fun shortNameUsesCurrentVpnEndpointForWebAndManga() {
        val input = "nas-box:4567"
        assertEquals("http://100.64.0.5:4567/", resolve(input, "100.64.0.5"))
        val base = resolve(input, "100.127.2.3").trimEnd('/')
        assertEquals("http://100.127.2.3:4567", base)
        assertEquals(12, OfflineRules.manga(base, "$base/manga/12"))
        assertNull(OfflineRules.manga(base, "http://100.64.0.5:4567/manga/12"))
        assertEquals("http://nas-box:4567/", ServerAddress.parse(input).toString())
    }

    @Test fun keepsOriginalAddressOutsideSharedRangeOrOnDnsFailure() {
        for (ip in listOf(null, "100.63.255.255", "100.128.0.1", "192.168.1.5", "::1")) {
            assertEquals("http://nas-box:4567/", resolve("nas-box:4567", ip))
        }
    }

    @Test fun neverRewritesHttpsIpOrQualifiedHosts() {
        for (input in listOf("https://nas-box:4567/", "http://nas-box.test/", "http://100.64.0.5/", "http://[::1]/")) {
            assertEquals(input, resolve(input, "100.64.0.6"))
        }
    }

    @Test fun bareHostUsesHttpForBothTestAndLaunch() {
        val host = "nas-box:4567"
        val url = ServerAddress.parse(host)!!
        assertEquals("http://nas-box:4567/", url.toString())
        assertFalse(ServerAddress.canRetryHttps(host, url))
        assertEquals(url, ServerAddress.parse(" http://nas-box:4567/manga/12 "))
        assertEquals(url, ServerAddress.parse("nas-\nbox：4567"))
    }

    @Test fun respectsExplicitSchemeAndRejectsInvalidInput() {
        assertEquals("https://nas:4567/", ServerAddress.parse("HTTPS://nas:4567")!!.toString())
        assertEquals("http://[::1]:4567/", ServerAddress.parse("[::1]:4567")!!.toString())
        assertNull(ServerAddress.parse("http://nas:99999"))
        assertNull(ServerAddress.parse("file:///tmp/test"))
        assertNull(ServerAddress.parse("https://u:p@nas"))
    }
}
