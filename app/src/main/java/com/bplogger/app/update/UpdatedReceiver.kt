package com.bplogger.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Runs in the new version right after an update was installed: tells the owner it worked and tidies up. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val ready = UpdateFiles.readyInfo(context) ?: return
        if (ready.versionCode != UpdateFiles.installedVersionCode(context)) return
        UpdateNotifications.updated(context, ready.versionName)
        UpdateFiles.setJustUpdatedName(context, ready.versionName)
        UpdateFiles.clearReady(context)
        UpdateFiles.cleanApks(context, keepCode = null)
    }
}
