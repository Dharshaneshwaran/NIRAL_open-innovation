package dev.hypermind.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

internal val Background = Color(0xFFF2F2F7)
internal val Indigo = Color(0xFF5856D6)
private val TextPrimary = Color(0xFF111114)
private val TextSecondary = Color(0xFF8E8E93)
private val TextTertiary = Color(0xFF636366)
private val Placeholder = Color(0xFFC7C7CC)
private val Separator = Color(0xFFF0F0F5)
private val ThumbBackground = Color(0xFFE9E9EB)
private val ThumbIcon = Color(0xFFAEAEB2)
private val BarIdle = Color(0xFF8E8E93)
private val Success = Color(0xFF2E8B57)
private val Danger = Color(0xFFD7322F)

internal val HyperColors = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    surface = Color.White,
    onSurface = TextPrimary,
    background = Background,
    onBackground = TextPrimary,
            )

internal enum class AppTab(val label: String) {
    LIBRARY("Library"),
    SEARCH("Search"),
    SAVE("Save"),
    COLLECTIONS("Collections"),
    MAP("Map"),
}

internal data class SaveDraft(
    val url: String = "",
    val text: String = "",
    val sharedText: String = "",
    val note: String = "",
    val tags: String = "",
    val typeHint: String = "unknown",
) {
    val canSave: Boolean get() = url.isNotBlank() xor text.isNotBlank()

    fun toInput(): SaveInput {
        val parsedTags = tags.split(',').map { it.trim().removePrefix("#") }.filter { it.isNotBlank() }.distinct().take(20)
        val hint = typeHint.takeIf { it != "unknown" }
        return if (url.isNotBlank()) {
            // shortcut: the worker reads skill files only from text, so a link is saved without the skill hint; send it once links to .md files are supported.
            SaveInput(url = url.trim(), sharedText = sharedText.trim(), note = note.trim(), tags = parsedTags, typeHint = hint?.takeIf { it != "skill" })
        } else {
            SaveInput(text = text.trim(), note = note.trim(), tags = parsedTags, typeHint = hint)
        }
    }
}

/** Item types the API accepts as `type_hint` (api/openapi.yaml ItemType). */
private val typeHints = listOf(
    "unknown" to "Unknown",
    "reel" to "Reel",
    "video" to "Video",
    "social_post" to "Social post",
    "article" to "Article",
    "docs" to "Docs",
    "skill" to "Skill",
    "ui_reference" to "UI reference",
    "repo" to "Repo",
    "document" to "Document",
    "page" to "Page",
)

private fun typeHintLabel(value: String): String = typeHints.firstOrNull { it.first == value }?.second ?: "Unknown"

private fun sampleItem(id: String, type: String, title: String, domain: String?, url: String?) = SavedItem(
    id = id,
    type = type,
    status = "ready",
    extractionStatus = null,
    title = title,
    sourceDomain = domain,
    url = url,
    savedBy = "you",
    createdAt = "2026-12-04T02:00:00Z",
)

internal val sampleItems = listOf(
    sampleItem(
        "sample-1",
        "link",
        "tailwindlabs/tailwindcss: A utility-first CSS framework for building custom user interfaces",
        "github.com",
        "https://github.com/tailwindlabs/tailwindcss",
    ),
    sampleItem("sample-2", "page", "HyperMindShareFlow-Check2026-12-04", null, "https://example.com/HyperMindShareFlow-Check2026-12-04"),
    sampleItem("sample-3", "image", "Weekend with the family \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67", "instagram.com", "https://instagram.com"),
    sampleItem("sample-4", "image", "\u201CBehind every shot, there's a story untold.\u201D\u2728", "instagram.com", "https://instagram.com"),
    sampleItem(
        "sample-5",
        "link",
        "DietrichGebert/ponytail: Makes your AI agent think like the lazy programmer",
        "github.com",
        "https://github.com/DietrichGebert/ponytail",
    ),
)

private val FilterIcon: IconDrawing = { color ->
    line(color, 4f to 7f, 20f to 7f)
    line(color, 7f to 12f, 17f to 12f)
    line(color, 10f to 17f, 14f to 17f)
}

private val PersonIcon: IconDrawing = { color ->
    ring(color, 12f, 9.2f, 3.3f)
    drawArc(color, 195f, 150f, false, Offset(5.2f, 13.2f), Size(13.6f, 11f), style = IconStroke)
}

