package com.example.captions

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings

data class DetectedAppInfo(
    val packageName: String,
    val displayName: String
) {
    companion object {
        val UNKNOWN = DetectedAppInfo(packageName = "", displayName = "Media Audio")
    }
}

/**
 * Optionally resolves the foreground app name via UsageStatsManager (when the user
 * grants Usage Access in Settings) without requiring QUERY_ALL_PACKAGES or Accessibility.
 */
object ForegroundAppDetector {

    private val KNOWN_APPS = mapOf(
        "com.google.android.youtube" to "YouTube",
        "com.google.android.apps.youtube.music" to "YT Music",
        "org.telegram.messenger" to "Telegram",
        "org.telegram.messenger.web" to "Telegram",
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "com.instagram.android" to "Instagram",
        "com.zhiliaoapp.musically" to "TikTok",
        "com.ss.android.ugc.trill" to "TikTok",
        "com.facebook.katana" to "Facebook",
        "com.facebook.orca" to "Messenger",
        "com.twitter.android" to "X",
        "com.spotify.music" to "Spotify",
        "com.netflix.mediaclient" to "Netflix",
        "com.android.chrome" to "Chrome",
        "org.mozilla.firefox" to "Firefox",
        "com.discord" to "Discord",
        "com.snapchat.android" to "Snapchat",
        "com.reddit.frontpage" to "Reddit",
        "com.viber.voip" to "Viber",
        "jp.naver.line.android" to "LINE"
    )

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun openUsageAccessSettingsIntent(): Intent {
        return Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun detectCurrentApp(context: Context, ownPackage: String = context.packageName): DetectedAppInfo {
        if (!hasUsageAccess(context)) return DetectedAppInfo.UNKNOWN
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return DetectedAppInfo.UNKNOWN

        val now = System.currentTimeMillis()
        val windowStart = now - 60_000L
        val events = runCatching { usm.queryEvents(windowStart, now) }.getOrNull()
            ?: return DetectedAppInfo.UNKNOWN

        var latestPkg: String? = null
        var latestTime = 0L
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isForeground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            if (isForeground && event.timeStamp >= latestTime) {
                val pkg = event.packageName
                if (!pkg.isNullOrBlank() && pkg != ownPackage && pkg != "com.android.systemui") {
                    latestPkg = pkg
                    latestTime = event.timeStamp
                }
            }
        }

        val resolvedPkg = latestPkg ?: return DetectedAppInfo.UNKNOWN
        val label = resolveFriendlyName(context, resolvedPkg)
        return DetectedAppInfo(packageName = resolvedPkg, displayName = label)
    }

    fun resolveFriendlyName(context: Context?, packageName: String): String {
        KNOWN_APPS[packageName]?.let { return it }
        if (context != null) {
            runCatching {
                val pm = context.packageManager
                val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(packageName, 0)
                }
                val label = pm.getApplicationLabel(appInfo).toString().trim()
                if (label.isNotEmpty() && !label.contains('.')) return label
            }
        }
        return formatPackageFallback(packageName)
    }

    fun formatPackageFallback(packageName: String): String {
        if (packageName.isBlank()) return DetectedAppInfo.UNKNOWN.displayName
        val ignored = setOf("com", "org", "net", "io", "app", "apps", "android", "google", "messenger", "mobile", "client")
        val parts = packageName.split('.').filter { it.isNotBlank() }
        val candidate = parts.lastOrNull { it.lowercase() !in ignored } ?: parts.lastOrNull() ?: return "Media Audio"
        return candidate.replaceFirstChar { it.uppercase() }
    }
}
