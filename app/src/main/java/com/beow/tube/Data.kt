package com.beow.tube

import android.content.Context
import android.net.Uri
import androidx.room.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

@Entity
data class Video(
    @PrimaryKey val id: String, val title: String, val channel: String, val thumb: String,
    val views: Long, val duration: String, val comments: Long, val addedAt: Long = 0
)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM Video ORDER BY addedAt DESC") fun all(): Flow<List<Video>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun add(v: Video)
    @Delete suspend fun remove(v: Video)
    @Query("DELETE FROM Video") suspend fun clear()
}

@Database(entities = [Video::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun history(): HistoryDao
    companion object {
        fun open(c: Context) = Room.databaseBuilder(c, Db::class.java, "beow.db").build()
    }
}

data class Comment(val author: String, val text: String)
data class Page<T>(val items: List<T>, val next: String?)

object Api {
    private suspend fun get(path: String, vararg q: Pair<String, String?>) = withContext(Dispatchers.IO) {
        val url = Uri.parse("https://www.googleapis.com/youtube/v3/$path").buildUpon()
        q.forEach { (k, v) -> if (v != null) url.appendQueryParameter(k, v) }
        val c = URL(url.build().toString()).openConnection() as HttpURLConnection
        c.setRequestProperty("X-Goog-Api-Key", BuildConfig.YT_KEY)
        c.connectTimeout = 10000; c.readTimeout = 10000
        try {
            if (c.responseCode != 200) error("Request failed (${c.responseCode})")
            JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    private fun JSONObject.list() = getJSONArray("items").let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun JSONObject.next() = optString("nextPageToken").ifEmpty { null }

    suspend fun videos(query: String, token: String?): Page<Video> {
        var next: String? = null
        val j = if (query.isBlank()) {
            get("videos", "part" to "snippet,statistics,contentDetails", "chart" to "mostPopular",
                "regionCode" to "IN", "maxResults" to "20", "pageToken" to token).also { next = it.next() }
        } else {
            val s = get("search", "part" to "id", "type" to "video", "videoEmbeddable" to "true",
                "q" to query, "maxResults" to "20", "pageToken" to token)
            next = s.next()
            val ids = s.list().joinToString(",") { it.getJSONObject("id").getString("videoId") }
            if (ids.isEmpty()) return Page(emptyList(), null)
            get("videos", "part" to "snippet,statistics,contentDetails", "id" to ids)
        }
        return Page(j.list().map {
            val s = it.getJSONObject("snippet"); val st = it.optJSONObject("statistics")
            Video(it.getString("id"), s.getString("title"), s.getString("channelTitle"),
                s.getJSONObject("thumbnails").getJSONObject("high").getString("url"),
                st?.optLong("viewCount", -1) ?: -1,
                time(it.getJSONObject("contentDetails").optString("duration")),
                st?.optLong("commentCount", -1) ?: -1)
        }, next)
    }

    suspend fun comments(id: String, token: String?): Page<Comment> {
        val j = get("commentThreads", "part" to "snippet", "videoId" to id, "order" to "relevance",
            "textFormat" to "plainText", "maxResults" to "20", "pageToken" to token)
        return Page(j.list().map {
            val s = it.getJSONObject("snippet").getJSONObject("topLevelComment").getJSONObject("snippet")
            Comment(s.getString("authorDisplayName"), s.getString("textDisplay"))
        }, j.next())
    }

    private fun time(iso: String): String = runCatching {
        val s = java.time.Duration.parse(iso).seconds
        if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }.getOrDefault("")
}
