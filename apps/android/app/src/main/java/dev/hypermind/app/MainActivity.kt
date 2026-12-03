package dev.hypermind.app

import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.content.Intent
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Observer
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.UUID
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.concurrent.Executors

private val Ink = Color(0xFF202522)
private val Muted = Color(0xFF727A74)
private val Canvas = Color(0xFFF6F7F3)
private val Green = Color(0xFF2D6A4F)
private val Worker = Executors.newSingleThreadExecutor()
private val MainThread = Handler(Looper.getMainLooper())

private fun ApiClient.getMeWithTransientRetry(): SessionUser {
    var retriesLeft = 2
    var delayMillis = 500L
    while (true) {
        try {
            return getMe()
        } catch (error: ApiException) {
            val retryable = error.statusCode == 0 || error.statusCode == 408 ||
                error.statusCode == 429 || error.statusCode >= 500
            if (!retryable || retriesLeft == 0) throw error
            Thread.sleep(delayMillis)
            retriesLeft--
            delayMillis *= 2
        }
    }
}

class MainActivity : ComponentActivity() {
    private var incomingShare by mutableStateOf<SharedContent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        incomingShare = readSharedContent(intent)
        setContent {
            HyperMindApp(
                incomingShare = incomingShare,
                onShareConsumed = { incomingShare = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingShare = readSharedContent(intent)
    }
}

@Composable
fun HyperMindApp(incomingShare: SharedContent? = null, onShareConsumed: () -> Unit = {}) {
    val context = LocalContext.current
    val defaultApiAddress = remember { defaultApiBaseUrl() }
    var baseUrl by remember { mutableStateOf(defaultApiAddress) }
    var token by remember { mutableStateOf("") }
    var client by remember { mutableStateOf<ApiClient?>(null) }
    var user by remember { mutableStateOf<SessionUser?>(null) }
    var activeTeam by remember { mutableStateOf<Team?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var loadingItems by remember { mutableStateOf(false) }
    var teamMap by remember { mutableStateOf<TeamMap?>(null) }
    var loadingMap by remember { mutableStateOf(false) }
    var mapError by remember { mutableStateOf<String?>(null) }
    var mapRefreshKey by remember { mutableStateOf(0) }
    var selectedMapPoint by remember { mutableStateOf<MapPoint?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    var selectedTab by remember(incomingShare) { mutableStateOf(if (incomingShare != null) "Save" else "Library") }
    val libraryItems = remember { mutableStateListOf<SavedItem>() }
    val preferences = remember(context) {
        context.getSharedPreferences(SaveItemWorker.PREFS, Context.MODE_PRIVATE)
    }
    var lastSaveWorkId by remember {
        mutableStateOf(preferences.getString(SaveItemWorker.KEY_LAST_SAVE_WORK_ID, null))
    }

    DisposableEffect(context, lastSaveWorkId) {
        val id = lastSaveWorkId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (id == null) return@DisposableEffect onDispose { }
        val workInfoLiveData = WorkManager.getInstance(context).getWorkInfoByIdLiveData(id)
        val observer = Observer<WorkInfo?> { info ->
            when (info?.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED, WorkInfo.State.RUNNING -> {
                    notice = "Saving in the background. It will retry when your connection returns."
                    error = null
                }
                WorkInfo.State.SUCCEEDED -> {
                    notice = when (info.outputData.getString(SaveItemWorker.KEY_OUTCOME)) {
                        SaveItemWorker.OUTCOME_DUPLICATE -> "Already saved in this team."
                        else -> "Saved. Processing has started."
                    }
                    error = null
                    refreshKey++
                }
                WorkInfo.State.FAILED -> {
                    error = info.outputData.getString(SaveItemWorker.KEY_MESSAGE)
                        ?: "Couldn't save this item after retries. Check your connection and try again."
                    notice = null
                }
                WorkInfo.State.CANCELLED -> {
                    notice = null
                    error = "Save was cancelled. You can try again."
                }
                null -> Unit
            }
        }
        workInfoLiveData.observeForever(observer)
        onDispose { workInfoLiveData.removeObserver(observer) }
    }

    DisposableEffect(client, activeTeam?.id, selectedTab, mapRefreshKey) {
        val mapClient = client
        val teamId = activeTeam?.id
        if (selectedTab != "Map" || mapClient == null || teamId == null) {
            return@DisposableEffect onDispose { }
        }
        var active = true
        loadingMap = true
        mapError = null
        Worker.execute {
            val result = runCatching { mapClient.getTeamMap(teamId) }
            MainThread.post {
                if (!active) return@post
                loadingMap = false
                result.onSuccess { data ->
                    teamMap = data
                    selectedMapPoint = null
                }.onFailure { failure ->
                    mapError = failure.message ?: "Could not load the team memory map."
                }
            }
        }
        onDispose { active = false }
    }

    fun signOut() {
        client = null
        user = null
        activeTeam = null
        token = ""
        libraryItems.clear()
        teamMap = null
        selectedMapPoint = null
        error = null
        notice = null
        selectedTab = "Library"
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = Canvas) {
            val signedInClient = client
            val team = activeTeam
            if (signedInClient == null || user == null) {
                SignInScreen(
                    baseUrl = baseUrl,
                    onBaseUrlChange = { baseUrl = it },
                    token = token,
                    onTokenChange = { token = it },
                    error = error,
                    busy = busy,
                    connectionHint = if (defaultApiAddress.contains("10.0.2.2")) {
                        "Emulator detected: use http://10.0.2.2:8080."
                    } else {
                        "Phone detected: keep USB connected and run adb reverse tcp:8080 tcp:8080; use http://127.0.0.1:8080."
                    },
                    onSignIn = {
                        val url = normalizeApiBaseUrl(baseUrl)
                        val enteredToken = token.trim()
                        if (url.isBlank() || enteredToken.isBlank()) {
                            error = "Enter the API address and development token."
                        } else {
                            busy = true
                            error = null
                            Worker.execute {
                                val result = runCatching {
                                    val api = ApiClient(url, enteredToken)
                                    api to api.getMeWithTransientRetry()
                                }
                                MainThread.post {
                                    busy = false
                                    result.onSuccess { (api, me) ->
                                        client = api
                                        user = me
                                        activeTeam = me.teams.firstOrNull()
                                        preferences.edit()
                                            .putString(SaveItemWorker.KEY_API_URL, url)
                                            .apply()
                                        error = if (me.teams.isEmpty()) "Your account is not a member of a team yet." else null
                                    }.onFailure { error = it.message ?: "Could not connect to HyperMind." }
                                }
                            }
                        }
                    },
                )
            } else {
                LibraryAndSaveScreen(
                    user = user!!,
                    activeTeam = team,
                    teams = user!!.teams,
                    selectedTab = selectedTab,
                    onTabChange = { selectedTab = it },
                    items = libraryItems,
                    loadingItems = loadingItems,
                    error = error,
                    notice = notice,
                    busy = busy,
                    onTeamChange = {
                        if (it.id != activeTeam?.id) {
                            activeTeam = it
                            teamMap = null
                            selectedMapPoint = null
                            error = null
                            notice = null
                        }
                    },
                    onSignOut = ::signOut,
                    onRefresh = { refreshKey++ },
                    incomingShare = incomingShare,
                    onSave = { input ->
                        val selected = activeTeam
                        if (selected != null) {
                            busy = true
                            error = null
                            notice = null
                            Worker.execute {
                                val result = runCatching {
                                    SaveItemWorker.enqueue(context.applicationContext, token, selected.id, input)
                                }
                                MainThread.post {
                                    busy = false
                                    result.onSuccess { workId ->
                                        preferences.edit()
                                            .putString(SaveItemWorker.KEY_LAST_SAVE_WORK_ID, workId.toString())
                                            .apply()
                                        lastSaveWorkId = workId.toString()
                                        notice = "Saving in the background. It will retry when your connection returns."
                                        selectedTab = "Library"
                                        onShareConsumed()
                                    }.onFailure { error = it.message ?: "Could not save this item." }
                                }
                            }
                        }
                    },
                    teamMap = teamMap,
                    loadingMap = loadingMap,
                    mapError = mapError,
                    selectedMapPoint = selectedMapPoint,
                    onMapRefresh = { mapRefreshKey++ },
                    onMapPointSelected = { selectedMapPoint = it },
                )

                DisposableEffect(signedInClient, team?.id, refreshKey) {
                    var active = true
                    lateinit var poll: Runnable
                    poll = Runnable {
                        val selected = team
                        if (selected != null) {
                            MainThread.post { if (active) loadingItems = true }
                            Worker.execute {
                                val result = runCatching { signedInClient.getItems(selected.id) }
                                MainThread.post {
                                    if (!active) return@post
                                    loadingItems = false
                                    result.onSuccess { latest ->
                                        libraryItems.clear()
                                        libraryItems.addAll(latest)
                                        error = null
                                        if (latest.any { it.status == "queued" || it.status == "processing" }) {
                                            MainThread.postDelayed(poll, 3_000)
                                        }
                                    }.onFailure { failure ->
                                        error = failure.message ?: "Could not load the team library."
                                        val shouldRetry = failure !is ApiException ||
                                            failure.statusCode == 0 ||
                                            failure.statusCode == 408 ||
                                            failure.statusCode == 429 ||
                                            failure.statusCode >= 500
                                        if (shouldRetry) MainThread.postDelayed(poll, 5_000)
                                    }
                                }
                            }
                        }
                    }
                    poll.run()
                    onDispose {
                        active = false
                        MainThread.removeCallbacks(poll)
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInScreen(
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    token: String,
    onTokenChange: (String) -> Unit,
    error: String?,
    busy: Boolean,
    connectionHint: String,
    onSignIn: () -> Unit,
) {
    Scaffold(containerColor = Canvas) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("HYPERMIND", style = MaterialTheme.typography.labelMedium, color = Green, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Connect to your team", style = MaterialTheme.typography.headlineMedium, color = Ink, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text("Development sign-in. The token stays in memory; pending saves keep an encrypted copy until they finish.", color = Muted)
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = baseUrl,
                onValueChange = onBaseUrlChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("API address") },
                singleLine = true,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = token,
                onValueChange = onTokenChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Development token") },
                supportingText = { Text("Get HYPERMIND_DEV_TOKEN privately from the backend developer.") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
            )
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = Color(0xFF9D3F38), style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = onSignIn, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text("Connect")
            }
            Spacer(Modifier.height(10.dp))
            Text(connectionHint, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LibraryAndSaveScreen(
    user: SessionUser,
    activeTeam: Team?,
    teams: List<Team>,
    selectedTab: String,
    onTabChange: (String) -> Unit,
    items: List<SavedItem>,
    loadingItems: Boolean,
    error: String?,
    notice: String?,
    busy: Boolean,
    onTeamChange: (Team) -> Unit,
    onSignOut: () -> Unit,
    onRefresh: () -> Unit,
    incomingShare: SharedContent?,
    onSave: (SaveInput) -> Unit,
    teamMap: TeamMap?,
    loadingMap: Boolean,
    mapError: String?,
    selectedMapPoint: MapPoint?,
    onMapRefresh: () -> Unit,
    onMapPointSelected: (MapPoint?) -> Unit,
) {
    Scaffold(containerColor = Canvas) { contentPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("HYPERMIND", style = MaterialTheme.typography.labelMedium, color = Green, fontWeight = FontWeight.Bold)
                    Text(
                        if (selectedTab == "Map") "Team memory map" else "Team library",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Ink,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                TextButton(onClick = onSignOut) { Text("Sign out") }
            }
            Text("Welcome, ${user.displayName}", color = Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            TeamPicker(teams = teams, activeTeam = activeTeam, onTeamChange = onTeamChange)
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (selectedTab == "Library") Button(onClick = { onTabChange("Library") }) { Text("Library") }
                else OutlinedButton(onClick = { onTabChange("Library") }) { Text("Library") }
                if (selectedTab == "Save") Button(onClick = { onTabChange("Save") }) { Text("Save") }
                else OutlinedButton(onClick = { onTabChange("Save") }) { Text("Save") }
                if (selectedTab == "Map") Button(onClick = { onTabChange("Map") }) { Text("Map") }
                else OutlinedButton(onClick = { onTabChange("Map") }) { Text("Map") }
            }
            Spacer(Modifier.height(12.dp))
            if (error != null) {
                Text(error, color = Color(0xFF9D3F38), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
            }
            if (notice != null) {
                Text(notice, color = Green, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
            }
            if (selectedTab == "Map") {
                TeamMapScreen(
                    data = teamMap,
                    loading = loadingMap,
                    error = mapError,
                    selectedPoint = selectedMapPoint,
                    onRefresh = onMapRefresh,
                    onSelectPoint = onMapPointSelected,
                )
            } else if (selectedTab == "Save") {
                if (activeTeam == null) {
                    Text("Select or join a team before saving items.", color = Muted)
                } else {
                    SaveForm(busy = busy, incomingShare = incomingShare, onSave = onSave)
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("RECENT SAVES", style = MaterialTheme.typography.labelMedium, color = Muted, fontWeight = FontWeight.Bold)
                        Text(activeTeam?.name ?: "Select a team", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onRefresh) { Text("Refresh") }
                }
                Spacer(Modifier.height(8.dp))
                if (teams.isEmpty()) {
                    Text("This account has no team yet. Ask the backend developer to add your development user to a team.", color = Muted)
                } else if (loadingItems && items.isEmpty()) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                } else if (items.isEmpty()) {
                    Text("No items yet. Save a link or note to get started.", color = Muted)
                }
                LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(items, key = { it.id }) { item -> LibraryItemCard(item) }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }
}

@Composable
private fun TeamPicker(teams: List<Team>, activeTeam: Team?, onTeamChange: (Team) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { expanded = true }, enabled = teams.size > 1) {
            Text("Team: ${activeTeam?.name ?: "No team"}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            teams.forEach { team ->
                DropdownMenuItem(
                    text = { Text("${team.name} · ${team.role}") },
                    onClick = { expanded = false; onTeamChange(team) },
                )
            }
        }
    }
}

@Composable
private fun SaveForm(busy: Boolean, incomingShare: SharedContent?, onSave: (SaveInput) -> Unit) {
    var url by remember(incomingShare) { mutableStateOf(incomingShare?.url.orEmpty()) }
    var text by remember(incomingShare) { mutableStateOf(incomingShare?.text.orEmpty()) }
    var sharedText by remember(incomingShare) { mutableStateOf(incomingShare?.sharedText.orEmpty()) }
    var note by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            if (incomingShare != null) "Review what you shared" else "Save a link or a text note",
            style = MaterialTheme.typography.titleLarge,
            color = Ink,
            fontWeight = FontWeight.SemiBold,
        )
        OutlinedTextField(value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Link (optional)") }, singleLine = true)
        OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Text note (optional)") }, minLines = 3)
        if (url.isNotBlank() || sharedText.isNotBlank()) {
            OutlinedTextField(
                value = sharedText,
                onValueChange = { sharedText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Text shared with the link (optional)") },
                minLines = 2,
            )
        }
        OutlinedTextField(value = note, onValueChange = { note = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Why it matters (optional)") }, singleLine = true)
        OutlinedTextField(value = tags, onValueChange = { tags = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Tags, separated by commas") }, singleLine = true)
        Text("Shared links and text are supported. Images and files can be added after backend uploads are available.", color = Muted, style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = {
                val parsedTags = tags.split(',').map { it.trim().removePrefix("#") }.filter { it.isNotBlank() }.distinct().take(20)
                onSave(
                    if (url.isNotBlank()) SaveInput(url = url.trim(), sharedText = sharedText.trim(), note = note.trim(), tags = parsedTags)
                    else SaveInput(text = text.trim(), note = note.trim(), tags = parsedTags),
                )
            },
            enabled = !busy && (url.isNotBlank() xor text.isNotBlank()),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Save to team")
        }
    }
}

@Composable
private fun LibraryItemCard(item: SavedItem) {
    val statusColor = when (item.status) {
        "ready" -> Color(0xFF286447)
        "failed" -> Color(0xFF9D3F38)
        else -> Color(0xFF8A5A14)
    }
    val title = item.title?.takeIf(String::isNotBlank) ?: item.url ?: item.sourceDomain ?: "Saved ${item.type.replace('_', ' ')}"
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.Top) {
            Surface(modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)), color = Color(0xFFE1EDE5), shape = RoundedCornerShape(14.dp)) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                    Text(item.type.firstOrNull()?.uppercase() ?: "?", color = Green, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(item.type.replace('_', ' ').uppercase(), style = MaterialTheme.typography.labelSmall, color = Green, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, color = Ink, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text("${item.savedBy} · ${timeAgo(item.createdAt)}", style = MaterialTheme.typography.bodySmall, color = Muted)
                Spacer(Modifier.height(8.dp))
                Surface(color = statusColor.copy(alpha = 0.10f), shape = CircleShape) {
                    Text(item.status.replaceFirstChar(Char::uppercase), modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = statusColor, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                }
                item.extractionStatus?.let { extraction ->
                    Text("Extraction: $extraction", modifier = Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelSmall, color = Muted)
                }
            }
        }
    }
}

private fun timeAgo(value: String): String {
    return try {
        val age = Duration.between(Instant.parse(value), Instant.now())
        when {
            age.toMinutes() < 1 -> "just now"
            age.toHours() < 1 -> "${age.toMinutes()} min ago"
            age.toDays() < 1 -> "${age.toHours()} hr ago"
            age.toDays() == 1L -> "yesterday"
            else -> "${age.toDays()} days ago"
        }
    } catch (_: DateTimeParseException) {
        "recently"
    }
}

private fun defaultApiBaseUrl(): String {
    val isEmulator = Build.FINGERPRINT.startsWith("generic") ||
        Build.FINGERPRINT.startsWith("unknown") ||
        Build.MODEL.contains("Emulator", ignoreCase = true) ||
        Build.MODEL.contains("Android SDK", ignoreCase = true) ||
        Build.PRODUCT.contains("sdk", ignoreCase = true)
    return if (isEmulator) "http://10.0.2.2:8080" else "http://127.0.0.1:8080"
}

@Preview(showBackground = true)
@Composable
private fun HyperMindPreview() {
    MaterialTheme { SignInScreen("http://127.0.0.1:8080", {}, "", {}, null, false, "Phone setup", {}) }
}
