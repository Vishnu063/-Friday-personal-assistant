package com.friday.assistant

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Explicit lookup only. The request body never comes from chat, memory or a screen capture. */
internal object ReferenceSearch {
    data class Result(val title: String, val summary: String, val url: String)

    suspend fun search(query: String, hindi: Boolean): List<Result> = withContext(Dispatchers.IO) {
        val host = if (hindi) "hi.wikipedia.org" else "en.wikipedia.org"
        val address = Uri.Builder().scheme("https").authority(host).path("/w/api.php")
            .appendQueryParameter("action", "query").appendQueryParameter("format", "json")
            .appendQueryParameter("formatversion", "2").appendQueryParameter("generator", "search")
            .appendQueryParameter("gsrsearch", query.trim().take(300)).appendQueryParameter("gsrlimit", "3")
            .appendQueryParameter("prop", "extracts").appendQueryParameter("exintro", "1")
            .appendQueryParameter("explaintext", "1").appendQueryParameter("exchars", "520")
            .appendQueryParameter("exlimit", "3").build()
        val connection = URL(address.toString()).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            connection.setRequestProperty("User-Agent", "FridayAndroid/0.8 (https://github.com/Vishnu063/-Friday-personal-assistant)")
            check(connection.responseCode == 200)
            val data = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(4096)
                buildString {
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        check(length + count <= 131072)
                        append(String(buffer, 0, count))
                    }
                }
            }
            val root = JSONObject(data)
            check(!root.has("error"))
            val pages = root.optJSONObject("query")?.optJSONArray("pages") ?: return@withContext emptyList<Result>()
            (0 until pages.length()).map { pages.getJSONObject(it) }.sortedBy { it.optInt("index", 99) }
                .take(3).map { item ->
                    val id = item.getLong("pageid")
                    Result(item.getString("title"), item.optString("extract").take(600), "https://$host/?curid=$id")
                }
        } finally { connection.disconnect() }
    }
}
