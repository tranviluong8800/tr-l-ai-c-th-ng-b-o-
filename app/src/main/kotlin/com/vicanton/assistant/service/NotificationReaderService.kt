package com.vicanton.assistant.service

import android.app.Notification
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.vicanton.assistant.ViCantonApp

class NotificationReaderService : NotificationListenerService() {

    private val recentFingerprints = LinkedHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        val app = applicationContext as? ViCantonApp ?: return
        val prefs = app.prefs

        if (!prefs.readerEnabled.value) return
        if (item.packageName == packageName) return

        val selected = prefs.selectedPackages.value
        if (selected.isNotEmpty() && item.packageName !in selected) return

        val notification = item.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (
            extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras?.getCharSequence(Notification.EXTRA_TEXT)
            )?.toString()?.trim().orEmpty()

        val combined = listOf(title, text).filter { it.isNotEmpty() }.joinToString(": ")
        if (combined.isBlank()) return

        val replaced = applyReplacementDict(combined, prefs.replacementDict.value)
        val appLabel = resolveAppLabel(item.packageName)

        if (isDuplicateWithinWindow(appLabel, replaced, windowMs = 10_000L)) return

        prefs.addReadNotification(appLabel, replaced)
        app.ttsEngine.speakNotification(appLabel, replaced)
    }

    private fun applyReplacementDict(source: String, dict: Map<String, String>): String {
        var result = source
        for ((key, value) in dict) {
            if (key.isNotEmpty()) {
                result = result.replace(key, value, ignoreCase = true)
            }
        }
        return result
    }

    private fun resolveAppLabel(packageName: String): String {
        return try {
            val pm = packageManager
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(appInfo)?.toString()?.trim().orEmpty().ifEmpty { packageName }
        } catch (_: Exception) {
            packageName
        }
    }

    private fun isDuplicateWithinWindow(appLabel: String, content: String, windowMs: Long): Boolean {
        val now = System.currentTimeMillis()
        val key = "$appLabel|$content"

        val iterator = recentFingerprints.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value > windowMs) {
                iterator.remove()
            }
        }

        val lastTime = recentFingerprints[key]
        if (lastTime != null && now - lastTime <= windowMs) {
            return true
        }
        recentFingerprints[key] = now
        return false
    }
}
