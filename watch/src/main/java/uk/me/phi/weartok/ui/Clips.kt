package uk.me.phi.weartok.ui

import uk.me.phi.weartok.tiktok.TikTokClip
import uk.me.phi.weartok.tiktok.TikTokProvider

object Clips {
    const val name = "WaveClips"
    const val accent = "#56E6CE"
    const val clips = true
    const val hint = "Find a creator"
    val picks = listOf("@nasa" to "@nasa","@natgeo" to "@natgeo","@guinnessworldrecords" to "@guinnessworldrecords")
    private fun TikTokClip.stream() = Stream(streamUrl,headers = headers,poster = thumbnailUrl,details = PostDetails(sourceUrl,title,counts))
    fun link(url:String) = TikTokProvider.resolve(url).stream()
    fun load(query:String):List<Item> {
        val clips = when {
            query.isBlank() -> TikTokProvider.discover()
            TikTokProvider.parse(query) != null -> listOf(TikTokProvider.resolve(query))
            else -> TikTokProvider.creator(query)
        }
        return clips.map { clip -> Item(clip.title.ifBlank { "TikTok" }, clip.author, clip.thumbnailUrl,clip.sourceUrl){clip.stream()} }
    }
}
