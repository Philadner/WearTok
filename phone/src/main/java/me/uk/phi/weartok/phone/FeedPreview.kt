package me.uk.phi.weartok.phone

/** One recent batch from the setup page, scoped to the current link. Main thread only. */
internal class FeedPreview {
    private var link = 0L
    private var until = 0L
    private var pending = emptyList<Pair<String,String>>()
    private var sent = emptySet<String>()

    fun clear() {
        link = 0
        pending = emptyList()
        sent = emptySet()
    }

    fun offer(deadline:Long, now:Long, clips:List<Pair<String,String>>) {
        if (deadline<=now || clips.isEmpty()) return
        if (link!=deadline) clear()
        link=deadline
        until=minOf(deadline, now+60_000)
        pending=clips.filterNot { it.second in sent }
    }

    fun take(deadline:Long, now:Long):List<Pair<String,String>> {
        if (deadline!=link || now>=until || deadline<=now) {
            clear()
            return emptyList()
        }
        val batch=pending
        if (batch.isNotEmpty()) sent=(sent+batch.map { it.second }).toList().takeLast(80).toSet()
        pending=emptyList()
        return batch
    }
}
