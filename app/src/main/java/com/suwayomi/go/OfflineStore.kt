package com.suwayomi.go

import android.content.Context
import android.graphics.BitmapFactory
import android.webkit.CookieManager
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal data class Issue(val id: Int, val title: String, val name: String, val order: Int, val count: Int = 0)

internal class OfflineStore(context: Context, endpoint: String? = null) {
    class SourceUnavailable : IOException()
    private val prefs = context.getSharedPreferences("AppConfig", Context.MODE_PRIVATE)
    private val configured = prefs.getString("url", "").orEmpty().trimEnd('/')
    private val base = endpoint?.trimEnd('/') ?: configured
    private val user = prefs.getString("user", "").orEmpty()
    private val password = prefs.getString("pass", "").orEmpty()
    private val scope = MessageDigest.getInstance("SHA-256").digest("$configured|$user".toByteArray())
        .joinToString("") { "%02x".format(it) }
    val root = File(context.noBackupFilesDir, "offline/$scope")
    private val progress = context.getSharedPreferences("reading_$scope", Context.MODE_PRIVATE)
    private val cookies = if (base.isBlank()) null else CookieManager.getInstance().getCookie("$base/api/graphql")
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(7, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()

    companion object {
        val downloads = Executors.newSingleThreadExecutor()
        private val sync = Executors.newSingleThreadExecutor()
        @Volatile var busy = false
        @Volatile var status = ""
    }

    fun mangaId(url: String?) = OfflineRules.manga(base, url)

    private fun request(path: String, body: RequestBody? = null): Response {
        require(path.startsWith("/api/"))
        val builder = Request.Builder().url((base + path).toHttpUrl())
        if (body != null) builder.post(body)
        if (user.isNotEmpty()) builder.header("Authorization", Credentials.basic(user, password))
        cookies?.let { builder.header("Cookie", it) }
        val response = client.newCall(builder.build()).execute()
        if (!response.isSuccessful) {
            response.close()
            throw IOException("HTTP ${response.code}")
        }
        return response
    }

    private fun query(text: String): JSONObject {
        val body = JSONObject().put("query", text).toString().toRequestBody("application/json".toMediaType())
        val json = request("/api/graphql", body).use { JSONObject(it.body!!.string()) }
        if (json.has("errors")) {
            val reason = json.optJSONArray("errors")?.optJSONObject(0)?.optString("message").orEmpty()
            if (reason.contains("Source not installed", ignoreCase = true)) throw SourceUnavailable()
            throw IOException("GraphQL request failed")
        }
        return json.getJSONObject("data")
    }

    fun chapters(id: Int): List<Issue> {
        val book = query("{ manga(id:$id) { title chapters { nodes { id name sourceOrder } } } }").getJSONObject("manga")
        val nodes = book.getJSONObject("chapters").getJSONArray("nodes")
        return List(nodes.length()) { i ->
            val node = nodes.getJSONObject(i)
            Issue(node.getInt("id"), book.getString("title"), node.getString("name"), node.getInt("sourceOrder"))
        }.sortedBy { it.order }
    }

    fun dir(id: Int) = File(root, id.toString())
    fun list(): List<Issue> = root.listFiles().orEmpty().mapNotNull { folder ->
        val id = folder.name.toIntOrNull() ?: return@mapNotNull null
        runCatching {
            val meta = JSONObject(File(folder, "info.json").readText())
            Issue(id, meta.getString("title"), meta.getString("name"), meta.getInt("order"), meta.getInt("count"))
        }.getOrNull()
    }.sortedWith(compareBy({ it.title }, { it.order }))

    fun save(issue: Issue, report: (String) -> Unit) {
        if (dir(issue.id).exists()) return
        val pages = query("mutation { fetchChapterPages(input:{chapterId:${issue.id}}) { pages } }")
            .getJSONObject("fetchChapterPages").getJSONArray("pages")
        require(pages.length() > 0) { "Empty chapter" }
        OfflineRules.publish(dir(issue.id)) { temp ->
            for (i in 0 until pages.length()) {
                report("${issue.name} · ${i+1}/${pages.length()}")
                val path = pages.getString(i)
                require(path.startsWith("/api/v1/manga/"))
                val image = File(temp, "$i")
                // A slow VPN can time out mid-page. Retry only the image GET, truncating the partial file.
                fun downloadPage() {
                    request(path).use { response ->
                        val stream = response.body ?: throw IOException("Empty image")
                        image.outputStream().use { stream.byteStream().copyTo(it) }
                    }
                }
                try {
                    downloadPage()
                } catch (e: java.io.InterruptedIOException) {
                    if (Thread.currentThread().isInterrupted) throw e
                    downloadPage()
                }
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(image.path, options)
                check(options.outWidth > 0 && options.outHeight > 0) { "Invalid image at index $i" }
            }
            File(temp, "info.json").writeText(JSONObject().put("title", issue.title).put("name", issue.name)
                .put("order", issue.order).put("count", pages.length()).toString())
        }
    }

    fun page(id: Int) = progress.getInt("page$id", 0)
    fun pending(id: Int) = progress.contains("pending$id")
    fun mark(issue: Issue, index: Int) = synchronized(progress) {
        val prior = progress.getInt("max${issue.id}", -1)
        val edit = progress.edit().putInt("page${issue.id}", index)
        if (index > prior) edit.putInt("max${issue.id}", index).putInt("pending${issue.id}", index)
        edit.apply()
    }

    fun syncLater(finished: (() -> Unit)? = null) {
        sync.execute {
            try {
                for ((key, value) in progress.all) {
                    if (!key.startsWith("pending") || value !is Int) continue
                    val id = key.removePrefix("pending").toInt()
                    val remote = query("{ chapter(id:$id) { isRead lastPageRead pageCount } }").getJSONObject("chapter")
                    val complete = remote.getInt("pageCount") == value + 1
                    check(remote.getInt("pageCount") > value)
                    if (OfflineRules.shouldUpload(value, remote.getInt("lastPageRead"), remote.getBoolean("isRead"), remote.getInt("pageCount"))) {
                        val flag = if (complete) ",isRead:true" else ""
                        query("mutation { updateChapter(input:{id:$id,patch:{lastPageRead:$value$flag}}) { chapter { id } } }")
                            .getJSONObject("updateChapter").getJSONObject("chapter")
                    }
                    synchronized(progress) {
                        if (progress.getInt(key, -1) == value) progress.edit().remove(key).apply()
                    }
                }
            } catch (_: Exception) { /* Retry when the next connection succeeds. */ }
            finally { finished?.invoke() }
        }
    }
}
