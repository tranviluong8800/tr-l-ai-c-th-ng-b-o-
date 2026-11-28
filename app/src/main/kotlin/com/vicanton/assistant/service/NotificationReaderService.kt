package com.vicanton.assistant.service

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.vicanton.assistant.ViCantonApp
import java.util.concurrent.ConcurrentHashMap

class NotificationReaderService : NotificationListenerService() {

    private val recentSignatures = ConcurrentHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = ViCantonApp.instance
        val prefs = app.prefs

        if (!prefs.readerEnabled.value) return
        if (sbn.packageName == packageName) return
        if (sbn.isOngoing) return

        val allowed = prefs.selectedPackages.value
        if (allowed.isNotEmpty() && !allowed.contains(sbn.packageName)) return

        if (app.ttsEngine.isDoNotDisturbActive()) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val combined = listOf(title, text).filter { it.isNotEmpty() }.joinToString(": ").trim()
        if (combined.isEmpty()) return

        val now = System.currentTimeMillis()
        val sig = "${sbn.packageName}|$combined"
        val prevTime = recentSignatures[sig]
        if (prevTime != null && now - prevTime < 10_000L) return
        recentSignatures[sig] = now

        val appName = resolveAppName(sbn.packageName)
        prefs.addReadNotification(appName, sbn.packageName, combined)
        app.ttsEngine.speakNotification("$appName: $combined")
    }

    private fun resolveAppName(pkg: String): String {
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }
}
