package com.suwayomi.go

import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.activity.addCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import android.graphics.Color
import android.os.Bundle
import android.text.format.Formatter
import android.view.*
import android.webkit.*
import android.widget.*
import java.io.File
import java.util.concurrent.Executors

class OfflineActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(OfflineLanguage.localized(newBase))
    }
    private fun label(id: Int) = getString(id)

    private lateinit var store: OfflineStore
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var list: ListView
    private var reading: Issue? = null
    private var current = 0
    private var browser: WebView? = null
    private val queries = Executors.newSingleThreadExecutor()
    private val dp get() = resources.displayMetrics.density
    private fun size(n: Int) = (n * dp).toInt()
    private fun button(label: String, action: () -> Unit) = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        setPadding(size(6), 0, size(6), 0)
        minHeight = size(48)
        text = label
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        setOnClickListener { action() }
    }
    private fun actionRow() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, size(4), 0, size(4))
    }
    private fun LinearLayout.action(view: View, weight: Float = 1f) {
        addView(view, LinearLayout.LayoutParams(0, -2, weight).apply {
            if (childCount > 0) marginStart = size(8)
        })
    }
    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun ui(action: () -> Unit) = runOnUiThread { if (!isFinishing && !isDestroyed) action() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val light = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK !=
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        window.statusBarColor = Color.TRANSPARENT
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = light
        store = OfflineStore(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left + size(12), bars.top + size(8), bars.right + size(12), bars.bottom + size(4))
                insets
            }
        }
        setContentView(root)
        onBackPressedDispatcher.addCallback(this) {
            if (reading != null) leaveReader() else finish()
        }
        shelf()
        val id = state?.getInt("issue") ?: 0
        store.list().find { it.id == id }?.let { open(it) }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        reading?.let { out.putInt("issue", it.id) }
    }

    private fun shelf() {
        reading = null
        root.removeAllViews()
        browser?.destroy()
        browser = null
        root.addView(TextView(this).apply {
            text = label(R.string.offline_title)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall)
            setPadding(size(6), size(6), 0, size(6))
        })
        val tools = actionRow()
        tools.action(button(label(R.string.offline_back)) { finish() })
        val canDownload = store.mangaId(intent.getStringExtra("url")) != null
        if (canDownload) tools.action(button(label(R.string.offline_choose)) { choose() }, 1.5f)
        tools.action(button(label(R.string.offline_sync)) {
            status.text = label(R.string.offline_syncing)
            store.syncLater { ui {
                if (reading == null) refresh()
                message(if (store.list().any { store.pending(it.id) }) label(R.string.offline_retry) else label(R.string.offline_done))
            } }
        })
        root.addView(tools)
        status = TextView(this).apply { setPadding(size(8),size(8),size(8),size(12)) }
        root.addView(status)
        list = ListView(this)
        root.addView(list, LinearLayout.LayoutParams(-1,0,1f))
        refresh()
    }

    private val poll = object : Runnable {
        override fun run() {
            if (reading != null || isDestroyed || isFinishing) return
            if (!OfflineStore.busy) { refresh(); return }
            status.text = OfflineStore.status
            root.postDelayed(this, 800)
        }
    }
    private fun refresh() {
        root.removeCallbacks(poll)
        if (OfflineStore.busy) root.postDelayed(poll, 800)
        val issues = store.list()
        val total = issues.sumOf { store.dir(it.id).walkTopDown().filter { f -> f.isFile }.sumOf { f -> f.length() } }
        val usage = Formatter.formatFileSize(this, total)
        val hint = if (issues.isEmpty()) label(R.string.offline_empty) else label(R.string.offline_hint)
        status.text = "${getString(R.string.offline_summary, issues.size, usage)}\n$hint\n${OfflineStore.status}".trim()
        val rows = issues.map {
            val flag = if (store.pending(it.id)) "  ·  ${label(R.string.offline_pending)}" else ""
            "${it.title}\n${it.name}   ${store.page(it.id)+1}/${it.count}$flag"
        }
        list.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, rows) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val item = super.getView(position, convertView, parent) as TextView
                item.setPadding(size(8), size(12), size(8), size(12))
                item.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                return item
            }
        }
        list.setOnItemClickListener { _,_,i,_ -> open(issues[i]) }
        list.setOnItemLongClickListener { _,_,i,_ ->
            val issue = issues[i]
            MaterialAlertDialogBuilder(this).setTitle(label(R.string.offline_remove))
                .setMessage("${issue.title} · ${issue.name}\n${label(R.string.offline_keep)}")
                .setPositiveButton(label(R.string.offline_del)) { _,_ ->
                    if (!store.dir(issue.id).deleteRecursively()) message(label(R.string.offline_failed_delete))
                    refresh()
                }.setNegativeButton(label(R.string.offline_cancel), null).show()
            true
        }
    }

    private fun choose() {
        if (OfflineStore.busy) return message(label(R.string.offline_busy))
        val id = store.mangaId(intent.getStringExtra("url"))
            ?: return message(label(R.string.offline_empty))
        status.text = label(R.string.offline_loading)
        queries.execute {
            try {
                val issues = store.chapters(id).filterNot { store.dir(it.id).exists() }
                ui {
                    if (reading != null) return@ui
                    refresh()
                    if (issues.isEmpty()) return@ui message(label(R.string.offline_none))
                    val selected = BooleanArray(issues.size)
                    MaterialAlertDialogBuilder(this).setTitle(issues.first().title)
                        .setMultiChoiceItems(issues.map { it.name }.toTypedArray(), selected) { _, i, on -> selected[i] = on }
                        .setNegativeButton(label(R.string.offline_cancel),null)
                        .setNeutralButton(label(R.string.offline_all),null)
                        .setPositiveButton(label(R.string.offline_save)) { _,_ ->
                            val items = issues.filterIndexed { i,_ -> selected[i] }
                            if (items.isNotEmpty()) download(items)
                        }.show().also { dialog ->
                            dialog.getButton(-3).setOnClickListener {
                                val on = selected.any { !it }
                                dialog.getButton(-3).setText(if (on) R.string.offline_clear else R.string.offline_all)
                                selected.indices.forEach { selected[it] = on; dialog.listView.setItemChecked(it,on) }
                            }
                        }
                }
            } catch (e: Exception) {
                ui { if (reading == null) refresh(); message(label(R.string.offline_error)) }
            }
        }
    }

    private fun download(items: List<Issue>) {
        if (OfflineStore.busy) return
        OfflineStore.busy = true
        OfflineStore.downloads.execute {
            var failed = 0
            try {
                items.forEachIndexed { i, issue ->
                    try {
                        store.save(issue) { page ->
                            OfflineStore.status = getString(R.string.offline_saving, i+1, items.size, page)
                            ui { if (reading == null) status.text = OfflineStore.status }
                        }
                    } catch (e: Exception) {
                        failed++
                    }
                }
            } finally {
                OfflineStore.status = ""
                OfflineStore.busy = false
                ui { message(getString(R.string.offline_result, items.size-failed, failed)) }
                ui { if (reading == null) refresh() }
            }
        }
    }

    private fun open(issue: Issue) {
        reading = issue
        root.removeAllViews()
        status = TextView(this).apply { gravity = Gravity.CENTER; maxLines = 2 }
        root.addView(status,-1,size(54))
        val folder = store.dir(issue.id)
        val viewer = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.apply {
                javaScriptEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                builtInZoomControls = true
                displayZoomControls = false
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                    val uri = request.url
                    val index = uri.lastPathSegment?.toIntOrNull()
                    val file = if (uri.host == "reader.invalid" && index != null && index in 0 until issue.count)
                        File(folder, index.toString()) else null
                    val input = runCatching { file?.inputStream()?.buffered() }.getOrNull()
                    val mime = input?.let { java.net.URLConnection.guessContentTypeFromStream(it) }
                    return WebResourceResponse(mime ?: "image/webp", null, input)
                }
            }
        }
        browser = viewer
        root.addView(viewer, LinearLayout.LayoutParams(-1,0,1f))
        val bar = actionRow()
        bar.action(button(label(R.string.offline_shelf)) { leaveReader() })
        bar.action(button(label(R.string.offline_prev)) { turn(current-1) })
        bar.action(button(label(R.string.offline_next)) { turn(current+1) })
        root.addView(bar)
        turn(store.page(issue.id).coerceIn(0, issue.count-1))
    }

    private fun turn(index: Int) {
        val issue = reading ?: return
        if (index !in 0 until issue.count) return message(if (index < 0) label(R.string.offline_first) else label(R.string.offline_last))
        current = index
        status.text = "${issue.title} · ${issue.name}\n${index+1} / ${issue.count}"
        browser?.loadDataWithBaseURL("https://reader.invalid/",
            """<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=5">
            <body style="margin:0;background:black;color:white;display:flex;min-height:100vh">
            <img style="width:100%;height:auto;margin:auto" src="/$index" alt="${label(R.string.offline_image)}"></body>""",
            "text/html", "UTF-8", null)
        store.mark(issue,index)
    }

    private fun leaveReader() {
        shelf()
        store.syncLater { ui { if (reading == null) refresh() } }
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (reading != null && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
            if (event.repeatCount == 0) {
                val target = current + if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1
                val flash = getSharedPreferences("AppConfig", MODE_PRIVATE).getBoolean("volume_paging", true)
                if (flash && target in 0 until (reading?.count ?: 0)) {
                    val mask = View(this).apply { setBackgroundColor(Color.WHITE) }
                    addContentView(mask, ViewGroup.LayoutParams(-1, -1))
                    mask.postDelayed({ (mask.parent as? ViewGroup)?.removeView(mask) }, 100)
                }
                turn(target)
            }
            return true
        }
        return super.onKeyDown(keyCode,event)
    }
    override fun onDestroy() {
        root.removeCallbacks(poll)
        queries.shutdownNow()
        root.removeAllViews()
        browser?.destroy()
        super.onDestroy()
    }
}
