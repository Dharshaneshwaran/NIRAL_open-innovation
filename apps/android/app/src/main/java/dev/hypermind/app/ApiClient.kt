package dev.hypermind.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Team(val id: String, val name: String, val role: String)

data class SessionUser(
    val userId: String,
    val displayName: String,
    val teams: List<Team>,
)

data class SavedItem(
    val id: String,
    val type: String,
    val status: String,
    val extractionStatus: String?,
    val title: String?,
    val sourceDomain: String?,
    val url: String?,
    val savedBy: String,
    val createdAt: String,
)

data class MapCluster(
    val id: String,
    val label: String,
    val keywords: List<String>,
    val size: Int,
)

data class MapPoint(
    val id: String,
    val x: Float,
    val y: Float,
    val clusterId: String?,
    val type: String,
    val title: String?,
)

data class TeamMap(
    val clusters: List<MapCluster>,
    val points: List<MapPoint>,
    val pendingCount: Int,
)

data class SaveInput(
    val url: String? = null,
    val text: String? = null,
    val note: String? = null,
    val sharedText: String? = null,
    val tags: List<String> = emptyList(),
)

class ApiException(
    val statusCode: Int,
    message: String,
    val alreadySaved: Boolean = false,
) : Exception(message)

/** Small API client for the endpoints currently implemented by the backend. */
class ApiClient(baseUrl: String, private val token: String) {
    private val baseUrl = baseUrl.trim().trimEnd('/')

    fun getMe(): SessionUser {
        val body = request("GET", "/v1/me")
        val teamsJson = body.optJSONArray("teams") ?: JSONArray()
        val teams = (0 until teamsJson.length()).mapNotNull { index ->
            val team = teamsJson.optJSONObject(index) ?: return@mapNotNull null
            Team(
                id = team.optString("id"),
                name = team.optString("name", "Team"),
                role = team.optString("role", "member"),
            ).takeIf { it.id.isNotBlank() }
        }
        return SessionUser(
            userId = body.optString("user_id"),
            displayName = body.optString("display_name", "Team member"),
            teams = teams,
        )
    }

    fun getItems(teamId: String): List<SavedItem> {
        val body = request("GET", "/v1/items?limit=30", teamId = teamId)
        val items = body.optJSONArray("items") ?: JSONArray()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val savedBy = item.optJSONObject("saved_by")
            SavedItem(
                id = item.optString("id"),
                type = item.optString("type", "unknown"),
                status = item.optString("status", "queued"),
                extractionStatus = item.optionalString("extraction_status"),
                title = item.optionalString("title"),
                sourceDomain = item.optionalString("source_domain"),
                url = item.optionalString("url"),
                savedBy = savedBy?.optString("display_name", "Team member") ?: "Team member",
                createdAt = item.optString("created_at"),
            ).takeIf { it.id.isNotBlank() }
        }
    }

    fun getTeamMap(teamId: String): TeamMap {
        val body = try {
            request("GET", "/v1/map", teamId = teamId)
        } catch (error: ApiException) {
            if (error.statusCode == 404) {
                throw ApiException(404, "The backend does not provide the team map endpoint yet.")
            }
            throw error
        }
        val clustersJson = body.optJSONArray("clusters") ?: JSONArray()
        val clusters = (0 until clustersJson.length()).mapNotNull { index ->
            val cluster = clustersJson.optJSONObject(index) ?: return@mapNotNull null
            val keywordsJson = cluster.optJSONArray("keywords") ?: JSONArray()
            MapCluster(
                id = cluster.optString("id"),
                label = cluster.optString("label", "Related items"),
                keywords = (0 until keywordsJson.length()).mapNotNull { keywordsJson.optString(it).takeIf(String::isNotBlank) },
                size = cluster.optInt("size"),
            ).takeIf { it.id.isNotBlank() }
        }
        val pointsJson = body.optJSONArray("points") ?: JSONArray()
        val points = (0 until pointsJson.length()).mapNotNull { index ->
            val point = pointsJson.optJSONObject(index) ?: return@mapNotNull null
            MapPoint(
                id = point.optString("id"),
                x = point.optDouble("x").toFloat(),
                y = point.optDouble("y").toFloat(),
                clusterId = point.optionalString("cluster_id"),
                type = point.optString("type", "unknown"),
                title = point.optionalString("title"),
            ).takeIf { it.id.isNotBlank() }
        }
        return TeamMap(clusters, points, body.optInt("pending_count"))
    }

    fun createItem(teamId: String, input: SaveInput): SavedItem {
        val body = JSONObject()
        input.url?.let { body.put("url", it) }
        input.text?.let { body.put("text", it) }
        input.note?.takeIf(String::isNotBlank)?.let { body.put("note", it) }
        input.sharedText?.takeIf(String::isNotBlank)?.let { body.put("shared_text", it) }
        body.put("tags", JSONArray(input.tags))
        val response = request("POST", "/v1/items", teamId = teamId, jsonBody = body)
        return parseItem(response.getJSONObject("item"))
    }

    private fun request(
        method: String,
        path: String,
        teamId: String? = null,
        jsonBody: JSONObject? = null,
    ): JSONObject {
        val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $token")
            teamId?.let { setRequestProperty("X-Team-Id", it) }
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }

        try {
            if (jsonBody != null) {
                connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(jsonBody.toString()) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val response = runCatching { JSONObject(responseText) }.getOrNull()
            if (status !in 200..299) {
                val error = response?.optJSONObject("error")
                val message = error?.optString("message")?.takeIf(String::isNotBlank)
                    ?: "Request failed ($status)"
                val details = error?.optJSONObject("details")
                if (error?.optString("code") == "duplicate") {
                    val existingId = details?.optString("existing_item_id")
                    throw ApiException(
                        status,
                        "Already saved in this team${existingId?.let { " (item $it)" } ?: ""}",
                        alreadySaved = true,
                    )
                }
                throw ApiException(status, message)
            }
            return response ?: JSONObject()
        } catch (error: IOException) {
            throw ApiException(
                0,
                "Can't reach the API at $baseUrl. Start the backend on your computer and check the USB port forward.",
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun parseItem(item: JSONObject): SavedItem {
        val savedBy = item.optJSONObject("saved_by")
        return SavedItem(
            id = item.optString("id"),
            type = item.optString("type", "unknown"),
            status = item.optString("status", "queued"),
            extractionStatus = item.optionalString("extraction_status"),
            title = item.optionalString("title"),
            sourceDomain = item.optionalString("source_domain"),
            url = item.optionalString("url"),
            savedBy = savedBy?.optString("display_name", "Team member") ?: "Team member",
            createdAt = item.optString("created_at"),
        )
    }
}

internal fun JSONObject.optionalString(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf(String::isNotBlank)

fun normalizeApiBaseUrl(raw: String): String = raw.trim().trimEnd('/')
