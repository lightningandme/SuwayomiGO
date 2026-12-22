package com.suwayomi.go

import java.io.File

internal object OfflineRules {
    fun publish(folder: File, write: (File) -> Unit) {
        if (folder.exists()) return
        val temp = File(folder.parentFile, ".${folder.name}.part")
        temp.deleteRecursively()
        check(temp.mkdirs()) { "Cannot create download directory" }
        try {
            write(temp)
            check(temp.renameTo(folder)) { "Cannot publish chapter" }
        } finally {
            temp.deleteRecursively()
        }
    }

    fun manga(base: String, url: String?): Int? {
        if (base.isBlank() || url == null || !url.startsWith("$base/")) return null
        val route = url.substringBefore('?')
        return Regex("""/manga/(\d+)(?:[/?#]|$)""").find(route)?.groupValues?.get(1)?.toIntOrNull()
    }

    fun shouldUpload(local: Int, remote: Int, read: Boolean, count: Int): Boolean =
        !read && local in 0 until count && local >= remote && (local > remote || local == count - 1)
}