private val XIcon: IconDrawing = { color ->
    line(color, 7f to 7f, 17f to 17f)
    line(color, 17f to 7f, 7f to 17f)
}

private val ChevronRightIcon: IconDrawing = { color -> line(color, 9f to 5f, 16f to 12f, 9f to 19f) }

private val ChevronDownIcon: IconDrawing = { color -> line(color, 7f to 10f, 12f to 15f, 17f to 10f) }

private val LinkIcon: IconDrawing = { color ->
    rotate(-45f, pivot = Offset(12f, 12f)) {
        box(color, 8.5f, 4.5f, 15.5f, 12f, 3.5f)
        box(color, 8.5f, 12f, 15.5f, 19.5f, 3.5f)
    }
}

private val NoteIcon: IconDrawing = { color ->
    line(color, 6f to 7.5f, 18f to 7.5f)
    line(color, 6f to 12f, 18f to 12f)
    line(color, 6f to 16.5f, 13f to 16.5f)
}

private val PhotoIcon: IconDrawing = { color ->
    box(color, 3.5f, 4.5f, 20.5f, 19.5f, 3f)
    ring(color, 8.5f, 9.3f, 1.6f)
    line(color, 4.5f to 17f, 9.5f to 12f, 13.5f to 16f, 16f to 13.5f, 20f to 17f)
}

private val LibraryIcon: IconDrawing = { color ->
    box(color, 4f, 4f, 10.5f, 10.5f, 2f)
    box(color, 13.5f, 4f, 20f, 10.5f, 2f)
    box(color, 4f, 13.5f, 10.5f, 20f, 2f)
    box(color, 13.5f, 13.5f, 20f, 20f, 2f)
}

private val SearchIcon: IconDrawing = { color ->
    ring(color, 11f, 11f, 6.5f)
    line(color, 15.8f to 15.8f, 20.5f to 20.5f)
}

private val PlusCircleIcon: IconDrawing = { color ->
    ring(color, 12f, 12f, 8.5f)
    drawLine(color, Offset(12f, 7.5f), Offset(12f, 16.5f), 1.8f, cap = StrokeCap.Round)
    drawLine(color, Offset(7.5f, 12f), Offset(16.5f, 12f), 1.8f, cap = StrokeCap.Round)
}

private val CollectionsIcon: IconDrawing = { color ->
    line(color, 3.5f to 17f, 3.5f to 7f, 9.5f to 7f, 11.5f to 9.5f, 20.5f to 9.5f, 20.5f to 17f, close = true)
}

private val MapIcon: IconDrawing = { color ->
    ring(color, 12f, 5.8f, 2.1f)
    ring(color, 5f, 18f, 2.1f)
    ring(color, 12f, 18f, 2.1f)
    ring(color, 19f, 18f, 2.1f)
    line(color, 12f to 8f, 12f to 12f)
    line(color, 5f to 12f, 19f to 12f)
    line(color, 5f to 12f, 5f to 15.8f)
    line(color, 12f to 12f, 12f to 15.8f)
    line(color, 19f to 12f, 19f to 15.8f)
}

private val FileIcon: IconDrawing = { color ->
    line(color, 6.5f to 3.5f, 13f to 3.5f, 17.5f to 8f, 17.5f to 20.5f, 6.5f to 20.5f, close = true)
    line(color, 13f to 3.5f, 13f to 8f, 17.5f to 8f)
    line(color, 9f to 13f, 15f to 13f)
    line(color, 9f to 16.5f, 15f to 16.5f)
}

private val UpDownIcon: IconDrawing = { color ->
    line(color, 8f to 9.5f, 12f to 5.5f, 16f to 9.5f)
    line(color, 8f to 14.5f, 12f to 18.5f, 16f to 14.5f)
}

private fun AppTab.drawing(): IconDrawing = when (this) {
    AppTab.LIBRARY -> LibraryIcon
    AppTab.SEARCH -> SearchIcon
    AppTab.SAVE -> PlusCircleIcon
    AppTab.COLLECTIONS -> CollectionsIcon
    AppTab.MAP -> MapIcon
}

private fun statusLabel(status: String): String = when (status) {
    "ready" -> "Ready"
    "processing" -> "Processing"
    "queued" -> "Queued"
    "failed" -> "Failed"
    else -> status.replaceFirstChar { it.uppercaseChar() }
}

