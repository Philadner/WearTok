package me.uk.phi.weartok.phone

import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock

internal enum class LinkDuration(val label: String, val minutes: Int) {
    SHORT("15 minutes",15), HOUR("1 hour",60), THREE("3 hours",180), DAY("24 hours",1440);
    val millis get() = minutes * 60_000L
}

internal fun linkRemaining(expected: String, actual: String?, expiry: Long, now: Long): Long {
    if (actual != expected || expiry <= now || expiry - now > LinkDuration.DAY.millis) return 0
    return expiry - now
}

/** The notification is the link. Clearing it, stopping it or rebooting revokes access. */
internal object FeedLink {
    private const val CHANNEL = "weartok.feed"
    private const val ACTIONS = "me.uk.phi.weartok.feed.actions"
    const val ID = 471
    @Volatile private var current=0L
    private const val SITE = "me.uk.phi.weartok.feed.site"
    private const val EXPIRES = "me.uk.phi.weartok.feed.expires"

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun remaining(context: Context, site: FeedSite): Long =
        (deadline(context,site,false) - SystemClock.elapsedRealtime()).coerceAtLeast(0)

    fun deadline(context: Context, site: FeedSite, actions: Boolean): Long = runCatching {
        val notifications = manager(context)
        if (!notifications.areNotificationsEnabled() ||
            notifications.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return 0
        val state = notifications.activeNotifications.firstOrNull {
            it.id == ID && it.notification.channelId == CHANNEL
        }?.notification?.extras ?: return 0
        if (actions && !state.getBoolean(ACTIONS)) return 0
        val expiry = state.getLong(EXPIRES)
        if (expiry==current && linkRemaining(site.key,state.getString(SITE),expiry,SystemClock.elapsedRealtime()) > 0) expiry else 0L
    }.getOrDefault(0L)

    fun revoke() {
        current=0L
        BrowserPages.clear()
    }

    fun stop(context: Context) {
        revoke()
        context.stopService(Intent(context,WatchLinkService::class.java))
        manager(context).cancel(ID)
    }

    // Only a foreground tap in BrowserActivity can create a session.
    fun start(context: Context, site: FeedSite, duration: LinkDuration, actions: Boolean) {
        val notifications = manager(context)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Watch feed link", NotificationManager.IMPORTANCE_LOW))
        check(notifications.areNotificationsEnabled() &&
            notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE)
        context.startForegroundService(Intent(context,WatchLinkService::class.java)
            .putExtra(SITE,site.key).putExtra(ACTIONS,actions).putExtra("duration",duration.name))
    }

    fun activate(context:Service, intent:Intent):FeedSite {
        val site=requireNotNull(FeedSite.from(intent.getStringExtra(SITE)))
        val duration=LinkDuration.valueOf(requireNotNull(intent.getStringExtra("duration")))
        val actions=intent.getBooleanExtra(ACTIONS,false)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stop = PendingIntent.getBroadcast(context,1,Intent(context,StopFeedLink::class.java),flags)
        val open = PendingIntent.getActivity(context,2,Intent(context,BrowserActivity::class.java)
            .putExtra("mode",site.key),flags)
        val ttl = duration.millis
        val expiry=SystemClock.elapsedRealtime()+ttl
        val notification = Notification.Builder(context,CHANNEL)
            .apply { if (Build.VERSION.SDK_INT>=31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .setDeleteIntent(stop)
            .setOnlyAlertOnce(true)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(site.label + " linked to your watch")
            .setContentText(if (actions) "Feed and watch actions allowed for " + duration.label
                else "Watch can request titles and links for " + duration.label + ".")
            .setContentIntent(open)
            .setOngoing(true)
            .setWhen(System.currentTimeMillis() + ttl)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(ttl)
            .addExtras(Bundle().apply {
                putString(SITE, site.key)
                putBoolean(ACTIONS, actions)
                putLong(EXPIRES, expiry)
            })
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
        revoke()
        if (Build.VERSION.SDK_INT>=29) {
            context.startForeground(ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else context.startForeground(ID,notification)
        current=expiry
        return site
    }
}

/** Keep only the user-started watch connection foreground. No polling of sites or permanent wake lock. */
class WatchLinkService:Service() {
    private val handler=Handler(Looper.getMainLooper())
    override fun onBind(intent:Intent?)=null

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        handler.removeCallbacksAndMessages(null)
        val site=runCatching { FeedLink.activate(this,requireNotNull(intent)) }.getOrElse {
            FeedLink.revoke()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // Check the notification and elapsed clock after sleep as well as at expiry.
        val check=object:Runnable {
            override fun run() {
                val remaining=FeedLink.remaining(this@WatchLinkService,site)
                if (remaining<=0) stopSelf(startId)
                else handler.postDelayed(this,minOf(remaining,60_000L))
            }
        }
        handler.postDelayed(check,1000L)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        FeedLink.revoke()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}

class StopFeedLink : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { FeedLink.stop(context) }
}
