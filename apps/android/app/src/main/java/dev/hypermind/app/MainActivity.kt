package dev.hypermind.app

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Observer
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.UUID
import java.util.concurrent.Executors

private val Worker = Executors.newSingleThreadExecutor()
private val MainThread = Handler(Looper.getMainLooper())

class MainActivity : ComponentActivity() {
    private var incomingShare by mutableStateOf<SharedContent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        incomingShare = readSharedContent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                scrim = AndroidColor.TRANSPARENT,
                darkScrim = AndroidColor.argb(0x80, 0x1b, 0x1b, 0x1b),
            ),
            navigationBarStyle = SystemBarStyle.light(
                scrim = AndroidColor.argb(0xe6, 0xFF, 0xFF, 0xFF),
                darkScrim = AndroidColor.argb(0x80, 0x1b, 0x1b, 0x1b),
            ),
        )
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
    val preferences = remember(context) {
        context.getSharedPreferences(SaveItemWorker.PREFS, Context.MODE_PRIVATE)
    }
    val sessionTokenStore = remember(context) { SessionTokenStore(context.applicationContext) }
    var baseUrl by remember(defaultApiAddress, preferences) {
        mutableStateOf(
            preferences.getString(SaveItemWorker.KEY_API_URL, null)
                ?.let(::normalizeApiBaseUrl)
                ?: defaultApiAddress,
        )
    }
    var token by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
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
    var searchQuery by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(SearchMode.ALL) }
    var searchTypes by remember { mutableStateOf(emptySet<SearchItemType>()) }
    var searchMatches by remember { mutableStateOf<List<SearchMatch>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var restoringSession by remember { mutableStateOf(true) }
    var selectedTab by remember(incomingShare) {
        mutableStateOf(if (incomingShare != null) AppTab.SAVE else AppTab.LIBRARY)
    }
    var draft by remember(incomingShare) {
        mutableStateOf(
            SaveDraft(
                url = incomingShare?.url.orEmpty(),
                text = incomingShare?.text.orEmpty(),
                sharedText = incomingShare?.sharedText.orEmpty(),
            ),
        )
    }
    var showSignIn by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    var showAttendance by remember { mutableStateOf(false) }
    val libraryItems = remember { mutableStateListOf<SavedItem>() }
    var lastSaveWorkId by remember {
        mutableStateOf(preferences.getString(SaveItemWorker.KEY_LAST_SAVE_WORK_ID, null))
    }

    DisposableEffect(sessionTokenStore, preferences) {
        var active = true
        Worker.execute {
            val result = runCatching {
                val savedToken = sessionTokenStore.read()
                if (savedToken.isNullOrBlank()) {
                    null
                } else {
                    val savedUrl = preferences.getString(SaveItemWorker.KEY_API_URL, null)
                        ?.takeIf(String::isNotBlank)
                        ?: throw IllegalStateException("Saved sign-in session is missing its API address.")
                    val url = normalizeApiBaseUrl(savedUrl)
                    val api = ApiClient(url, savedToken)
                    val me = api.getMe()
                    val savedTeamId = preferences.getString(SaveItemWorker.KEY_TEAM_ID, null)
                    val selectedTeam = me.teams.firstOrNull { it.id == savedTeamId } ?: me.teams.firstOrNull()
                    AuthenticatedSession(url, savedToken, api, me, selectedTeam)
                }
            }
            MainThread.post {
                if (!active) return@post
                restoringSession = false
                result.onSuccess { session ->
                    if (session != null) {
                        baseUrl = session.apiUrl
                        token = session.token
                        client = session.api
                        user = session.user
                        activeTeam = session.team
                        if (session.team == null) {
                            preferences.edit().remove(SaveItemWorker.KEY_TEAM_ID).apply()
                        } else {
                            preferences.edit().putString(SaveItemWorker.KEY_TEAM_ID, session.team.id).apply()
                        }
                        showSignIn = false
                        error = if (session.user.teams.isEmpty()) {
                            "Your account is not a member of a team yet."
                        } else {
                            null
                        }
                    } else {
                        showSignIn = true
                    }
                }.onFailure { failure ->
                    error = failure.message ?: "Could not restore your sign-in session."
                    showSignIn = true
                }
            }
        }
        onDispose { active = false }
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

    fun signOut() {
        val clientToLogout = client
        val storageError = runCatching { sessionTokenStore.clear() }.exceptionOrNull()
        preferences.edit().remove(SaveItemWorker.KEY_TEAM_ID).apply()
        client = null
        user = null
        activeTeam = null
        token = ""
        libraryItems.clear()
        teamMap = null
        selectedMapPoint = null
        error = storageError?.message
        notice = null
        selectedTab = AppTab.LIBRARY
        showSignIn = true
        if (clientToLogout != null) {
            Worker.execute {
                val result = runCatching { clientToLogout.logout() }
                MainThread.post {
                    result.onFailure { failure ->
                        error = failure.message ?: "Could not revoke the signed-in session."
                    }
                }
            }
        }
    }

    val signedInClient = client
    val signedIn = signedInClient != null && user != null
    val team = activeTeam

    DisposableEffect(signedInClient, team?.id, selectedTab, searchQuery, searchMode, searchTypes) {
        val query = searchQuery.trim()
        if (signedInClient == null || team == null || selectedTab != AppTab.SEARCH || query.isBlank()) {
            searchMatches = null
            searching = false
            searchError = null
            return@DisposableEffect onDispose { }
        }
        var active = true
        searchMatches = null
        searching = true
        searchError = null
        Worker.execute {
            val result = runCatching { signedInClient.search(team.id, query, searchMode, searchTypes) }
            MainThread.post {
                if (!active) return@post
                searching = false
                result.onSuccess { searchMatches = it }
                    .onFailure { searchError = it.message ?: "Could not search the team library." }
            }
        }
        onDispose { active = false }
    }

    if (signedInClient != null) {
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

    if (signedInClient != null && team != null && selectedTab == AppTab.MAP) {
        DisposableEffect(signedInClient, team.id, mapRefreshKey) {
            var active = true
            loadingMap = true
            mapError = null
            Worker.execute {
                val result = runCatching { signedInClient.getTeamMap(team.id) }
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
    }

    MaterialTheme(colorScheme = HyperColors) {
        Surface(modifier = Modifier.fillMaxSize(), color = Background) {
            BackHandler(enabled = showProfile || (showSignIn && signedIn)) {
                if (signedIn) showSignIn = false
                showProfile = false
                error = null
            }
            if (showAttendance) {
                AttendanceDemoApp(onExit = { showAttendance = false })
            } else {
                HyperMindShell(
                    tab = selectedTab,
                    onTabChange = { selectedTab = it },
                    signedIn = signedIn,
                    items = if (signedInClient != null) libraryItems else sampleItems,
                    loading = loadingItems,
                    error = if (signedIn) error else null,
                    notice = if (signedIn) notice else null,
                    busy = busy,
                    teamName = if (signedIn) team?.name else "root",
                    map = teamMap,
                    loadingMap = loadingMap,
                    mapError = mapError,
                    selectedMapPoint = selectedMapPoint,
                    draft = draft,
                    onDraftChange = { draft = it },
                    onOpenProfile = { showProfile = true },
                    onOpenSignIn = { showSignIn = true },
                    onRefresh = { refreshKey++ },
                    onSave = { input ->
                        val selected = team
                        if (selected == null) {
                            error = "Your account is not a member of a team yet."
                        } else {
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
                                        draft = SaveDraft()
                                        selectedTab = AppTab.LIBRARY
                                        onShareConsumed()
                                    }.onFailure { error = it.message ?: "Could not save this item." }
                                }
                            }
                        }
                    },
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    searchMode = searchMode,
                    onSearchModeChange = { searchMode = it },
                    searchTypes = searchTypes,
                    onSearchTypesChange = { searchTypes = it },
                    searchMatches = searchMatches,
                    searching = searching,
                    searchError = searchError,
                    onRetry = { item ->
                        val selected = team
                        val api = signedInClient
                        if (selected == null || api == null) {
                            error = "Sign in to retry this item."
                        } else {
                            Worker.execute {
                                val result = runCatching { api.retryItem(selected.id, item.id) }
                                MainThread.post {
                                    result.onSuccess {
                                        error = null
                                        notice = "Retry started."
                                        refreshKey++
                                    }.onFailure { failure ->
                                        error = failure.message ?: "Could not retry this item."
                                    }
                                }
                            }
                        }
                    },
                    onMapRefresh = { mapRefreshKey++ },
                    onMapPointSelected = { selectedMapPoint = it },
                )

                if (showSignIn) {
                    SignInSheet(
                        baseUrl = baseUrl,
                        onBaseUrlChange = { baseUrl = it },
                        email = email,
                        onEmailChange = { email = it },
                        password = password,
                        onPasswordChange = { password = it },
                        error = error,
                        busy = busy || restoringSession,
                        showCloseButton = signedIn,
                        initialConnection = !signedIn,
                        connectionHint = if (defaultApiAddress.contains("10.0.2.2")) {
                            "Emulator detected: use http://10.0.2.2:8080."
                        } else {
                            "Phone detected: keep USB connected and run adb reverse tcp:8080 tcp:8080; use http://127.0.0.1:8080."
                        },
                        onSignIn = {
                            val url = normalizeApiBaseUrl(baseUrl)
                            val enteredEmail = email.trim()
                            val enteredPassword = password
                            if (url.isBlank() || enteredEmail.isBlank() || enteredPassword.isBlank()) {
                                error = "Enter the API address, email, and password."
                            } else {
                                busy = true
                                error = null
                                Worker.execute {
                                    val result = runCatching {
                                        val session = ApiClient.login(url, enteredEmail, enteredPassword)
                                        val api = ApiClient(url, session.token)
                                        val me = api.getMe()
                                        val selectedTeamId = preferences.getString(SaveItemWorker.KEY_TEAM_ID, null)
                                        val selectedTeam = me.teams.firstOrNull { it.id == selectedTeamId }
                                            ?: me.teams.firstOrNull()
                                        val editor = preferences.edit().putString(SaveItemWorker.KEY_API_URL, url)
                                        if (selectedTeam == null) {
                                            editor.remove(SaveItemWorker.KEY_TEAM_ID)
                                        } else {
                                            editor.putString(SaveItemWorker.KEY_TEAM_ID, selectedTeam.id)
                                        }
                                        if (!editor.commit()) {
                                            throw IllegalStateException("Could not save your connection settings.")
                                        }
                                        sessionTokenStore.save(session.token)
                                        AuthenticatedSession(url, session.token, api, me, selectedTeam)
                                    }
                                    MainThread.post {
                                        busy = false
                                        result.onSuccess { session ->
                                            baseUrl = session.apiUrl
                                            token = session.token
                                            password = ""
                                            client = session.api
                                            user = session.user
                                            activeTeam = session.team
                                            error = if (session.user.teams.isEmpty()) {
                                                "Your account is not a member of a team yet."
                                            } else {
                                                null
                                            }
                                            showSignIn = false
                                        }.onFailure { error = it.message ?: "Could not connect to HyperMind." }
                                    }
                                }
                            }
                        },
                        onClose = {
                            showSignIn = false
                            error = null
                        },
                    )
                }

                if (showProfile) {
                    ProfileDialog(
                        signedIn = signedIn,
                        displayName = user?.displayName.orEmpty(),
                        team = team,
                        teams = user?.teams.orEmpty(),
                        onSignIn = {
                            showProfile = false
                            showSignIn = true
                        },
                        onSignOut = {
                            showProfile = false
                            signOut()
                        },
                        onTeamChange = {
                            if (it.id != activeTeam?.id) {
                                activeTeam = it
                                if (!preferences.edit()
                                        .putString(SaveItemWorker.KEY_TEAM_ID, it.id)
                                        .commit()
                                ) {
                                    error = "Could not save the selected team."
                                }
                                teamMap = null
                                selectedMapPoint = null
                                error = null
                                notice = null
                            }
                        },
                        onDismiss = { showProfile = false },
                    )
                }
            }
        }
    }
}

private data class AuthenticatedSession(
    val apiUrl: String,
    val token: String,
    val api: ApiClient,
    val user: SessionUser,
    val team: Team?,
)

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
    MaterialTheme(colorScheme = HyperColors) {
        HyperMindShell(
            tab = AppTab.LIBRARY,
            onTabChange = {},
            signedIn = false,
            items = sampleItems,
            loading = false,
            error = null,
            notice = null,
            busy = false,
            teamName = "root",
            map = null,
            loadingMap = false,
            mapError = null,
            selectedMapPoint = null,
            draft = SaveDraft(),
            onDraftChange = {},
            onOpenProfile = {},
            onOpenSignIn = {},
            onRefresh = {},
            onSave = {},
            onMapRefresh = {},
            onMapPointSelected = {},
            searchQuery = "",
            onSearchQueryChange = {},
            searchMode = SearchMode.ALL,
            onSearchModeChange = {},
            searchTypes = emptySet(),
            onSearchTypesChange = {},
            searchMatches = null,
            searching = false,
            searchError = null,
            onRetry = {},
        )
    }
}
