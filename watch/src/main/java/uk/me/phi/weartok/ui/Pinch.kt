package uk.me.phi.weartok.ui

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.View
import java.util.concurrent.Executor
import java.util.function.Consumer

/** Wear OS primary gesture for the foreground player. Call on the main thread. */
class Pinch(private val activity: Activity, private val next: () -> Unit) {
    private var listener: Consumer<Any>? = null
    private var unsubscribe: (() -> Unit)? = null

    fun start() {
        if (Build.VERSION.SDK_INT < 37 || listener != null || activity.isDestroyed) return
        optional {
            // The public Wear SDK is an optional system library, separate from android.jar.
            val sdk = Class.forName("com.google.wear.Sdk")
            val feature = sdk.getField("FEATURE_WEAR_GESTURE_DETECTION").get(null)
            if (sdk.getMethod("hasApiFeature", String::class.java).invoke(null, feature) != true) {
                return@optional
            }

            val type = Class.forName("com.google.wear.input.GestureInputManager")
            val manager = sdk.getMethod("getWearManager", Context::class.java, Class::class.java)
                .invoke(null, activity.applicationContext, type) ?: return@optional
            val primary = Class.forName("com.google.wear.input.GestureEvent")
                .getField("ACTION_PRIMARY").getInt(null)
            if (type.getMethod("isActionSupported", Int::class.java).invoke(manager, primary) != true) {
                return@optional
            }

            val add = type.getMethod(
                "addGestureEventListener", IntArray::class.java, View::class.java,
                Executor::class.java, Consumer::class.java
            )
            val remove = type.getMethod("removeGestureEventListener", Consumer::class.java)
            val consumed = type.getMethod("notifyGestureConsumed", String::class.java, Int::class.java)
            val view = activity.window.decorView
            val power = activity.getSystemService(PowerManager::class.java)
            val callback = object : Consumer<Any> {
                override fun accept(event: Any) {
                    // A queued event can outlive its subscription when a player closes.
                    if (listener !== this || !view.hasWindowFocus() || power?.isInteractive == false ||
                        activity.isFinishing || activity.isDestroyed
                    ) return
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    optional { consumed.invoke(manager, "player.next", primary) }
                    next()
                }
            }
            add.invoke(manager, intArrayOf(primary), view, activity.mainExecutor, callback)
            listener = callback
            unsubscribe = { remove.invoke(manager, callback) }
        }
    }

    fun stop() {
        val remove = unsubscribe ?: return
        listener = null
        unsubscribe = null
        optional(remove)
    }

    private fun optional(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.w("WearTokPinch", "Wear gesture service unavailable", e)
        } catch (e: LinkageError) {
            Log.w("WearTokPinch", "Wear gesture SDK unavailable", e)
        }
    }
}
