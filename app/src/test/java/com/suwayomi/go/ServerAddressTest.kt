package com.suwayomi.go

import org.junit.Assert.*
import org.junit.Test

class ServerAddressTest {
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