private fun statusColors(status: String): Pair<Color, Color> = when (status) {
    "ready" -> Color(0xFF2FA855) to Color(0xFFE6F6EC)
    "processing" -> Color(0xFFB77800) to Color(0xFFFFF4DD)
    "queued" -> Color(0xFF3B6FE0) to Color(0xFFE8EEFC)
    "partial" -> Color(0xFFB77800) to Color(0xFFFFF4DD)
    "failed" -> Danger to Color(0xFFFDE9EB)
    else -> TextSecondary to Background
}

private fun SavedItem.displayTitle(): String =
    title?.takeIf(String::isNotBlank) ?: url ?: sourceDomain ?: "Saved ${type.replace('_', ' ')}"

private fun openItem(context: Context, item: SavedItem, onUnavailable: (String) -> Unit) {
    val url = item.url
    if (url.isNullOrBlank()) {
        onUnavailable("Opening this ${item.type.replace('_', ' ')}")
        return
    }
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { onUnavailable("Opening this link") }
}

@Composable
internal fun HyperMindShell(
    tab: AppTab,
    onTabChange: (AppTab) -> Unit,
    signedIn: Boolean,
    items: List<SavedItem>,
    loading: Boolean,
    error: String?,
    notice: String?,
    busy: Boolean,
    teamName: String?,
    map: TeamMap?,
    loadingMap: Boolean,
    mapError: String?,
    selectedMapPoint: MapPoint?,
    webMapUrl: String?,
    draft: SaveDraft,
    onDraftChange: (SaveDraft) -> Unit,
    onOpenProfile: () -> Unit,
    onOpenSignIn: () -> Unit,
    onRefresh: () -> Unit,
    onSave: (SaveInput) -> Unit,
    onMapRefresh: () -> Unit,
    onMapPointSelected: (MapPoint?) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchMode: SearchMode,
    onSearchModeChange: (SearchMode) -> Unit,
    searchTypes: Set<SearchItemType>,
    onSearchTypesChange: (Set<SearchItemType>) -> Unit,
    searchMatches: List<SearchMatch>?,
    searching: Boolean,
    searchError: String?,
    onRetry: (SavedItem) -> Unit,
) {
    val snacks = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var statusFilter by remember { mutableStateOf<String?>(null) }
    val bottomSpace = 80.dp
    val unavailable: (String) -> Unit = { name ->
        scope.launch { snacks.showSnackbar("$name isn't part of this design yet.") }
    }
    val visibleItems = if (statusFilter == null) items else items.filter { it.status == statusFilter }
    val libraryMessage = error ?: notice

    LaunchedEffect(libraryMessage, tab) {
        if (libraryMessage != null && tab == AppTab.LIBRARY) snacks.showSnackbar(libraryMessage)
    }

    SystemBarIcons(darkIcons = true)
    Box(modifier = Modifier.fillMaxSize().background(Background)) {
        when (tab) {
            AppTab.LIBRARY -> LibraryScreen(
                    items = visibleItems,
                    signedIn = signedIn,
                    teamName = teamName,
                    loading = loading,
                    error = error,
                    notice = notice,
                    statusFilter = statusFilter,
                    onFilterChange = { statusFilter = it },
                    bottomSpace = bottomSpace,
                    onOpenProfile = onOpenProfile,
                    onOpenSignIn = onOpenSignIn,
                    onRefresh = onRefresh,
                    onRetry = onRetry,
                    onUnavailable = unavailable,
                )
            AppTab.SEARCH -> SearchScreen(
                    signedIn = signedIn,
                    items = items,
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    mode = searchMode,
                    onModeChange = onSearchModeChange,
                    types = searchTypes,
                    onTypesChange = onSearchTypesChange,
                    matches = searchMatches,
                    searching = searching,
                    error = searchError,
                    bottomSpace = bottomSpace,
                    onUnavailable = unavailable,
                )
            AppTab.SAVE -> SaveScreen(
                    draft = draft,
                    onDraftChange = onDraftChange,
                    signedIn = signedIn,
                    busy = busy,
                    error = error,
                    notice = notice,
                    bottomSpace = bottomSpace,
                    onSubmit = { if (signedIn) onSave(draft.toInput()) else onOpenSignIn() },
                    onUnavailable = unavailable,
                )
            AppTab.COLLECTIONS -> CollectionsScreen(onUnavailable = unavailable)
            AppTab.MAP -> MapScreen(
                    signedIn = signedIn,
                    webMapUrl = webMapUrl,
                    map = map,
                    loading = loadingMap,
                    error = mapError,
                    selectedMapPoint = selectedMapPoint,
                    onRefresh = onMapRefresh,
                    onSelectPoint = onMapPointSelected,
                    bottomSpace = bottomSpace,
                )
        }
        SnackbarHost(
            hostState = snacks,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = bottomSpace),
        )
        IosTabBar(
            tab = tab,
            onTabChange = onTabChange,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun IosTabBar(
    tab: AppTab,
    onTabChange: (AppTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().background(Color.White)) {
        Divider(inset = false)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 5.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTab.entries.forEach { item ->
                val selected = item == tab
                val tint = if (selected) Indigo else BarIdle
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onTabChange(item) }
                        .padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(item.drawing(), tint, Modifier.size(22.dp))
                    Spacer(Modifier.height(3.dp))
                    Label(item.label, tint, 10, weight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ToolbarButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun ProfileButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(PersonIcon, TextSecondary, Modifier.size(26.dp))
    }
}

@Composable
private fun ScreenTitle(text: String) {
    Label(
        text,
        TextPrimary,
        34,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        weight = FontWeight.Bold,
    )
}

@Composable
private fun SectionLabel(text: String) {
    Label(text, TextTertiary, 15, weight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 32.dp))
}

@Composable
private fun FormCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White),
    ) {
        content()
    }
}

