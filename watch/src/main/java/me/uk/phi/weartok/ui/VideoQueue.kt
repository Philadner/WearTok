package me.uk.phi.weartok.ui

import java.util.concurrent.Executor

/** Owned by one browsing session. Only the page source runs on a worker thread. */
class VideoQueue(initial: List<Item>, private val more: (() -> List<Item>)? = null) {
    private val rows = initial.toMutableList()
    private val seen = initial.mapTo(HashSet(), ::identity)
    val size get() = rows.size
    operator fun get(index: Int) = rows[index]
    val expandable get() = more != null && !finished
    private var finished = false
    var loading = false
        private set
    var problem: String? = null
        private set
    var canRetry = false
        private set
    var active = true
    var changed: (() -> Unit)? = null

    /** Count links, not media buffers. A tiny response must not stop the next refill. */
    fun needsPage(index:Int, ahead:Int):Boolean =
        active && expandable && !loading && size-index-1 < ahead && (problem==null || canRetry)

    private fun identity(item: Item): String {
        val url = item.url
        return if ("/video/" in url)
            url.substringAfter("/video/").takeWhile { it.isDigit() }.ifEmpty { url } else url
    }

    fun extend(worker: Executor, ui: Executor, retry: Boolean = false, retryOnce: Boolean = true) {
        val fetch = more ?: return
        if (!active || loading || finished || (problem != null && !retry)) return
        canRetry = false
        loading = true
        problem = null
        worker.execute {
            val result = runCatching(fetch)
            ui.execute {
                loading = false

                result.onSuccess { batch ->
                    val before = size
                    rows.addAll(batch.filter { seen.add(identity(it)) })
                    if (batch.isEmpty()) finished = true
                    else if (before == size) {
                        problem = "No new videos yet"
                        canRetry = true
                    }
                }.onFailure {
                    problem = (it as? FeedUnavailable)?.message ?: "Couldn’t load more"
                    canRetry = it is FeedUnavailable && listOf("No links.", "Phone didn’t respond", "Phone refresh timed out",
                        "Already refreshing", "Feed unavailable", "Reopen the feed").any { prefix ->
                        it.message?.startsWith(prefix) == true
                    }
                }
                if (retryOnce && canRetry && active && changed != null) {
                    extend(worker, ui, retry = true, retryOnce = false)
                } else changed?.invoke()
            }
        }
    }
}

/** The live queue belongs to this activity. Creator lists and Inbox never replace it. */
internal class ForYouSession {
    var queue:VideoQueue?=null
        private set
    var index=0
        private set
    var positionMs=0L
        private set
    fun replace(value:VideoQueue) {
        queue=value
        index=0
        positionMs=0L
    }
    fun remember(value:VideoQueue?, selected:Int, elapsed:Long) {
        if (value==null || value!==queue || selected !in 0 until value.size) return
        index=selected
        positionMs=elapsed.coerceAtLeast(0L)
    }
}
