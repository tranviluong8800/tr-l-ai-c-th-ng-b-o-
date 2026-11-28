package com.vicanton.assistant.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.vicanton.assistant.data.AppPrefs
import java.text.Normalizer
import java.util.Locale

sealed interface CommandResult {
    data class Executed(val spokenFeedback: String) : CommandResult
    data class NeedsAi(val query: String) : CommandResult
}

class VoiceCommandRouter(
    private val context: Context,
    private val prefs: AppPrefs
) {

    fun isAnswerCallCommand(rawText: String): Boolean {
        val norm = normalize(rawText)
        return norm.contains("bat may") ||
            norm.contains("nghe may") ||
            norm.contains("tra loi cuoc goi") ||
            norm.contains("nhan cuoc goi")
    }

    fun answerIncomingCall(): CommandResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val hasPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ANSWER_PHONE_CALLS
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPerm) {
                return CommandResult.Executed("Chưa có quyền trả lời cuộc gọi.")
            }
            return try {
                val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                @Suppress("DEPRECATION")
                telecom.acceptRingingCall()
                if (prefs.autoSpeakerOnCall.value) {
                    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = true
                }
                CommandResult.Executed("Đã bắt máy.")
            } catch (e: Exception) {
                CommandResult.Executed("Không thể bắt máy: ${e.message ?: "lỗi hệ thống"}")
            }
        }
        return CommandResult.Executed("Phiên bản Android không hỗ trợ tự bắt máy.")
    }

    fun route(rawText: String): CommandResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return CommandResult.NeedsAi("")

        val norm = normalize(trimmed)

        if (isAnswerCallCommand(trimmed)) {
            return answerIncomingCall()
        }

        if (norm.startsWith("mo bai hat ") || norm.startsWith("mo youtube ") || norm.startsWith("phat bai hat ")) {
            val keyword = trimmed
                .replaceFirst(Regex("^(mở bài hát|mo bai hat|mở youtube|mo youtube|phát bài hát|phat bai hat)\\s+", RegexOption.IGNORE_CASE), "")
                .trim()
            if (keyword.isNotEmpty()) {
                openYouTubeSearch(keyword)
                return CommandResult.Executed("Đang mở YouTube tìm $keyword")
            }
        }

        if (norm.startsWith("mo ")) {
            val appQuery = trimmed.replaceFirst(Regex("^(mở|mo)\\s+", RegexOption.IGNORE_CASE), "").trim()
            if (appQuery.isNotEmpty()) {
                val openedLabel = openInstalledAppByName(appQuery)
                if (openedLabel != null) {
                    return CommandResult.Executed("Đang mở $openedLabel")
                }
                openYouTubeSearch(appQuery)
                return CommandResult.Executed("Đang tìm $appQuery trên YouTube")
            }
        }

        return CommandResult.NeedsAi(trimmed)
    }

    private fun openYouTubeSearch(query: String) {
        val intent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(webIntent)
        }
    }

    @SuppressLint("QueryPermissionsNeeded")
    private fun openInstalledAppByName(query: String): String? {
        val targetNorm = normalize(query)
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        @Suppress("DEPRECATION")
        val candidates = pm.queryIntentActivities(mainIntent, 0)
        val match = candidates.firstOrNull { ri ->
            val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty()
            val pkg = ri.activityInfo?.packageName.orEmpty()
            normalize(label).contains(targetNorm) || normalize(pkg).contains(targetNorm)
        } ?: return null

        val launchIntent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return null
        return try {
            context.startActivity(launchIntent)
            match.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { query }
        } catch (_: Exception) {
            null
        }
    }

    private fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
