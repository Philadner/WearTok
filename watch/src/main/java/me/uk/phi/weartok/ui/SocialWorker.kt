package me.uk.phi.weartok.ui

import org.json.JSONObject
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

/** One post at a time. A menu and a warm-up for the same post share the same read. */
internal class SocialWorker(
    private val executor: Executor,
    private val clock: () -> Long,
    private val commentExecutor: Executor=executor,
    private val fetchComments: (String)->JSONObject={ error("Comments unavailable") },
    private val fetch: (String) -> JSONObject
) {
    private class Lookup(val url:String) {
        val result=CompletableFuture<JSONObject?>()
        var expires=Long.MAX_VALUE
    }

    private inner class Slot {
        var current:Lookup?=null
        fun read(url:String, worker:Executor, request:(String)->JSONObject,
                 usable:(JSONObject)->Boolean):CompletableFuture<JSONObject?> {
            current?.let { if (it.url==url && clock()<it.expires) return it.result }
            val lookup=Lookup(url)
            current=lookup
            worker.execute {
                val wanted=synchronized(this@SocialWorker) { current===lookup }
                val response=if (wanted) runCatching { request(url) }.getOrNull() else null
                val accepted=synchronized(this@SocialWorker) {
                    lookup.expires=if (response!=null && usable(response)) clock()+30_000L else 0L
                    current===lookup
                }
                lookup.result.complete(if (accepted) response else null)
            }
            return lookup.result
        }
    }

    private val controls=Slot()
    private val comments=Slot()

    @Synchronized fun invalidate() {
        controls.current=null
        comments.current=null
    }

    @Synchronized fun invalidateControls() { controls.current=null }

    @Synchronized fun invalidateComments(url:String) {
        if (comments.current?.url==url) comments.current=null
    }

    @Synchronized fun status(url:String)=controls.read(url,executor,fetch) { response ->
        val flags=response.optJSONObject("flags")
        listOf("like","save","follow").any { flags?.optString(it) in setOf("on","off") } ||
            !response.optJSONObject("creator")?.optString("photo").isNullOrBlank()
    }

    @Synchronized fun firstComments(url:String)=comments.read(url,commentExecutor,fetchComments) {
        (it.optJSONArray("comments")?.length() ?: 0)>0
    }

    // Preserve the avatar and the other controls when the site confirms a single action.
    @Synchronized fun reaction(url:String,key:String,confirmed:Boolean) {
        val lookup=controls.current?.takeIf { it.url==url } ?: return
        val data=lookup.result.getNow(null)
        if (!confirmed || data?.optJSONObject("flags")==null) {
            controls.current=null
            return
        }
        val updated=JSONObject(data.toString())
        updated.getJSONObject("flags").put(key,"on")
        controls.current=Lookup(url).apply {
            expires=lookup.expires
            result.complete(updated)
        }
    }
}
