package com.vicanton.assistant.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.telecom.TelecomManager
import com.vicanton.assistant.data.AppPrefs
import java.text.Normalizer
import java.util.Locale

sealed class CommandResult {
    data class Executed(val spokenFeedback: String) : CommandResult()
    data class NeedsAi(val query: String) : CommandResult()
}

class VoiceCommandRouter(
    private val context: Context,
    private val prefs: AppPrefs
) {
    fun route(rawUtterance: String): CommandResult {
        val trimmed = rawUtterance.trim()
        if (trimmed.isEmpty()) return CommandResult.Executed("Tôi chưa nghe rõ lệnh.")

        val norm = foldAccents(trimmed.lowercase(Locale("vi", "VN")))

        val ytQuery = extractYouTubeQuery(trimmed, norm)
        if (ytQuery != null) {
            openYouTubeSearch(ytQuery)
            return CommandResult.Executed("Đang mở YouTube tìm $ytQuery")
        }

        val appTarget = extractAppTarget(trimmed, norm)
        if (appTarget != null) {
            val openedApp = openInstalledAppByName(appTarget)
            return if (openedApp != null) {
                CommandResult.Executed("Đang mở $openedApp")
            } else {
                CommandResult.Executed("Không tìm thấy ứng dụng $appTarget trên máy")
            }
        }

        return CommandResult.NeedsAi(trimmed)
    }

    fun isAnswerCallCommand(rawUtterance: String): Boolean {
        val norm = foldAccents(rawUtterance.lowercase(Locale("vi", "VN")))
        return norm.contains("bat may") ||
            norm.contains("nghe may") ||
            norm.contains("tra loi") ||
            norm.contains("nhac may")
    }

    @SuppressLint("MissingPermission")
    fun acceptIncomingCall(): Boolean {
        return try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            telecom.acceptRingingCall()
            if (prefs.autoSpeakerOnCall.value) {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audio.mode = AudioManager.MODE_IN_CALL
                @Suppress("DEPRECATION")
                audio.isSpeakerphoneOn = true
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun extractYouTubeQuery(original: String, norm: String): String? {
        val prefixesNorm = listOf(
            "mo bai hat ",
            "phat bai hat ",
            "mo youtube ",
            "tim tren youtube ",
            "mo nhac "
        )
        for (p in prefixesNorm) {
            val idx = norm.indexOf(p)
            if (idx >= 0) {
                val startIdx = (idx + p.length).coerceAtMost(original.length)
                val q = original.substring(startIdx).trim()
                if (q.isNotEmpty()) return q
            }
        }
        return null
    }

    private fun openYouTubeSearch(query: String) {
        val uri = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
        val ytIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(ytIntent)
        } catch (_: Exception) {
            val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }

    private fun extractAppTarget(original: String, norm: String): String? {
        val prefixes = listOf("mo ung dung ", "mo app ", "mo ")
        for (p in prefixes) {
            if (norm.startsWith(p) && original.length > p.length) {
                return original.substring(p.length).trim()
            }
        }
        return null
    }

    private fun openInstalledAppByName(targetName: String): String? {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        @Suppress("DEPRECATION")
        val resolveList = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val normTarget = foldAccents(targetName.lowercase(Locale("vi", "VN")))

        val bestMatch = resolveList.mapNotNull { info ->
            val label = info.loadLabel(pm)?.toString() ?: return@mapNotNull null
            val normLabel = foldAccents(label.lowercase(Locale("vi", "VN")))
            val score = when {
                normLabel == normTarget -> 100
                normLabel.contains(normTarget) -> 80
                normTarget.contains(normLabel) -> 70
                else -> 0
            }
            if (score > 0) Triple(info.activityInfo.packageName, label, score) else null
        }.maxByOrNull { it.third } ?: return null

        val launchIntent = pm.getLaunchIntentForPackage(bestMatch.first)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return null

        context.startActivity(launchIntent)
        return bestMatch.second
    }

    private fun foldAccents(input: String): String {
        val replacedĐ = input.replace("đ", "
                                      
