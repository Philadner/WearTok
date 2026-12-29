package me.uk.phi.weartok.ui

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecipientSuggestionsTest {
    private var now=0L
    private val cache=RecipientSuggestions { now }
    private fun row(ids:String)=JSONArray(ids.map {
        JSONObject().put("name","Same name").put("key",it.toString().repeat(64))
    })
    private fun ids(video:String)=cache.get(video)?.let { people ->
        (0 until people.length()).joinToString("") { people.getJSONObject(it).getString("key").take(1) }
    }

    @Test fun onePostCannotSupplySuggestionsForOtherPosts() {
        cache.put("one",row("abc"))
        cache.put("one",row("abc"))
        assertEquals("abc",ids("one"))
        assertNull(ids("two"))
        cache.put("two",row("def"))
        assertEquals("def",ids("two"))
        assertNull(ids("three"))
        cache.put("three",row("edf"))
        assertEquals("edf",ids("four"))
    }

    @Test fun onlyRepeatedPeopleAreReusedAndAnOutlierDoesNotReplaceThem() {
        cache.put("one",row("abcd"))
        cache.put("two",row("ef01"))
        cache.put("three",row("cba2"))
        assertEquals("cba",ids("four"))
        cache.put("other",row("ef01"))
        assertEquals("cba",ids("five"))
        cache.clear()
        assertNull(ids("five"))
        assertNull(ids("other"))
    }

    @Test fun expiredRowsCannotConfirmOrSupplySuggestions() {
        cache.put("a",row("abc"))
        now+=300000
        cache.put("b",row("abc"))
        assertNull(ids("a"))
        cache.put("c",row("abc"))
        assertEquals("abc",ids("d"))
        now+=300000
        assertNull(ids("d"))
    }
}
