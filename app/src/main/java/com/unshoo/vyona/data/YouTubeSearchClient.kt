package com.unshoo.vyona.data

import android.util.Log
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import com.unshoo.vyona.VyonaApplication

object YouTubeSearchClient {
    private const val TAG = "YouTubeSearch"
    private const val INNERTUBE_API = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false"

    private val client = VyonaApplication.httpClient

    private fun buildSearchBody(query: String, filterParam: String?): String {
        val context = JSONObject().apply {
            put("client", JSONObject().apply {
                put("clientName", "ANDROID_MUSIC")
                put("clientVersion", "7.16.53")
                put("hl", "en")
                put("gl", "IN")
                put("androidSdkVersion", 33)
            })
        }
        val body = JSONObject().apply {
            put("context", context)
            put("query", query)
            if (!filterParam.isNullOrEmpty()) {
                put("params", filterParam)
            }
        }
        return body.toString()
    }

    suspend fun search(query: String, filter: SearchFilter = SearchFilter.ALL): Result<List<SearchResultItem>> {
        if (query.isBlank()) return Result.success(emptyList())
        return withContext(Dispatchers.IO) {
            try {
                val body = buildSearchBody(query, filter.ytParam)
                val request = Request.Builder()
                    .url(INNERTUBE_API)
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "com.google.android.apps.youtube.music/7.16.53 (Linux; U; Android 13)")
                    .build()
                val response = client.newCall(request).execute()
                val json = response.body?.string() ?: return@withContext Result.success(emptyList())
                val items = parseSearchResults(json)
                Result.success(items)
            } catch (e: Exception) {
                Log.e(TAG, "Search failed", e)
                Result.failure(e)
            }
        }
    }

    private fun parseSearchResults(json: String): List<SearchResultItem> {
        val results = mutableListOf<SearchResultItem>()
        try {
            val root = JsonParser.parseString(json).asJsonObject
            val contents = root
                .getAsJsonObject("contents")
                ?.getAsJsonObject("tabbedSearchResultsRenderer")
                ?.getAsJsonArray("tabs")
                ?.get(0)?.asJsonObject
                ?.getAsJsonObject("tabRenderer")
                ?.getAsJsonObject("content")
                ?.getAsJsonObject("sectionListRenderer")
                ?.getAsJsonArray("contents")
                ?: return results

            for (section in contents) {
                val items = section.asJsonObject
                    ?.getAsJsonObject("musicShelfRenderer")
                    ?.getAsJsonArray("contents")
                    ?: continue
                for (item in items) {
                    val renderer = item.asJsonObject
                        ?.getAsJsonObject("musicResponsiveListItemRenderer")
                        ?: continue
                    parseListItem(renderer)?.let { results.add(it) }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Parse error", e)
        }
        return results
    }

    private fun parseListItem(renderer: com.google.gson.JsonObject): SearchResultItem? {
        try {
            val flexColumns = renderer.getAsJsonArray("flexColumns")
            val title = extractText(flexColumns?.get(0))
            val subtitle = extractText(flexColumns?.get(1))

            if (title.isNullOrBlank()) return null

            val thumbnail = renderer
                .getAsJsonObject("thumbnail")
                ?.getAsJsonObject("musicThumbnailRenderer")
                ?.getAsJsonObject("thumbnail")
                ?.getAsJsonArray("thumbnails")
                ?.lastOrNull()?.asJsonObject
                ?.get("url")?.asString

            val navigationEndpoint = renderer
                .getAsJsonObject("navigationEndpoint")
                ?.getAsJsonObject("browseEndpoint")
            val browseId = navigationEndpoint?.get("browseId")?.asString

            val watchEndpoint = renderer
                .getAsJsonObject("overlay")
                ?.getAsJsonObject("musicItemThumbnailOverlayRenderer")
                ?.getAsJsonObject("content")
                ?.getAsJsonObject("musicPlayButtonRenderer")
                ?.getAsJsonObject("playNavigationEndpoint")
                ?.getAsJsonObject("watchEndpoint")
            val videoId = watchEndpoint?.get("videoId")?.asString

            return if (!videoId.isNullOrBlank()) {
                SearchResultItem.SongItem(VyonaSong(
                    videoId = videoId,
                    title = title,
                    artist = subtitle ?: "Unknown Artist",
                    thumbnailUrl = thumbnail
                ))
            } else if (browseId?.startsWith("UC") == true) {
                SearchResultItem.ArtistItem(VyonaArtist(
                    browseId = browseId,
                    name = title,
                    thumbnailUrl = thumbnail
                ))
            } else if (browseId != null) {
                SearchResultItem.AlbumItem(VyonaAlbum(
                    browseId = browseId,
                    title = title,
                    artist = subtitle ?: "Unknown Artist",
                    thumbnailUrl = thumbnail
                ))
            } else {
                SearchResultItem.SongItem(VyonaSong(
                    videoId = title.hashCode().toString(),
                    title = title,
                    artist = subtitle ?: "Unknown Artist",
                    thumbnailUrl = thumbnail
                ))
            }
        } catch (e: Exception) {
            return null
        }
    }

    private fun extractText(flexColumn: com.google.gson.JsonElement?): String? {
        val runs = flexColumn?.asJsonObject
            ?.getAsJsonObject("musicResponsiveListItemFlexColumnRenderer")
            ?.getAsJsonObject("text")
            ?.getAsJsonArray("runs")
            ?: return null
        val sb = StringBuilder()
        for (run in runs) {
            sb.append(run.asJsonObject.get("text")?.asString ?: "")
        }
        return sb.toString().ifBlank { null }
    }
}
