package dev.hypermind.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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
    val summary: String? = null,
    val tags: List<String> = emptyList(),
    val thumbnailUrl: String? = null,
)

data class SearchMatch(
    val item: SavedItem,
    val snippet: String,
    val kind: String,
)

enum class SearchMode(val apiValue: String, val label: String) {
    ALL("all", "All"),
    TEXT("text", "Text"),
    IMAGE("image", "Images"),
}

enum class SearchItemType(val apiValue: String, val label: String) {
    ARTICLE("article", "Article"),
    DOCS("docs", "Docs"),
    PAGE("page", "Page"),
    REEL("reel", "Reel"),
    VIDEO("video", "Video"),
    SOCIAL_POST("social_post", "Post"),
    SKILL("skill", "Skill"),
    UI_REFERENCE("ui_reference", "UI reference"),
    REPO("repo", "Repo"),
    DOCUMENT("document", "Document"),
}

/** Result of `POST /v1/auth/login` (ADR 0009): a 30-day session token. */
data class Session(
    val token: String,
    val email: String,
    val displayName: String,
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
    val typeHint: String? = null,
)

class ApiException(
    val statusCode: Int,
    message: String,
    val alreadySaved: Boolean = false,
) : Exception(message)

/** Small API client for the endpoints currently implemented by the backend. */
class ApiClient(baseUrl: String, private val token: String) {
    private val baseUrl = baseUrl.trim().trimEnd('/')

    companion object {
        /** `POST /v1/auth/login`: the server answers 401 for a wrong email or password and 429 after repeated failures. */
        fun login(baseUrl: String, email: String, password: String): Session {
            val body = JSONObject().put("email", email).put("password", password)
            val response = ApiClient(baseUrl, "").request("POST", "/v1/auth/login", jsonBody = body)
            val token = response.optString("token").takeIf(String::isNotBlank)
                ?: throw ApiException(200, "Sign-in response did not include a session token.")
            val user = response.optJSONObject("user")
            return Session(
                token = token,
                email = user?.optString("email").orEmpty(),
                displayName = user?.optString("display_name").orEmpty(),
            )
        }
    }

    /** `POST /v1/auth/logout`: revokes this session token on the server. */
    fun logout() {
        request("POST", "/v1/auth/logout")
    }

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
            items.optJSONObject(index)?.let(::parseItem)
        }
    }

    /** `GET /v1/search`: hybrid meaning + keyword search over the team's saved items. */
    fun search(
        teamId: String,
        query: String,
        mode: SearchMode,
        types: Set<SearchItemType>,
    ): List<SearchMatch> {
        val parameters = mutableListOf(
            "q=${URLEncoder.encode(query, "UTF-8")}",
            "mode=${mode.apiValue}",
            "limit=20",
        )
        val selectedTypes = SearchItemType.values().filter { it in types }
        if (selectedTypes.isNotEmpty()) {
            val encodedTypes = URLEncoder.encode(selectedTypes.joinToString(",") { it.apiValue }, "UTF-8")
            parameters += "types=$encodedTypes"
        }
        val body = request("GET", "/v1/search?${parameters.joinToString("&")}", teamId = teamId)
        val results = body.optJSONArray("results") ?: JSONArray()
        return (0 until results.length()).mapNotNull { index ->
            val result = results.optJSONObject(index) ?: return@mapNotNull null
            val item = result.optJSONObject("item") ?: return@mapNotNull null
            val match = result.optJSONObject("match")
            SearchMatch(
                item = parseItem(item),
                snippet = match?.optionalString("snippet").orEmpty(),
                kind = match?.optString("kind", "body") ?: "body",
            )
        }
    }

    /** `POST /v1/items/{id}/retry`: puts a failed item back in the processing queue. */
    fun retryItem(teamId: String, id: String): SavedItem {
        val response = request("POST", "/v1/items/$id/retry", teamId = teamId)
        return parseItem(response.getJSONObject("item"))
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
        input.typeHint?.let { body.put("type_hint", it) }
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
            if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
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
            summary = item.optionalString("summary"),
            tags = item.stringList("tags"),
            thumbnailUrl = item.optionalString("thumbnail_url"),
        )
    }
}

internal fun JSONObject.optionalString(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf(String::isNotBlank)

internal fun JSONObject.stringList(key: String): List<String> {
    val array = optJSONArray(key) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
}

fun normalizeApiBaseUrl(raw: String): String = raw.trim().trimEnd('/')
