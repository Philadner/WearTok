package uk.me.phi.weartok.phone

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/** Only names, small thumbnails and opaque keys leave the phone. No message body or contact database. */
internal object Recipients {
    fun key(identity: String): String = MessageDigest.getInstance("SHA-256")
        .digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }

    fun match(result: JSONObject, selected: String): String? {
        val peers = result.optJSONArray("peers") ?: return null
        return (0 until minOf(40,peers.length())).mapNotNull { i ->
            peers.optJSONObject(i)?.optString("identity")?.takeIf { it.isNotBlank() && key(it)==selected }
        }.singleOrNull()
    }

    fun allowedPhoto(raw: String): Boolean = runCatching {
        val u=URI(raw)
        u.scheme=="https" && u.rawAuthority==u.host && u.host!=null &&
            listOf(".tiktokcdn.com",".tiktokcdn-us.com",".tiktokcdn-eu.com",".tiktok.com",".tiktokv.com",".byteoversea.com")
                .any { u.host.endsWith(it) }
    }.getOrDefault(false)

    fun creator(result: JSONObject) {
        val person=result.optJSONObject("creator") ?: return
        val url=person.remove("photo") as? String ?: return
        person.put("photo",runCatching { thumbnail(url) }.getOrNull().orEmpty())
    }

    fun prepare(result: JSONObject) {
        val entries = result.remove("peers") as? JSONArray ?: return
        val people = (0 until minOf(entries.length(),12)).mapNotNull { entries.optJSONObject(it) }
            .filter { it.optString("name").isNotBlank() && it.optString("identity").isNotBlank() }
        val tasks = people.map { person -> Callable { runCatching { thumbnail(person.optString("photo")) }.getOrNull() } }
        val pool = Executors.newFixedThreadPool(4)
        val clean = JSONArray()
        try {
            val pictures = pool.invokeAll(tasks,2400,TimeUnit.MILLISECONDS)
            people.forEachIndexed { i, person ->
                val bitmap = runCatching { pictures[i].get() }.getOrNull()
                clean.put(JSONObject().put("name",person.getString("name").take(80))
                    .put("key",key(person.getString("identity"))).put("photo",bitmap.orEmpty()))
            }
        } finally { pool.shutdownNow() }
        result.put("peers",clean)
        fitReply(result)
    }

    internal fun fitReply(result:JSONObject) {
        val people=result.optJSONArray("peers") ?: return
        for (i in people.length()-1 downTo 0) {
            if (result.toString().toByteArray().size<=65536) break
            people.getJSONObject(i).put("photo","")
        }
    }

    private fun thumbnail(raw: String): String? {
        if (!allowedPhoto(raw)) return null
        val c=URI(raw).toURL().openConnection() as HttpsURLConnection
        try {
            c.instanceFollowRedirects=false
            c.connectTimeout=1100
            c.readTimeout=1100
            c.useCaches=false
            if (c.responseCode!=200 || c.contentLength>524288) return null
            val bytes=c.inputStream.use { input ->
                val out=ByteArrayOutputStream()
                val buffer=ByteArray(8192)
                while (true) {
                    val n=input.read(buffer)
                    if (n<0) break
                    if (out.size()+n>524288) return null
                    out.write(buffer,0,n)
                }
                out.toByteArray()
            }
            val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
            if (opts.outWidth !in 1..4096 || opts.outHeight !in 1..4096) return null
            opts.inJustDecodeBounds=false
            opts.inSampleSize=maxOf(1,maxOf(opts.outWidth,opts.outHeight)/96)
            val image=BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts) ?: return null
            val small=Bitmap.createScaledBitmap(image,80,80,true)
            val out=ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG,68,out)
            // Fit twelve base64 thumbnails, names and keys in the 64 KiB watch reply.
            if (out.size()>3300) {
                out.reset()
                Bitmap.createScaledBitmap(small,60,60,true).compress(Bitmap.CompressFormat.JPEG,58,out)
            }
            if (out.size()>3300) return null
            return Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)
        } finally { c.disconnect() }
    }
}
