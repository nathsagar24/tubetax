package com.tubetax.app

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Recognises screens that would remove or neuter TubeTax: the uninstall dialog, its App info page
 * (Uninstall / Force stop / Clear storage), the device-admin page, the accessibility page for the guard,
 * and the usage-access page. It reads on-screen text, so it is a heuristic tuned for English system UI.
 */
object Tamper {

    private val WATCHED_PACKAGE_HINTS = listOf(
        "settings", "packageinstaller", "permissioncontroller", "securitycenter", "safecenter",
    )

    private const val APP_NAME = "tubetax"
    private const val GUARD_NAME = "tubetax youtube guard"

    private val ALWAYS = listOf(
        "uninstall", "force stop", "clear storage", "clear data", "delete app",
        "use tubetax", "stop tubetax",
    )
    private val ADMIN = listOf("device admin", "admin app", "deactivate")
    private val USAGE = listOf("usage access", "usage data access", "permit usage", "usage tracking")

    fun isWatchedPackage(pkg: String) = WATCHED_PACKAGE_HINTS.any { pkg.contains(it) }

    fun screenText(root: AccessibilityNodeInfo, maxNodes: Int = 600): String {
        val sb = StringBuilder()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < maxNodes) {
            val n = queue.removeFirst()
            seen++
            n.text?.let { sb.append(it).append('\n') }
            n.contentDescription?.let { sb.append(it).append('\n') }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return sb.toString().lowercase()
    }

    /**
     * @param adminActive  if TubeTax isn't a device admin yet, admin screens are the setup flow, not tampering.
     * @param usageGranted if usage access isn't granted yet, the usage-access screen is the setup flow.
     */
    fun looksLikeTampering(text: String, adminActive: Boolean, usageGranted: Boolean): Boolean {
        if (!text.contains(APP_NAME)) return false
        val adminScreen = ADMIN.any { text.contains(it) }
        if (adminScreen && !adminActive) return false
        val usageScreen = USAGE.any { text.contains(it) }
        if (usageScreen && !usageGranted) return false
        return adminScreen || usageScreen || text.contains(GUARD_NAME) || ALWAYS.any { text.contains(it) }
    }
}
