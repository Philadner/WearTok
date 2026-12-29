package me.uk.phi.weartok.ui

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class FeedUnavailable(reason:String):Exception(reason)

/** All calls involving the phone or the desktop run off the UI thread. */
class Feeds(private val context:Context) {
    private fun request(path:String, body:String, reply:String, seconds:Long):String {
        val messages=Wearable.getMessageClient(context)
        val nodes=Tasks.await(Wearable.getNodeClient(context).connectedNodes,4,TimeUnit.SECONDS)
        val node=nodes.singleOrNull { it.isNearby } ?: nodes.singleOrNull() ?: error("Phone not connected")
        val answer=CompletableFuture<String>()
        val listener=MessageClient.OnMessageReceivedListener {
            if (it.sourceNodeId==node.id && it.path==reply && it.data.size <= 65536) answer.complete(it.data.decodeToString())
        }
        Tasks.await(messages.addListener(listener),4,TimeUnit.SECONDS)
        try {
            Tasks.await(messages.sendMessage(node.id,path,body.toByteArray()),4,TimeUnit.SECONDS)
            return answer.get(seconds,TimeUnit.SECONDS)
        } finally {
            messages.removeListener(listener)
        }
    }

    internal fun browsing(mode:String) {
        val nodes=Tasks.await(Wearable.getNodeClient(context).connectedNodes,4,TimeUnit.SECONDS)
        val node=nodes.singleOrNull { it.isNearby } ?: nodes.singleOrNull() ?: return
        Wearable.getMessageClient(context).sendMessage(node.id,"/weartok/browsing/v1/$mode",byteArrayOf())
    }

    internal fun social(url:String,action:String,value:String,confirmed:Boolean):JSONObject {
        require(action in setOf("comments","recents","status") || confirmed)
        val id=UUID.randomUUID().toString()
        val body=JSONObject().put("action",action).put("url",url)
            .put("confirmed",confirmed).put("value",value)
        val path=if (action in setOf("recents","status")) action else "social"
        val trace=action=="save" || action=="share"
        if (trace) android.util.Log.d("WearTokAction","$action requested")
        try {
            val response=JSONObject(request("/weartok/$path/v1/$id",body.toString(),
                "/weartok/social-reply/v1/$id",if (trace) 26 else 22))
            if (trace) android.util.Log.d("WearTokAction","$action reply")
            return response
        } catch (e:Exception) {
            if (trace) android.util.Log.d("WearTokAction","$action no reply")
            throw e
        }
    }

    fun openOnPhone(raw:String):String {
        val url=me.uk.phi.weartok.tiktok.TikTokProvider.parse(raw)
        if (url==null) return "Link unavailable"
        val id=UUID.randomUUID().toString()
        return request("/weartok/open/v1/$id",url,"/weartok/reply/v1/$id",6).take(64)
    }

    private fun desktopToken(mode:String):String? = runCatching {
        val file=File(context.getExternalFilesDir(null),"inbox/$mode/refresh.json")
        require(file.length() in 1..4096)
        val data=JSONObject(file.readText())
        require(data.getLong("expires")>System.currentTimeMillis())
        data.getString("token").takeIf { Regex("[a-f0-9]{32}").matches(it) }
    }.getOrNull()
    fun desktopLinked(mode:String) = desktopToken(mode)!=null

    fun next(mode:String, desktop:Boolean):List<Item> {
        val text=try { fetch(mode,desktop) }
        catch (e:FeedUnavailable) { throw e }
        catch (_:Exception) { throw FeedUnavailable(if (desktop) "Check the PC link" else "Phone didn’t respond") }
        val items=JSONObject(text).getJSONArray("items")
        return List(items.length()) { i ->
            val entry=items.getJSONObject(i)
            val url=entry.getString("url")
            Item(entry.getString("title"),"Recommended",url=url) {
                Clips.link(url)
            }
        }
    }

    private fun fetch(mode:String, desktop:Boolean):String {
        val text=if (desktop) {
            val token=desktopToken(mode) ?: error("Link expired")
            val c=URL("http://127.0.0.1:18765/$token/refresh").openConnection(Proxy.NO_PROXY) as HttpURLConnection
            try {
                c.requestMethod="POST"
                c.instanceFollowRedirects=false
                c.connectTimeout=2500
                c.readTimeout=11000
                require(c.responseCode==200)
                c.inputStream.use { it.readNBytes(65537).decodeToString() }
            } finally { c.disconnect() }
        } else {
            val id=UUID.randomUUID().toString()
            request("/weartok/feed/v1/$mode",id,"/weartok/feed-reply/v1/$id",22)
        }
        val error=JSONObject(text).optString("error")
        if (error.isNotBlank()) throw FeedUnavailable(error.take(60))
        return validateFeed(mode,text)
    }

    fun refresh(mode:String, desktop:Boolean):List<Item> {
        val json=fetch(mode,desktop)
        val dest=File(context.filesDir,"$mode-home.json")
        val tmp=File.createTempFile("feed",".part",context.filesDir)
        try {
            tmp.writeText(json)
            check(tmp.renameTo(dest))
        } finally { tmp.delete() }
        return context.inbox(mode,true)
    }
}

internal fun validateFeed(mode:String,text:String):String {
    require(text.length<=65536)
    val data=JSONObject(text)
    require(data.getInt("version")==1)
    val items=data.getJSONArray("items")
    require(items.length() in 1..40)
    require(mode=="tiktok") { "Unknown source" }
    val urlFormat=Regex("https://www[.]tiktok[.]com/@[a-zA-Z0-9_.]{1,32}/video/[0-9]{15,20}")
    val clean=JSONArray()
    for (i in 0 until items.length()) {
        val item=items.getJSONObject(i)
        val url=item.getString("url")
        require(urlFormat.matches(url))
        clean.put(JSONObject().put("title",item.getString("title").take(240)).put("url",url))
    }
    return JSONObject().put("version",1).put("items",clean).toString()
}
