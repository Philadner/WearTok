package uk.me.phi.weartok.phone

import android.os.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Only live Data Layer messages carry controls. Never queue gestures in persistent DataItems. */
class RemoteMessages : WearableListenerService() {
    companion object {
        private val route = Regex("/weartok/remote/v1/(phone|pc)/(next|previous|toggle|volume-up|volume-down)")
        private val requestId = Regex("[A-Za-z0-9._-]{1,96}")
        private val recent = LinkedHashSet<Pair<String, String>>()

        @Synchronized
        private fun accept(source: String, id: String): Boolean {
            if (!recent.add(source to id)) return false
            if (recent.size > 64) recent.remove(recent.first())
            return true
        }
    }

    // WearableListenerService invokes this on its own worker, outside the UI thread.
    override fun onMessageReceived(event: MessageEvent) {
        val openId = VideoHandoff.idFor(event.path)
        if (openId != null) {
            if (!accept(event.sourceNodeId, openId)) return
            val status = try {
                VideoHandoff.notify(this, event.data)
            } catch (_: RuntimeException) {
                "Phone notification unavailable"
            }
            reply(event.sourceNodeId, openId, status)
            return
        }
        val (target, command) = route.matchEntire(event.path)?.destructured ?: return
        if (event.data.size !in 1..96) return
        val id = String(event.data, Charsets.UTF_8)
        if (!requestId.matches(id) || !accept(event.sourceNodeId, id)) return
        val status = try {
            if (target == "phone") phoneCommand(command)
            else if (PcRemote.send(this, command)) "Sent to PC" else "Check PC connection"
        } catch (_: Exception) {
            "Remote unavailable"
        }
        reply(event.sourceNodeId, id, status)
    }

    private fun reply(node: String, id: String, status: String) {
        // Keep the service alive until the message is submitted. Never retry a command.
        runCatching {
            val result = Wearable.getMessageClient(this).sendMessage(
                node, "/weartok/reply/v1/$id", status.toByteArray(Charsets.UTF_8)
            )
            Tasks.await(result, 2, TimeUnit.SECONDS)
        }
    }

    private fun phoneCommand(command: String): String {
        val result = CompletableFuture<String>()
        val expires = SystemClock.elapsedRealtime() + 1_000
        mainExecutor.execute {
            val service = TikTokRemoteService.connected
            when {
                result.isDone || SystemClock.elapsedRealtime() > expires -> result.complete("Try again")
                service == null -> result.complete("Set up phone remote")
                else -> try {
                    service.perform(command) { result.complete(it) }
                } catch (_: RuntimeException) {
                    result.complete("Open TikTok feed")
                }
            }
        }
        return try {
            result.get(2, TimeUnit.SECONDS)
        } finally {
            result.cancel(false)
        }
    }
}