@Composable
private fun Divider(inset: Boolean = true) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (inset) 16.dp else 0.dp)
            .height(1.dp)
            .background(Separator),
    )
}

@Composable
private fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    minLines: Int = 1,
    keyboard: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding),
        textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, lineHeight = 20.sp),
        cursorBrush = SolidColor(Indigo),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        minLines = minLines,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        decorationBox = { innerTextField ->
            Box {
                if (value.isEmpty()) Label(placeholder, Placeholder, 15)
                innerTextField()
            }
        },
    )
}

@Composable
private fun Notice(text: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.1f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Label(text, color, 13, weight = FontWeight.Medium)
    }
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit, busy: Boolean = false) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) Indigo else Indigo.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
        else Label(text, Color.White, 16, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun Chip(text: String, colors: Pair<Color, Color>, onClick: (() -> Unit)? = null) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.second)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Label(text, colors.first, 11, weight = FontWeight.Medium, maxLines = 1)
    }
}

/** Small in-memory cache for thumbnails; the server's signed URLs are fetched off the main thread. */
private object Thumbnails {
    private val cache = LinkedHashMap<String, ImageBitmap>(32, 0.75f, true)

    @Synchronized
    fun cached(url: String): ImageBitmap? = cache[url]

    @Synchronized
    fun keep(url: String, bitmap: ImageBitmap) {
        cache[url] = bitmap
        while (cache.size > 60) cache.remove(cache.keys.first())
    }

    fun fetch(url: String, targetPx: Int): ImageBitmap? = runCatching {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
        }
        try {
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.isEmpty() || bytes.size > 8_000_000) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetPx && bounds.outHeight / (sample * 2) >= targetPx) sample *= 2
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}

@Composable
private fun Thumbnail(item: SavedItem, modifier: Modifier = Modifier) {
    val looksLikeImage = item.type.contains("image") || item.type == "ui_reference" ||
        item.sourceDomain?.contains("instagram", ignoreCase = true) == true
    val url = item.thumbnailUrl
    val density = LocalDensity.current
    var image by remember(url) { mutableStateOf(if (url == null) null else Thumbnails.cached(url)) }
    if (image != null) {
        Image(
            bitmap = image!!,
            contentDescription = null,
            modifier = modifier.clip(RoundedCornerShape(14.dp)),
            contentScale = ContentScale.Crop,
        )
        return
    }
    if (url != null) {
        LaunchedEffect(url) {
            val target = with(density) { 58.dp.roundToPx() * 2 }
            val loaded = withContext(Dispatchers.IO) { Thumbnails.fetch(url, target) }
            if (loaded != null) {
                Thumbnails.keep(url, loaded)
                image = loaded
            }
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (looksLikeImage) {
                    Brush.linearGradient(listOf(Color(0xFF5B4B8A), Color(0xFFE0846A)))
                } else {
                    SolidColor(ThumbBackground)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val drawing = when {
            looksLikeImage -> PhotoIcon
            item.url != null -> LinkIcon
            else -> NoteIcon
        }
        Icon(drawing, if (looksLikeImage) Color.White.copy(alpha = 0.85f) else ThumbIcon, Modifier.size(26.dp))
    }
}

@Composable
private fun SearchResultRow(
    item: SavedItem,
    snippet: String,
    kind: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(item, Modifier.padding(start = 16.dp).size(64.dp))
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Label(item.displayTitle(), TextPrimary, 16, weight = FontWeight.SemiBold, maxLines = 2)
            Label(snippet, TextSecondary, 14, maxLines = 3)
            Label(kind, Indigo, 12, maxLines = 1)
        }
        Icon(
            ChevronRightIcon,
            Color(0xFFC7C7CC),
            Modifier.padding(end = 16.dp).size(15.dp),
        )
    }
}

