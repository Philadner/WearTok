package me.uk.phi.weartok.ui

import android.app.Activity
import android.os.SystemClock
import android.widget.TextView
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import java.util.UUID

class Remote(private val activity:Activity, private val target:String, private val status:TextView)
    : MessageClient.OnMessageReceivedListener {
    private val gestures=Pinch(activity){ send("next") }
    private val messages=Wearable.getMessageClient(activity)
    private var pending=""
    private var lastSend=0L
    private var active=false

    fun start() {
        if (active) return
        active=true
        status.keepScreenOn=true
        status.postDelayed({ status.keepScreenOn=false }, 15*60*1000L)
        messages.addListener(this)
        gestures.start()
    }
    fun stop() {
        active=false
        pending=""
        status.keepScreenOn=false
        messages.removeListener(this)
        gestures.stop()
    }
    fun send(command:String) {
        val now=SystemClock.elapsedRealtime()
        if (!active || now-lastSend<360) return
        lastSend=now
        val id=UUID.randomUUID().toString()
        pending=id
        status.text="Sending…"
        status.postDelayed({ if (pending==id) finish("Check companion") },5500)
        Wearable.getNodeClient(activity).connectedNodes.addOnSuccessListener { nodes ->
            if (pending!=id) return@addOnSuccessListener
            val node=nodes.singleOrNull { it.isNearby } ?: nodes.singleOrNull()
            if (node==null) finish("Check phone link") else {
                messages.sendMessage(node.id,"/weartok/remote/v1/$target/$command",id.toByteArray())
                    .addOnFailureListener { if (pending==id) finish("Phone unavailable") }
            }
        }.addOnFailureListener { if (pending==id) finish("Phone unavailable") }
    }
    private fun finish(s:String) { pending=""; status.text=s }
    override fun onMessageReceived(event:MessageEvent) {
        if (pending.isNotEmpty() && event.path=="/weartok/reply/v1/$pending") finish(event.data.decodeToString().take(48))
    }
}
