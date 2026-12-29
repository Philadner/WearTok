package uk.me.phi.weartok.phone

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast

object RemoteSetup {
    fun open(activity: Activity) {
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.tiktok_remote)
            .setMessage(R.string.tiktok_remote_consent)
            .setNeutralButton("Accessibility settings", null)
            .setNegativeButton("Close", null)
            .setPositiveButton("Start", null)
            .create()
        dialog.setOnShowListener {
            val session = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            var showingStop = false
            fun update() {
                val service = TikTokRemoteService.connected
                session.isEnabled = service != null
                showingStop = service?.armed == true
                session.text = if (showingStop) "Stop" else "Start"
            }
            update()
            dialog.window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener { focused ->
                if (focused) update()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                try {
                    activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(activity, "Open Accessibility in Settings", Toast.LENGTH_LONG).show()
                }
            }
            session.setOnClickListener {
                val service = TikTokRemoteService.connected
                val message = when {
                    service == null -> "Enable WearTok in Accessibility first"
                    // Never re-arm if the timer expired while the Stop button was visible.
                    showingStop || service.armed -> {
                        service.stopSession()
                        "Remote stopped"
                    }
                    service.startSession() -> "Remote on for 15 minutes. Open the TikTok feed."
                    else -> "Unlock your phone and try again"
                }
                Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }
}

/** All state lives on the service main thread. Only the phone dialog can arm it. */
class TikTokRemoteService : AccessibilityService() {
    companion object {
        internal var connected: TikTokRemoteService? = null
            private set
        private val packages = setOf(
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.zhiliaoapp.musically.go", "com.tiktok.lite.go", "com.ss.android.ugc.tiktok.lite"
        )
    }

    private var deadline = 0L
    private var swiping = false
    internal val armed get() = SystemClock.elapsedRealtime() < deadline
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stopSession()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (connected === this) return
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(screenOff, filter)
        connected = this
    }

    private fun detach() {
        stopSession()
        if (connected === this) {
            connected = null
            unregisterReceiver(screenOff)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        detach()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        detach()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = stopSession()

    private fun unlocked() = getSystemService(PowerManager::class.java)?.isInteractive == true &&
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

    internal fun startSession(): Boolean {
        if (!unlocked() || connected !== this) return false
        deadline = SystemClock.elapsedRealtime() + 15 * 60_000L
        return true
    }

    internal fun stopSession() { deadline = 0L }

    /** Check only window metadata. Do not search the node tree or inspect its text. */
    private fun foregroundBounds(): Rect? {
        val visible = windows
        val app = visible.singleOrNull { it.isActive && it.isFocused } ?: return null
        if (app.type != AccessibilityWindowInfo.TYPE_APPLICATION) return null
        val root = if (Build.VERSION.SDK_INT >= 33) app.getRoot(0) else app.root
        if (root?.packageName?.toString() !in packages) return null
        val bounds = Rect().also(app::getBoundsInScreen)
        if (bounds.isEmpty || bounds.height() <= bounds.width()) return null
        // Avoid dispatching a swipe through an overlaid keyboard, sheet or dialog.
        val pathArea = Rect(bounds).apply { inset(width() / 3, height() / 5) }
        for (other in visible) {
            if (other.layer <= app.layer) continue
            if (Rect.intersects(pathArea, Rect().also(other::getBoundsInScreen))) return null
        }
        return bounds
    }

    internal fun perform(command: String, reply: (String) -> Unit) {
        if (!unlocked()) {
            stopSession()
            return reply("Unlock phone")
        }
        if (!armed) return reply("Start remote on phone")
        val bounds = foregroundBounds() ?: return reply("Open TikTok feed")
        when (command) {
            "next", "previous" -> {
                if (swiping) return reply("Swipe in progress")
                val x = bounds.exactCenterX()
                val high = bounds.top + bounds.height() * 0.27f
                val low = bounds.top + bounds.height() * 0.72f
                val forward = command == "next"
                val path = Path().apply {
                    moveTo(x, if (forward) low else high)
                    lineTo(x, if (forward) high else low)
                }
                val swipe = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0, 240)).build()
                val result = object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        swiping = false
                        reply(if (forward) "Swiped up" else "Swiped down")
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        swiping = false
                        reply("Swipe cancelled")
                    }
                }
                swiping = dispatchGesture(swipe, result, null)
                if (!swiping) reply("Swipe unavailable")
            }
            "volume-up", "volume-down" -> {
                val audio = getSystemService(AudioManager::class.java)
                if (audio == null || audio.isVolumeFixed) return reply("Volume unavailable")
                val direction = if (command == "volume-up") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
                reply(if (command == "volume-up") "Volume up" else "Volume down")
            }
            // A blind tap could activate a purchase, link or dialog instead of pausing the feed.
            "toggle" -> reply("Pause on phone")
            else -> reply("Unknown command")
        }
    }
}
