package me.uk.phi.weartok.ui

import org.json.JSONArray

/** TikTok's suggestions can vary by post. Only reuse repeated identities across posts. */
internal class RecipientSuggestions(private val clock:()->Long) {
    companion object { const val TTL=300_000L }
    private class Sample(val people:JSONArray,val keys:Set<String>,val until:Long)
    private val samples=linkedMapOf<String,Sample>()
    private var shared:Sample?=null

    private fun prune() {
        val now=clock()
        samples.values.removeAll { it.until<=now }
        if ((shared?.until ?: 0L)<=now) shared=null
    }

    fun clear() {
        samples.clear()
        shared=null
    }

    fun get(video:String):JSONArray? {
        prune()
        return shared?.people ?: samples[video]?.people
    }

    fun put(video:String,people:JSONArray) {
        prune()
        val valid=linkedMapOf<String,org.json.JSONObject>()
        for (i in 0 until minOf(12,people.length())) {
            val person=people.optJSONObject(i) ?: continue
            val key=person.optString("key")
            if (key.matches(Regex("[0-9a-f]{64}")) && person.optString("name").isNotBlank())
                valid[key]=person
        }
        if (valid.isEmpty()) return
        samples.remove(video)
        val previous=samples.values.maxByOrNull { sample -> sample.keys.count { it in valid } }
        val until=clock()+TTL
        if (previous!=null) {
            val repeated=valid.filterKeys { it in previous.keys }
            if (2*repeated.size>=maxOf(previous.keys.size,valid.size)) {
                shared=Sample(JSONArray(repeated.values),repeated.keys,until)
                samples.clear()
                return
            }
        }
        if (samples.size>=2) samples.remove(samples.keys.first())
        samples[video]=Sample(JSONArray(valid.values),valid.keys,until)
    }
}
