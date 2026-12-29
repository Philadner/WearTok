package me.uk.phi.weartok.phone

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

/** A user-tapped phone notification. Never launch an activity from the watch message itself. */
internal object VideoHandoff {
    private const val CHANNEL = "weartok.links"
    private const val LATEST_VIDEO = 7401
    private val route = Regex(
        "/weartok/open/v1/([0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12})"
    )
    private val tiktok = Regex(
        """https://www\.tiktok\.com/@[A-Za-z0-9_.]{1,32}/video/[0-9]{15,20}"""
    )
    private val short = Regex(
        """https://(?:(?:vm|vt)\.tiktok\.com/|www\.tiktok\.com/t/)[A-Za-z0-9_-]{4,64}/?"""
    )

    fun idFor(path: String) = route.matchEntire(path)?.groupValues?.get(1)

    data class Video(val platform: String, val url: String)

    fun parse(payload: ByteArray): Video? {
        if (payload.size !in 1..160) return null
        val url = payload.toString(Charsets.UTF_8)
        return when {
            tiktok.matches(url) || short.matches(url) -> Video("TikTok", url)
            else -> null
        }
    }

    fun notify(context: Context, payload: ByteArray): String {
        val video = parse(payload) ?: return "Unsupported video link"
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return "Phone notification unavailable"
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return "Allow phone notifications"
        if (!manager.areNotificationsEnabled()) return "Allow phone notifications"
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Watch video links", NotificationManager.IMPORTANCE_DEFAULT)
        )
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            return "Enable Watch video links"
        }
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(video.url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = PendingIntent.getActivity(
            context, LATEST_VIDEO, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Open ${video.platform} video")
            .setContentText("Tap to continue on your phone.")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setLocalOnly(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setTimeoutAfter(15 * 60_000L)
            .build()
        manager.notify(LATEST_VIDEO, notification)
        return "Tap phone notification"
    }
}
