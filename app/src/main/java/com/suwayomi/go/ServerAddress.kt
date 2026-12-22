package com.suwayomi.go

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object ServerAddress {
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
