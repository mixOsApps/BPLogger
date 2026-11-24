package com.bplogger.app.update

import java.util.Locale

/** What to do with the feed's answer, given the verified file already on disk (if any). */
enum class UpdateAction { NONE, OFFER_DOWNLOAD, OFFER_INSTALL, DISCARD_READY_THEN_OFFER_DOWNLOAD }

/** How to treat the server's answer to a (possibly ranged) APK request. */
enum class ResumePlan { APPEND, RESTART, RESTART_ONCE }

/** The updater's rules, free of Android so they can be unit tested. */
object UpdateLogic {

    fun decide(feedCode: Int?, installedCode: Int, readyCode: Int?): UpdateAction {
        if (feedCode == null || feedCode <= installedCode) return UpdateAction.NONE
        val ready = readyCode?.takeIf { it > installedCode } ?: return UpdateAction.OFFER_DOWNLOAD
        return if (feedCode <= ready) UpdateAction.OFFER_INSTALL else UpdateAction.DISCARD_READY_THEN_OFFER_DOWNLOAD
    }

    fun resumePlan(partLength: Long, httpCode: Int): ResumePlan = when {
        httpCode == 416 -> ResumePlan.RESTART_ONCE
        httpCode == 206 && partLength > 0 -> ResumePlan.APPEND
        else -> ResumePlan.RESTART
    }

    /** Loopback http, for the drills' test feed (adb reverse). Callers allow it only when a test feed is set. */
    fun isLocalTestUrl(scheme: String, host: String): Boolean =
        scheme == "http" && (host == "localhost" || host == "127.0.0.1")

    private val GITHUB_HOSTS = listOf("github.com", "githubusercontent.com")

    /**
     * https only, and the host is github.com / githubusercontent.com or a subdomain. Loopback http
     * only when [testFeedSet] (a build made with -PupdateTestFeed); published APKs never have it.
     */
    fun isTrustedApkUrl(scheme: String, host: String, testFeedSet: Boolean): Boolean =
        (scheme == "https" && GITHUB_HOSTS.any { host == it || host.endsWith(".$it") }) ||
            (testFeedSet && isLocalTestUrl(scheme, host))

    /** 0 to 100, or -1 while the total size is unknown. */
    fun percent(done: Long, total: Long): Int =
        if (total <= 0) -1 else ((done * 100) / total).toInt().coerceIn(0, 100)

    fun megabytes(bytes: Long): String = String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0))
}
