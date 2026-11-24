package com.bplogger.app.update

import org.json.JSONObject
import java.net.URI

/** One entry of `version.json` on the public releases repo. */
data class VersionInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val releaseNotes: String = "",
    val forceUpdate: Boolean = false
)

/** Null when the text isn't a JSON object with the three required fields. */
fun parseVersionInfo(json: String): VersionInfo? = try {
    val obj = JSONObject(json)
    VersionInfo(
        versionCode = obj.getInt("versionCode"),
        versionName = obj.getString("versionName"),
        apkUrl = obj.getString("apkUrl"),
        releaseNotes = obj.optString("releaseNotes", ""),
        forceUpdate = obj.optBoolean("forceUpdate", false)
    )
} catch (e: Exception) {
    null
}

/** Only a build made with -PupdateTestFeed (the update drills) also accepts loopback http. */
fun isAllowedApkUrl(url: String): Boolean = try {
    val uri = URI(url)
    UpdateLogic.isTrustedApkUrl(
        uri.scheme.orEmpty(), uri.host.orEmpty(), com.bplogger.app.BuildConfig.UPDATE_FEED_URL.isNotEmpty()
    )
} catch (e: Exception) {
    false
}
