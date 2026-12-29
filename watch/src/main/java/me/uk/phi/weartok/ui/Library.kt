package me.uk.phi.weartok.ui

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File

data class PostDetails(val canonical:String,val caption:String,val counts:me.uk.phi.weartok.tiktok.TikTokCounts)
data class Stream(val url:String, val audio:String?=null, val headers:Map<String,String> = emptyMap(), val poster:String="", val details:PostDetails?=null)
class Item(val title:String, val subtitle:String, val thumbnail:String="", val url:String="", val play:()->Stream)

fun Context.inbox(app:String, home:Boolean=false):List<Item> {
    val clips = mutableListOf<Item>()

    fun add(title:String, url:String, from:String) {
        val local = url.startsWith("content://me.uk.phi.weartok.inbox/media/") || url.startsWith("file:")
        clips.add(Item(title, if (local) "Offline  ·  $from" else from,url=if (local) "" else url) {
            if (local) Stream(url) else Clips.link(url)
        })
    }
    if (!home) runCatching {
        contentResolver.query(Uri.parse("content://me.uk.phi.weartok.inbox/$app"),null,null,null,null)?.use {
            while (it.moveToNext()) add(it.getString(0), it.getString(1), "Phone")
        }
    }
    val dir = File(getExternalFilesDir(null),"inbox/$app")
    runCatching {
        val desktop = File(dir, if (home) "home.json" else "queue.json")
        val mobile = File(filesDir,"$app-home.json")
        val src = if (home && mobile.lastModified()>desktop.lastModified()) mobile else desktop
        if (src.length() !in 1..500_000L) return@runCatching
        val json = JSONObject(src.readText())
        require(json.getInt("version")==1)
        val list = json.getJSONArray("items")
        for (i in 0 until minOf(80,list.length())) {
            val entry = list.optJSONObject(i) ?: continue
            val name = entry.optString("file")
            val url = if (name.isEmpty()) entry.optString("url").takeIf { it.startsWith("https://") } ?: continue
            else {
                val file = File(dir,name)
                if (!file.isFile || file.canonicalFile.parentFile != dir.canonicalFile) continue
                Uri.fromFile(file).toString()
            }
            add(entry.optString("title","Video").take(180),url,if (home) "Recommended" else "Desktop")
        }
    }
    return clips
}
