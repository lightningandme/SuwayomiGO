package com.suwayomi.go

import android.content.Context
import android.content.res.Configuration
import android.webkit.WebView
import java.util.Locale

/** Observe the WebUI choice without changing the WebView or the app locale. */
internal object OfflineLanguage {
    fun localized(base: Context): Context {
        val prefs = base.getSharedPreferences("AppConfig", Context.MODE_PRIVATE)
        val tag = prefs.getString("offline_language_" + prefs.getString("url", ""), null) ?: return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(tag))
        return base.createConfigurationContext(config)
    }

    fun read(view: WebView, then: () -> Unit) {
        val prefs = view.context.getSharedPreferences("AppConfig", Context.MODE_PRIVATE)
        val url = prefs.getString("url", "").orEmpty()
        if (url.isBlank() || view.url?.startsWith(url) != true) return then()
        view.evaluateJavascript("""
            (function(){
                try {
                    var key = 'i18n:selected-language';
                    var raw = localStorage.getItem('suwayomi_webui__' + key)
                        || localStorage.getItem('suwayomi_webui_/_' + key)
                        || localStorage.getItem(key) || localStorage.getItem('i18nextLng');
                    if (raw) return raw.replace(/"/g,'');
                } catch(e) {}
                return document.documentElement.lang || '';
            })()
        """.trimIndent()) { result ->
            val code = result.orEmpty().trim('"').lowercase(Locale.ROOT)
            val tag = when (code.substringBefore('-')) {
                "zh" -> if (code.contains("hant") || code.endsWith("tw") || code.endsWith("hk")) "zh-TW" else "zh-CN"
                "ja" -> "ja"
                "en" -> "en"
                "" -> null
                else -> "en"
            }
            if (tag != null) prefs.edit().putString("offline_language_$url", tag).apply()
            then()
        }
    }
}
