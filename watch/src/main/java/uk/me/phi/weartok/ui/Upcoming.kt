package uk.me.phi.weartok.ui

import android.content.Context
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.PreloadManagerListener
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

/** One speculative item per player, using the same playback thread and allocator as ExoPlayer. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class Upcoming(
    private val context: Context,
    private val worker: Executor,
    private val source: (Stream) -> MediaSource,
    private val preview: (Int, Stream) -> Unit
) {
    private var current = -1
    private val builder = DefaultPreloadManager.Builder(context) { position ->
        if (position == current + 1) DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(3500L)
        else null
    }
    private val manager = builder.build().apply {
        addListener(object : PreloadManagerListener {
            override fun onCompleted(mediaItem: MediaItem) {
                Log.d("WearTok","Next video buffered")
            }
        })
    }
    private class Pending(val position: Int, val result: CompletableFuture<Stream>) {
        var key: MediaItem? = null
    }
    private var pending: Pending? = null
    private var inUse: MediaItem? = null

    fun player() = builder.buildExoPlayer(
        ExoPlayer.Builder(context).setSuppressPlaybackOnUnsuitableOutput(false)
    )

    fun prepareNext(queue: VideoQueue) {
        val position = current + 1
        if (position >= queue.size || pending != null) return
        val item = queue[position]
        val next = Pending(position, CompletableFuture.supplyAsync(item.play, worker))
        pending = next
        next.result.whenCompleteAsync({ stream, error ->
            if (pending !== next || error != null) return@whenCompleteAsync
            preview(position,stream)
            runCatching {
                val media = source(stream)
                if (media.mediaItem == inUse) return@runCatching
                manager.add(media,position)
                next.key = media.mediaItem
                manager.invalidate()
            }.onFailure { discard() }
        }, context.mainExecutor)
    }

    /** After releasing the old player, either adopt its queued video or resolve normally. */
    fun select(position: Int, item: Item, ready: (MediaSource?, Boolean) -> Unit) {
        inUse?.let { manager.remove(it) }
        inUse = null
        current = position
        manager.setCurrentPlayingIndex(position)
        if (pending?.position != position) discard()
        val next = pending
        pending = null
        val key = next?.key
        if (key != null) {
            val media = manager.getMediaSource(key)
            if (media != null) {
                inUse = key
                Log.d("WearTok","Reusing next video")
                ready(media,true)
                return
            }
        }
        // A quick swipe can arrive while the next link is still resolving.
        val future = next?.result?.takeUnless { it.isCompletedExceptionally }
            ?: CompletableFuture.supplyAsync(item.play, worker)
        future.whenCompleteAsync({ stream, error ->
            if (error != null) ready(null,false)
            else {
                if (current == position) preview(position,stream)
                ready(runCatching { source(stream) }.getOrNull(),false)
            }
        },context.mainExecutor)
    }

    fun discard() {
        pending?.key?.let { manager.remove(it) }
        pending?.result?.cancel(false)
        pending = null
    }

    fun close() {
        discard()
        manager.release()
    }
}
