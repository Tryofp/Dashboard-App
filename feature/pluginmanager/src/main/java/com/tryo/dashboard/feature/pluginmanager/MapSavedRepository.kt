package com.tryo.dashboard.feature.pluginmanager

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class SavedMapEntry(
    val mapName: String,
    val routeName: String,
    val uploaderName: String,
    val totalCp: Int,
    val editorName: String,
    val createdAt: String,
    val updatedAt: String,
    val editedAt: String
)

/**
 * Read-only catalogue client for the same Public Map endpoint used by Waypoint.lua.
 * This repository only performs GET requests; it has no upload/update/delete methods.
 */
object MapSavedRepository {
    private const val ENDPOINT =
        "https://tryo-api-staging.yogafajar723.workers.dev/__staging/waypoint-routes?limit=100&policy=collaborative-map-v2"
    private const val CACHE_DURATION_MS = 2 * 60 * 1000L
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile private var cachedEntries: List<SavedMapEntry>? = null
    @Volatile private var cachedAt = 0L

    fun load(forceRefresh: Boolean = false, callback: (List<SavedMapEntry>?, String?) -> Unit) {
        executor.execute {
            val cache = cachedEntries
            if (!forceRefresh && cache != null &&
                System.currentTimeMillis() - cachedAt < CACHE_DURATION_MS
            ) {
                callback(cache, null)
                return@execute
            }

            var connection: HttpURLConnection? = null
            try {
                connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 20000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "Tryo-Dashboard-Android")
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw IllegalStateException("Cloudflare API HTTP $code")
                }

                val root = JSONObject(body)
                val status = root.optString("status")
                if (status.isNotBlank() && !status.equals("success", ignoreCase = true)) {
                    throw IllegalStateException(root.optString("message", "API menolak permintaan."))
                }
                val routes = root.optJSONArray("routes")
                    ?: root.optJSONObject("data")?.optJSONArray("routes")
                    ?: JSONArray()
                val entries = ArrayList<SavedMapEntry>(routes.length())
                for (index in 0 until routes.length()) {
                    val route = routes.optJSONObject(index) ?: continue
                    val routeName = route.optString("RouteName").ifBlank { "Unnamed" }
                    val mapName = route.optString("MapName").ifBlank { routeName }
                    entries.add(
                        SavedMapEntry(
                            mapName = mapName,
                            routeName = routeName,
                            uploaderName = route.optString("UploaderName"),
                            totalCp = route.optInt("TotalCP", 0),
                            editorName = route.optString("EditorName"),
                            createdAt = route.optString("CreatedAt"),
                            updatedAt = route.optString("UpdatedAt"),
                            editedAt = route.optString("EditedAt")
                        )
                    )
                }
                val sorted = entries.sortedWith(
                    compareByDescending<SavedMapEntry> { it.createdAt }
                        .thenBy { it.mapName.lowercase() }
                )
                cachedEntries = sorted
                cachedAt = System.currentTimeMillis()
                callback(sorted, null)
            } catch (error: Exception) {
                callback(null, error.localizedMessage ?: "Public Map gagal dimuat.")
            } finally {
                connection?.disconnect()
            }
        }
    }
}
