package com.tubetax.app

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Spots YouTube open in a web browser by reading the browser's address bar.
 * Time spent there counts toward the same daily allowance as the app,
 * and once the allowance is used up the browser gets covered too.
 */
object Browser {

    /** Browser package → view ids of its address bar. */
    private val URL_BARS: Map<String, List<String>> = mapOf(
        "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
        "com.chrome.beta" to listOf("com.chrome.beta:id/url_bar"),
        "com.chrome.dev" to listOf("com.chrome.dev:id/url_bar"),
        "com.chrome.canary" to listOf("com.chrome.canary:id/url_bar"),
        "com.brave.browser" to listOf("com.brave.browser:id/url_bar"),
        "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
        "com.kiwibrowser.browser" to listOf("com.kiwibrowser.browser:id/url_bar"),
        "com.vivaldi.browser" to listOf("com.vivaldi.browser:id/url_bar"),
        "com.sec.android.app.sbrowser" to listOf(
            "com.sec.android.app.sbrowser:id/location_bar_edit_text",
            "com.sec.android.app.sbrowser:id/custom_tab_toolbar_url_bar_text",
        ),
        "org.mozilla.firefox" to listOf(
            "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
            "org.mozilla.firefox:id/url_bar_title",
        ),
        "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
        "com.mi.globalbrowser" to listOf("com.mi.globalbrowser:id/url"),
        "com.duckduckgo.mobile.android" to listOf("com.duckduckgo.mobile.android:id/omnibarTextInput"),
    )

    private val YT_HOSTS = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")

    fun isBrowser(pkg: String) = pkg in URL_BARS

    /** Address-bar text, or null if the bar isn't on screen (e.g. fullscreen video). */
    fun addressBarText(root: AccessibilityNodeInfo, pkg: String): String? {
        for (id in URL_BARS[pkg].orEmpty()) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            val text = nodes.firstNotNullOfOrNull { it.text?.toString()?.takeIf { t -> t.isNotBlank() } }
            if (text != null) return text
        }
        return null
    }

    /** True for youtube.com, m.youtube.com, music.youtube.com, youtu.be… but not "google.com/search?q=youtube.com". */
    fun isYoutubeUrl(raw: String): Boolean {
        var t = raw.trim().lowercase()
        t = t.substringAfter("://", t)
        val host = t.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        if (host.isEmpty() || host.contains(' ')) return false
        return YT_HOSTS.any { host == it || host.endsWith(".$it") }
    }
}
