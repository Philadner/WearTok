package me.uk.phi.weartok.phone

/** Accept only canonical public video links from the indicated feed. No URL parameters or redirects. */
object HomeImport {
    private val tiktok = Regex("""https://www\.tiktok\.com/@[a-zA-Z0-9_.]{1,24}/video/([0-9]{15,20})""")
    private val spacing = Regex("""[\s\p{Z}\p{Cc}\u202a-\u202e\u2066-\u2069]+""")

    fun parse(input: String): List<Pair<String, String>> {
        if (input.length > 16_384) return emptyList()
        val lines = input.removePrefix("\uFEFF").trim().lineSequence().iterator()
        val urlFormat = when (lines.next()) {
            "WEARTOK_FYP_V1" -> tiktok
            else -> return emptyList()
        }
        val clips = linkedMapOf<String, Pair<String, String>>()
        for (line in lines) {
            val url = line.substringBefore(' ')
            val id = urlFormat.matchEntire(url)?.groupValues?.get(1) ?: continue
            val title = line.substringAfter(' ', "").replace(spacing, " ").trim()
            if (title.isEmpty() || title.codePointCount(0, title.length) > 120) continue
            clips.putIfAbsent(id, title to url)
            if (clips.size == 40) break
        }
        return clips.values.toList()
    }
}
