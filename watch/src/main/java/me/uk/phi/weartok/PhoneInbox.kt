package me.uk.phi.weartok

import android.content.*
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.*
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

private const val MAX_BYTES = 64L * 1024 * 1024
private val validId = Regex("[0-9a-f-]{36}")
private fun Context.folder() = File(filesDir, "received").apply { mkdirs() }

/** Only acknowledge items after the private copy is complete. */
class PhoneInbox : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val item = event.dataItem
            val id = item.uri.lastPathSegment ?: continue
            if (!validId.matches(id)) continue
            val data = DataMapItem.fromDataItem(item).dataMap
            val tmp = File(folder(), "$id.part")
            try {
                val target = data.getString("target")
                require(target=="tiktok")
                val home = data.getString("home")
                if (home != null) {
                    require(JSONObject(home).getJSONArray("items").length() in 1..40)
                    val dest = File(filesDir,"$target-home.json")
                    if (dest.lastModified() < data.getLong("sent")) {
                        tmp.writeText(home)
                        check(tmp.renameTo(dest))
                        dest.setLastModified(data.getLong("sent"))
                    }
                    Wearable.getDataClient(this).deleteDataItems(item.uri)
                    continue
                }
                val url = data.getString("url").orEmpty()
                val asset = data.getAsset("video")
                if (asset != null) {
                    val result = Tasks.await(Wearable.getDataClient(this).getFdForAsset(asset), 60, TimeUnit.SECONDS)
                    try {
                        result.inputStream!!.use { src ->
                            tmp.outputStream().use { dest ->
                                val buffer = ByteArray(32768)
                                var count = 0L
                                while (true) {
                                    val n = src.read(buffer)
                                    if (n < 0) break
                                    count += n
                                    require(count <= MAX_BYTES)
                                    dest.write(buffer, 0, n)
                                }
                                require(count > 0)
                            }
                        }
                    } finally { result.release() }
                    check(tmp.renameTo(File(folder(), "$id.mp4")))
                } else require(url.length <= 4096 && me.uk.phi.weartok.tiktok.TikTokProvider.parse(url)!=null)
                tmp.writeText(JSONObject().put("title", data.getString("title").orEmpty().take(180))
                    .put("target", target).put("url", url).toString())
                check(tmp.renameTo(File(folder(), "$id.json")))
                val files = folder().listFiles().orEmpty().filter { it.extension == "json" }.sortedByDescending { it.lastModified() }
                var bytes = 0L
                files.forEachIndexed { index, file ->
                    val media = File(folder(), file.nameWithoutExtension + ".mp4")
                    bytes += media.length()
                    if (index >= 80 || bytes > 512L * 1024 * 1024) {
                        file.delete()
                        media.delete()
                    }
                }
                Wearable.getDataClient(this).deleteDataItems(item.uri)
            } catch (_: Exception) {
                tmp.delete()
            }
        }
    }
}

// Internal content URIs keep media in app-private storage.
class InboxProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor {
        val rows = MatrixCursor(arrayOf("title","url"))
        val target = uri.lastPathSegment
        context!!.folder().listFiles().orEmpty().filter { it.extension == "json" }
            .sortedByDescending { it.lastModified() }.forEach { file ->
                runCatching {
                    val json = JSONObject(file.readText())
                    if (json.getString("target") == target) {
                        val url = json.getString("url").ifEmpty { "content://me.uk.phi.weartok.inbox/media/" + file.nameWithoutExtension }
                        rows.addRow(arrayOf(json.getString("title"), url))
                    }
                }
            }
        return rows
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val id = uri.lastPathSegment.orEmpty()
        require(mode == "r" && validId.matches(id))
        return ParcelFileDescriptor.open(File(context!!.folder(), "$id.mp4"), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun getType(uri: Uri) = "video/mp4"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
}