@Composable
private fun LibraryItemRow(
    item: SavedItem,
    teamName: String?,
    onClick: () -> Unit,
    onRetry: (SavedItem) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Thumbnail(item, Modifier.size(72.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Label(item.displayTitle(), TextPrimary, 16, weight = FontWeight.SemiBold, maxLines = 2)
            Spacer(Modifier.height(3.dp))
            Label(
                item.summary?.takeIf(String::isNotBlank)
                    ?: item.sourceDomain
                    ?: item.type.replace('_', ' ').replaceFirstChar(Char::uppercase),
                TextSecondary,
                14,
                maxLines = 2,
            )
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val status = if (item.extractionStatus == "partial") "partial" else item.status
                Chip(statusLabel(status), statusColors(status))
                val attribution = listOf(item.savedBy, teamName)
                    .filterNotNull()
                    .filter(String::isNotBlank)
                    .distinct()
                    .joinToString(" · ")
                if (attribution.isNotEmpty()) Label(attribution, TextSecondary, 12, maxLines = 1)
                if (item.status == "failed") {
                    Chip("Retry", Color.White to Indigo, onClick = { onRetry(item) })
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        Icon(ChevronRightIcon, Color(0xFFC7C7CC), Modifier.size(15.dp))
    }
}

@Composable
private fun EmptyState(title: String, message: String, action: String?, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(64.dp).clip(CircleShape).background(Indigo.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LibraryIcon, Indigo, Modifier.size(28.dp))
        }
        Spacer(Modifier.height(14.dp))
        Label(title, TextPrimary, 17, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Label(message, TextSecondary, 13)
        if (action != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onAction) { Label(action, Indigo, 14, weight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun LibraryScreen(
    items: List<SavedItem>,
    signedIn: Boolean,
    teamName: String?,
    loading: Boolean,
    error: String?,
    notice: String?,
    statusFilter: String?,
    onFilterChange: (String?) -> Unit,
    bottomSpace: Dp,
    onOpenProfile: () -> Unit,
    onOpenSignIn: () -> Unit,
    onRefresh: () -> Unit,
    onRetry: (SavedItem) -> Unit,
    onUnavailable: (String) -> Unit,
) {
    var filterOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize().background(Color.White).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                ToolbarButton(onClick = { filterOpen = true }) { Icon(FilterIcon, Indigo, Modifier.size(22.dp)) }
                DropdownMenu(expanded = filterOpen, onDismissRequest = { filterOpen = false }) {
                    listOf<String?>(null, "ready", "processing", "queued", "failed").forEach { status ->
                        DropdownMenuItem(
                            text = { Label(if (status == null) "All items" else statusLabel(status), TextPrimary, 14) },
                            onClick = {
                                onFilterChange(status)
                                filterOpen = false
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            ProfileButton(onOpenProfile)
        }
        ScreenTitle("Library")
        Spacer(Modifier.height(14.dp))
        when {
            signedIn && loading && items.isEmpty() -> Box(
                modifier = Modifier.fillMaxWidth().padding(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = Indigo)
            }
            items.isEmpty() -> EmptyState(
                title = if (signedIn) "No saved items yet" else "Nothing here yet",
                message = if (signedIn) {
                    "Save a link or a note and it will show up here."
                } else {
                    "Clear the filter to see your items."
                },
                action = if (signedIn) "Refresh" else null,
                onAction = onRefresh,
                modifier = Modifier.weight(1f),
            )
            else -> LazyColumn(
                modifier = Modifier.weight(1f).navigationBarsPadding(),
                contentPadding = PaddingValues(top = 2.dp, bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    LibraryItemRow(
                        item = item,
                        teamName = teamName,
                        onClick = { openItem(context, item, onUnavailable) },
                        onRetry = onRetry,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchScreen(
    signedIn: Boolean,
    items: List<SavedItem>,
    query: String,
    onQueryChange: (String) -> Unit,
    mode: SearchMode,
    onModeChange: (SearchMode) -> Unit,
    types: Set<SearchItemType>,
    onTypesChange: (Set<SearchItemType>) -> Unit,
    matches: List<SearchMatch>?,
    searching: Boolean,
    error: String?,
    bottomSpace: Dp,
    onUnavailable: (String) -> Unit,
) {
    val context = LocalContext.current
    val trimmed = query.trim()
    val localResults = remember(trimmed, items, signedIn) {
        if (signedIn || trimmed.isEmpty()) {
            emptyList()
        } else {
            items.filter { item ->
                val haystack = listOfNotNull(item.title, item.sourceDomain, item.url, item.summary).joinToString(" ")
                haystack.contains(trimmed, ignoreCase = true)
            }
        }
    }
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        Spacer(Modifier.height(56.dp))
        ScreenTitle("Search")
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(SearchIcon, Placeholder, Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Field(
                query,
                { onQueryChange(it.take(500)) },
                "e.g. how do I set up Tailwind",
                contentPadding = PaddingValues(start = 0.dp, end = 16.dp, top = 13.dp, bottom = 13.dp),
            )
        }
        if (signedIn) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchMode.values().forEach { option ->
                    SearchFilterChip(option.label, selected = mode == option, onClick = { onModeChange(option) })
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchItemType.values().forEach { option ->
                    SearchFilterChip(
                        option.label,
                        selected = option in types,
                        onClick = {
                            onTypesChange(if (option in types) types - option else types + option)
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        error?.let {
            Notice(it, Danger)
            Spacer(Modifier.height(12.dp))
        }
        when {
            searching -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = Indigo)
            }
            trimmed.isEmpty() -> EmptyState(
                title = "Search your library",
                message = if (signedIn) {
                    "Search every saved item by meaning and by keywords."
                } else {
                    "Sign in to search your team's items by meaning and keywords."
                },
                action = null,
                onAction = {},
                modifier = Modifier.weight(1f),
            )
            signedIn && matches.isNullOrEmpty() -> EmptyState(
                title = "No matches",
                message = "Nothing in your team's library matches \u201C$trimmed\u201D.",
                action = null,
                onAction = {},
                modifier = Modifier.weight(1f),
            )
            !signedIn && localResults.isEmpty() -> EmptyState(
                title = "No matches",
                message = "Nothing in this list contains \u201C$trimmed\u201D.",
                action = null,
                onAction = {},
                modifier = Modifier.weight(1f),
            )
            signedIn -> LazyColumn(
                modifier = Modifier.weight(1f).navigationBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(matches.orEmpty(), key = { it.item.id }) { match ->
                    val snippet = match.snippet.takeIf(String::isNotBlank)
                    SearchResultRow(
                        item = match.item,
                        snippet = snippet ?: match.item.sourceDomain.orEmpty(),
                        kind = listOf(searchItemTypeLabel(match.item.type), match.item.sourceDomain, match.kind)
                            .filterNotNull()
                            .filter(String::isNotBlank)
                            .joinToString(" · "),
                        onClick = { openItem(context, match.item, onUnavailable) },
                    )
                }
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f).navigationBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(localResults, key = { it.id }) { item ->
                    SearchResultRow(
                        item = item,
                        snippet = item.summary ?: item.sourceDomain ?: item.url.orEmpty(),
                        kind = listOf(searchItemTypeLabel(item.type), item.sourceDomain)
                            .filterNotNull()
                            .filter(String::isNotBlank)
                            .joinToString(" · "),
                        onClick = { openItem(context, item, onUnavailable) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) Indigo else Color.White)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(label, if (selected) Color.White else TextSecondary, 13, weight = FontWeight.Medium, maxLines = 1)
    }
}

private fun searchItemTypeLabel(type: String): String =
    SearchItemType.values().firstOrNull { it.apiValue == type }?.label
        ?: type.replace('_', ' ').replaceFirstChar(Char::uppercase)

@Composable
private fun SaveScreen(
    draft: SaveDraft,
    onDraftChange: (SaveDraft) -> Unit,
    signedIn: Boolean,
    busy: Boolean,
    error: String?,
    notice: String?,
    bottomSpace: Dp,
    onSubmit: () -> Unit,
    onUnavailable: (String) -> Unit,
) {
    var typeHint by remember { mutableStateOf(if (draft.typeHint == "skill") "Skill" else "Unknown") }
    var typeMenu by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = bottomSpace),
    ) {
        Spacer(Modifier.height(56.dp))
        ScreenTitle("Save")
        Spacer(Modifier.height(20.dp))
        error?.let {
            Notice(it, Danger)
            Spacer(Modifier.height(12.dp))
        }
        notice?.let {
            Notice(it, Success)
            Spacer(Modifier.height(12.dp))
        }
        SectionLabel("Link or text")
        Spacer(Modifier.height(8.dp))
        FormCard {
            Field(draft.url, { onDraftChange(draft.copy(url = it)) }, "Paste a URL", keyboard = KeyboardType.Uri)
            Divider()
            Field(draft.text, { onDraftChange(draft.copy(text = it)) }, "Or paste text", minLines = 3)
        }
        Spacer(Modifier.height(24.dp))
        SectionLabel("Details")
        Spacer(Modifier.height(8.dp))
        FormCard {
            Field(draft.note, { onDraftChange(draft.copy(note = it)) }, "Note (optional)")
            Divider()
            Field(draft.tags, { onDraftChange(draft.copy(tags = it)) }, "Tags, separated by commas")
            Divider()
            Box {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { typeMenu = true }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label("Type hint", TextPrimary, 15, modifier = Modifier.weight(1f))
                    Label(typeHint, Indigo, 15)
                    Spacer(Modifier.width(4.dp))
                    Icon(UpDownIcon, Indigo, Modifier.size(15.dp))
                }
                DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                    listOf("Unknown", "Link", "Note", "Skill").forEach { option ->
                        DropdownMenuItem(
                            text = { Label(option, TextPrimary, 14) },
                            onClick = {
                                typeHint = option
                                // Only Skill changes processing (skill files are split by heading); Link/Note follow from URL vs text.
                                onDraftChange(draft.copy(typeHint = if (option == "Skill") "skill" else "unknown"))
                                typeMenu = false
                            },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        SectionLabel("Files and images")
        Spacer(Modifier.height(8.dp))
        FormCard {
            FileRow(FileIcon, "Choose a PDF or Markdown file") { onUnavailable("File uploads") }
            Spacer(Modifier.height(6.dp))
            FileRow(PhotoIcon, "Choose an image") { onUnavailable("Image uploads") }
        }
        Spacer(Modifier.height(22.dp))
        if (draft.canSave) {
            PrimaryButton(
                text = if (signedIn) "Save to team" else "Sign in to save",
                enabled = !busy,
                onClick = onSubmit,
                busy = busy,
            )
        }
    }
}

@Composable
private fun FileRow(icon: IconDrawing, text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, Indigo, Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Label(text, Indigo, 15)
    }
}

@Composable
private fun CollectionsScreen(onUnavailable: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        Spacer(Modifier.height(56.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScreenTitle("Collections")
            Spacer(Modifier.weight(1f))
            ToolbarButton(onClick = { onUnavailable("Create collection") }) {
                Icon(PlusCircleIcon, Indigo, Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        EmptyState(
            title = "No collections yet",
            message = "Create a collection to organize saved items.",
            action = null,
            onAction = {},
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MapScreen(
    signedIn: Boolean,
    webMapUrl: String?,
    map: TeamMap?,
    loading: Boolean,
    error: String?,
    selectedMapPoint: MapPoint?,
    onRefresh: () -> Unit,
    onSelectPoint: (MapPoint?) -> Unit,
    bottomSpace: Dp,
) {
    var webMapError by remember(webMapUrl) { mutableStateOf<String?>(null) }
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        Spacer(Modifier.height(56.dp))
        ScreenTitle("Map")
        Spacer(Modifier.height(14.dp))
        if (!signedIn) {
            EmptyState(
                title = "Team memory map",
                message = "Sign in to see how your team's saved items cluster together.",
                action = null,
                onAction = {},
                modifier = Modifier.weight(1f),
            )
        } else if (webMapUrl != null && webMapError == null) {
            // The same 3D map as the web app (three.js), loaded from the web app next to the API.
            WebMap(
                url = webMapUrl,
                onUnavailable = { webMapError = it },
                modifier = Modifier
                    .weight(1f)
                    .navigationBarsPadding()
                    .padding(bottom = bottomSpace),
            )
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = bottomSpace),
            ) {
                webMapError?.let {
                    Notice("The 3D map needs the HyperMind web app on port 3000 ($it). Showing the simple map.", TextSecondary)
                    Spacer(Modifier.height(10.dp))
                }
                TeamMapScreen(
                    data = map,
                    loading = loading,
                    error = error,
                    selectedPoint = selectedMapPoint,
                    onRefresh = onRefresh,
                    onSelectPoint = onSelectPoint,
                )
            }
        }
    }
}

@Composable
internal fun SignInSheet(
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    error: String?,
    busy: Boolean,
    connectionHint: String,
    onSignIn: () -> Unit,
    onClose: () -> Unit,
    showCloseButton: Boolean = true,
    initialConnection: Boolean = false,
) {
    SystemBarIcons(darkIcons = true)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .statusBarsPadding()
            .imePadding(),
    ) {
        if (showCloseButton) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolbarButton(onClick = onClose) { Icon(XIcon, TextPrimary, Modifier.size(20.dp)) }
            }
        } else {
            Spacer(Modifier.height(12.dp))
        }
        if (initialConnection) {
            ScreenTitle("HyperMind")
            Label(
                "Connect to your HyperMind API using its address and your email and password.",
                TextSecondary,
                15,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        } else {
            ScreenTitle("Sign in")
        }
        Spacer(Modifier.height(20.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            SectionLabel("Account")
            Spacer(Modifier.height(8.dp))
            FormCard {
                Field(baseUrl, onBaseUrlChange, "API address", keyboard = KeyboardType.Uri)
                Divider()
                Field(email, onEmailChange, "Email", keyboard = KeyboardType.Email)
                Divider()
                Field(password, onPasswordChange, "Password", password = true)
            }
            Spacer(Modifier.height(14.dp))
            Label(connectionHint, TextSecondary, 13, modifier = Modifier.padding(horizontal = 16.dp))
            error?.let {
                Spacer(Modifier.height(12.dp))
                Notice(it, Danger)
            }
            Spacer(Modifier.height(20.dp))
            PrimaryButton(text = "Sign in", enabled = !busy, onClick = onSignIn, busy = busy)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun ProfileDialog(
    signedIn: Boolean,
    displayName: String,
    team: Team?,
    teams: List<Team>,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onTeamChange: (Team) -> Unit,
    onDismiss: () -> Unit,
) {
    var teamMenu by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Label("Account", TextPrimary, 20, weight = FontWeight.Bold) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(44.dp).clip(CircleShape).background(Indigo.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Label(if (signedIn) displayName.take(1).uppercase() else "?", Indigo, 18, weight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Label(if (signedIn) displayName else "Not signed in", TextPrimary, 16, weight = FontWeight.SemiBold)
                        Label(
                            if (signedIn && team != null) "Team \u00B7 ${team.name}" else "Sign in to load your team's items.",
                            TextSecondary,
                            13,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (signedIn && teams.size > 1) {
                    Box {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { teamMenu = true }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(CollectionsIcon, Indigo, Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Label("Team", TextPrimary, 15, modifier = Modifier.weight(1f))
                            Label(team?.name.orEmpty(), Indigo, 15)
                            Spacer(Modifier.width(4.dp))
                            Icon(ChevronDownIcon, Indigo, Modifier.size(15.dp))
                        }
                        DropdownMenu(expanded = teamMenu, onDismissRequest = { teamMenu = false }) {
                            teams.forEach { option ->
                                DropdownMenuItem(
                                    text = { Label(option.name, TextPrimary, 14) },
                                    onClick = {
                                        onTeamChange(option)
                                        teamMenu = false
                                    },
                                )
                            }
                        }
                    }
                }
                if (signedIn) {
                    Spacer(Modifier.height(4.dp))
                    DialogRow(XIcon, "Sign out", null, Danger, onSignOut)
                }
            }
        },
        confirmButton = {
            if (!signedIn) TextButton(onClick = onSignIn) { Label("Sign in", Indigo, 15, weight = FontWeight.SemiBold) }
        },
        containerColor = Color.White,
        shape = RoundedCornerShape(24.dp),
    )
}

@Composable
private fun DialogRow(icon: IconDrawing, title: String, subtitle: String?, color: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, color, Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Label(title, color, 15)
            if (subtitle != null) Label(subtitle, TextSecondary, 12)
        }
    }
}
