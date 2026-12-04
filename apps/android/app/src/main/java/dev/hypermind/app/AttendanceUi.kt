package dev.hypermind.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Blue = Color(0xFF1467C8)
private val BlueLight = Color(0xFF5AB6F4)
private val PaleBlue = Color(0xFFE8F6FD)
private val PaleChipBlue = Color(0xFFE4F2FB)
private val Ink = Color(0xFF1F242B)
private val BodyText = Color(0xFF4A515B)
private val Muted = Color(0xFF8A919B)
private val NavIdle = Color(0xFF9AA3AE)
private val Sheet = Color(0xFFF5FAFD)
private val Line = Color(0xFFE3E8EC)
private val Green = Color(0xFF1F9D43)
private val PaleGreen = Color(0xFFE6F8EC)
private val Red = Color(0xFFE3313E)
private val PaleRed = Color(0xFFFDE8ED)
private val Hair = Color(0xFF2B2622)
private val Skin = Color(0xFFF2C9A8)

private val DemoColors = lightColorScheme(
    primary = Blue,
    onPrimary = Color.White,
    surface = Color.White,
    onSurface = Ink,
    background = Color.White,
    onBackground = Ink,
)

internal typealias IconDrawing = DrawScope.(Color) -> Unit

internal val IconStroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)

internal fun linePath(vararg points: Pair<Float, Float>, close: Boolean = false): Path = Path().apply {
    moveTo(points[0].first, points[0].second)
    for (index in 1 until points.size) lineTo(points[index].first, points[index].second)
    if (close) close()
}

internal fun DrawScope.line(color: Color, vararg points: Pair<Float, Float>, close: Boolean = false) {
    drawPath(linePath(*points, close = close), color, style = IconStroke)
}

internal fun DrawScope.ring(color: Color, x: Float, y: Float, radius: Float) {
    drawCircle(color, radius, Offset(x, y), style = IconStroke)
}

internal fun DrawScope.arc(color: Color, left: Float, top: Float, size: Float, startAngle: Float, sweepAngle: Float) {
    drawArc(color, startAngle, sweepAngle, false, Offset(left, top), Size(size, size), style = IconStroke)
}

internal fun DrawScope.box(color: Color, left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
    drawRoundRect(color, Offset(left, top), Size(right - left, bottom - top), CornerRadius(radius, radius), style = IconStroke)
}

internal fun DrawScope.dot(color: Color, x: Float, y: Float, radius: Float = 0.95f) {
    drawCircle(color, radius, Offset(x, y))
}

private val ArrowBackIcon: IconDrawing = { color ->
    line(color, 20f to 12f, 4f to 12f)
    line(color, 10f to 18f, 4f to 12f, 10f to 6f)
}

private val DownloadIcon: IconDrawing = { color ->
    line(color, 12f to 4f, 12f to 14.5f)
    line(color, 7.5f to 10f, 12f to 14.5f, 16.5f to 10f)
    line(color, 5f to 19.5f, 19f to 19.5f)
}

private val BellIcon: IconDrawing = { color ->
    val bell = Path().apply {
        moveTo(6f, 16.5f)
        lineTo(6f, 11f)
        arcTo(Rect(6f, 5f, 18f, 17f), 180f, 180f, false)
        lineTo(18f, 16.5f)
        lineTo(19.5f, 18.5f)
        lineTo(4.5f, 18.5f)
        close()
    }
    drawPath(bell, color)
    drawArc(color, 15f, 150f, true, Offset(9f, 16f), Size(6f, 5f))
}

private val HomeIcon: IconDrawing = { color ->
    line(color, 3.5f to 11f, 12f to 4f, 20.5f to 11f)
    line(color, 5.5f to 9.5f, 5.5f to 20f, 18.5f to 20f, 18.5f to 9.5f)
    line(color, 10f to 20f, 10f to 15f, 14f to 15f, 14f to 20f)
}

private val ClassesIcon: IconDrawing = { color ->
    box(color, 5f, 3.5f, 19f, 20.5f, 2.5f)
    line(color, 9f to 3.5f, 9f to 20.5f)
    line(color, 12f to 9f, 16f to 9f)
    line(color, 12f to 13f, 16f to 13f)
}

internal val AttendanceIcon: IconDrawing = { color ->
    box(color, 5f, 4.5f, 19f, 21f, 2.5f)
    box(color, 9f, 2.5f, 15f, 6.5f, 1.5f)
    line(color, 8.5f to 13.5f, 11f to 16f, 15.5f to 10.5f)
}

private val ReportsIcon: IconDrawing = { color ->
    line(color, 7f to 3f, 14f to 3f, 18f to 7f, 18f to 21f, 7f to 21f, close = true)
    line(color, 14f to 3f, 14f to 7f, 18f to 7f)
    line(color, 9.5f to 12.5f, 15.5f to 12.5f)
    line(color, 9.5f to 16f, 15.5f to 16f)
}

private val CheckIcon: IconDrawing = { color -> line(color, 5f to 12.5f, 9.5f to 17f, 19f to 7.5f) }

private val CloseIcon: IconDrawing = { color ->
    line(color, 6.5f to 6.5f, 17.5f to 17.5f)
    line(color, 17.5f to 6.5f, 6.5f to 17.5f)
}

private val ClockIcon: IconDrawing = { color ->
    ring(color, 12f, 12f, 8.5f)
    line(color, 12f to 7.5f, 12f to 12f, 15f to 13.5f)
}

private val HalfDayIcon: IconDrawing = { color ->
    drawArc(color, 90f, 180f, true, Offset(3.5f, 3.5f), Size(17f, 17f))
    ring(color, 12f, 12f, 8.5f)
}

private val ChevronDownIcon: IconDrawing = { color -> line(color, 7f to 10f, 12f to 15f, 17f to 10f) }

private val TrendUpIcon: IconDrawing = { color ->
    line(color, 4.5f to 17.5f, 10.5f to 11.5f, 14f to 15f, 19.5f to 9.5f)
    line(color, 14.5f to 9.5f, 19.5f to 9.5f, 19.5f to 14.5f)
}

private val WifiIcon: IconDrawing = { color ->
    arc(color, 8.8f, 10.8f, 6.4f, 225f, 90f)
    arc(color, 5.2f, 7.2f, 13.6f, 225f, 90f)
    arc(color, 1.6f, 3.6f, 20.8f, 225f, 90f)
    dot(color, 12f, 15.6f, 1.3f)
}

private val WifiOffIcon: IconDrawing = { color ->
    arc(color, 8.8f, 10.8f, 6.4f, 225f, 90f)
    dot(color, 12f, 15.6f, 1.3f)
    line(color, 4f to 4f, 20f to 20f)
}

private val DashIcon: IconDrawing = { color -> line(color, 6f to 12f, 18f to 12f) }

private val HomeworkIcon: IconDrawing = { color ->
    line(color, 12f to 6.5f, 12f to 19.5f)
    line(color, 12f to 6.5f, 9f to 5f, 4f to 5f, 4f to 17.5f, 9f to 17.5f, 12f to 19.5f)
    line(color, 12f to 6.5f, 15f to 5f, 20f to 5f, 20f to 17.5f, 15f to 17.5f, 12f to 19.5f)
    line(color, 6.5f to 9.5f, 9.5f to 10.5f)
    line(color, 6.5f to 13f, 9.5f to 14f)
    line(color, 14.5f to 10.5f, 17.5f to 9.5f)
    line(color, 14.5f to 14f, 17.5f to 13f)
}

private val TimetableIcon: IconDrawing = { color ->
    box(color, 4f, 5f, 20f, 20f, 2.5f)
    line(color, 4f to 9.5f, 20f to 9.5f)
    line(color, 8f to 3f, 8f to 6.5f)
    line(color, 16f to 3f, 16f to 6.5f)
    dot(color, 8f, 13f)
    dot(color, 12f, 13f)
    dot(color, 16f, 13f)
    dot(color, 8f, 16.5f)
    dot(color, 12f, 16.5f)
}

private val StudentsIcon: IconDrawing = { color ->
    ring(color, 12f, 7.5f, 3.6f)
    line(color, 5f to 20.5f, 5f to 19.5f)
    drawArc(color, 180f, 180f, false, Offset(5f, 13.5f), Size(14f, 12f), style = IconStroke)
    line(color, 19f to 19.5f, 19f to 20.5f)
}

private data class Learner(val roll: Int, val name: String)

private val demoLearners: List<Learner> = listOf(
    Learner(1, "Aarav Shah"),
    Learner(2, "Ananya Patel"),
    Learner(3, "Ishaan Mehta"),
    Learner(4, "Mira Desai"),
    Learner(5, "Rohan Joshi"),
    Learner(6, "Priya Nair"),
    Learner(7, "Arjun Verma"),
    Learner(8, "Diya Kapoor"),
    Learner(9, "Vihaan Shah"),
    Learner(10, "Anika Trivedi"),
    Learner(11, "Kabir Malhotra"),
    Learner(12, "Sara Iyer"),
    Learner(13, "Dhruv Pandya"),
    Learner(14, "Navya Reddy"),
    Learner(15, "Advait Kulkarni"),
    Learner(16, "Myra Chauhan"),
    Learner(17, "Rehan Qureshi"),
    Learner(18, "Ishita Bose"),
    Learner(19, "Yash Thakkar"),
    Learner(20, "Aanya Saxena"),
    Learner(21, "Vivaan Bhatt"),
    Learner(22, "Meera Krishnan"),
    Learner(23, "Shaan Rathod"),
    Learner(24, "Kiara D'Souza"),
    Learner(25, "Ayaan Merchant"),
    Learner(26, "Pari Vyas"),
    Learner(27, "Krish Sanghvi"),
    Learner(28, "Tara Menon"),
    Learner(29, "Aarush Dave"),
    Learner(30, "Sana Fernandes"),
    Learner(31, "Atharv Gawde"),
    Learner(32, "Riya Panchal"),
    Learner(33, "Zoya Ansari"),
    Learner(34, "Khushi Shroff"),
    Learner(35, "Parth Parikh"),
    Learner(36, "Nisha Dholakia"),
    Learner(37, "Yuvaan Sodha"),
    Learner(38, "Avni Solanki"),
    Learner(39, "Reyansh Jindal"),
    Learner(40, "Mahi Chawla"),
)

private val demoClasses = listOf("Class 5A", "Class 5B", "Class 5C", "Class 6A")

private data class SchoolDay(val month: String, val day: String, val weekday: String)

private fun <E : Enum<E>> E.shortName(): String = name.take(3).lowercase().replaceFirstChar { it.uppercaseChar() }

private fun weekAroundToday(): List<SchoolDay> {
    val today = LocalDate.now()
    return (-2..2).map { offset ->
        val date = today.plusDays(offset.toLong())
        SchoolDay(date.month.shortName(), "%02d".format(date.dayOfMonth), date.dayOfWeek.shortName())
    }
}

private enum class Role(val title: String, val description: String) {
    STUDENT("Student", "I'm a student looking to learn, connect with peers, and grow academically."),
    TEACHER("Teacher", "I'm a teacher looking to learn, connect with peers, and grow academically."),
    PARENT("Parent", "I'm a parent looking to learn, connect with peers, and grow academically."),
}

private enum class Tab(val label: String) {
    HOME("Home"),
    CLASSES("Classes"),
    ATTENDANCE("Attendance"),
    REPORTS("Reports"),
}

private enum class Mark(val label: String) {
    PRESENT("Present"),
    ABSENT("Absent"),
    LATE("Late"),
    HALF_DAY("Half Day"),
}

private enum class Connection { ONLINE, OFFLINE }

private fun Mark.accent(): Color = when (this) {
    Mark.PRESENT -> Green
    Mark.ABSENT -> Red
    Mark.LATE, Mark.HALF_DAY -> Blue
}

private fun Mark.tint(): Color = when (this) {
    Mark.PRESENT -> PaleGreen
    Mark.ABSENT -> PaleRed
    Mark.LATE, Mark.HALF_DAY -> PaleChipBlue
}

private fun Mark.drawing(): IconDrawing = when (this) {
    Mark.PRESENT -> CheckIcon
    Mark.ABSENT -> CloseIcon
    Mark.LATE -> ClockIcon
    Mark.HALF_DAY -> HalfDayIcon
}

private fun Tab.drawing(): IconDrawing = when (this) {
    Tab.HOME -> HomeIcon
    Tab.CLASSES -> ClassesIcon
    Tab.ATTENDANCE -> AttendanceIcon
    Tab.REPORTS -> ReportsIcon
}

@Composable
fun AttendanceDemoApp(onExit: (() -> Unit)? = null) {
    var role by remember { mutableStateOf<Role?>(null) }
    var tab by remember { mutableStateOf(Tab.HOME) }
    var selectedClass by remember { mutableStateOf(demoClasses.first()) }
    var selectedDay by remember { mutableIntStateOf(2) }
    val marks = remember { mutableStateMapOf<String, List<Mark?>>() }
    val connection = rememberConnection()
    var showWelcomeBack by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snacks = remember { SnackbarHostState() }
    val days = remember { weekAroundToday() }
    val todayLabel = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", Locale.ENGLISH))
    }

    var previousConnection by remember { mutableStateOf(connection) }
    LaunchedEffect(connection) {
        val reconnected = connection == Connection.ONLINE && previousConnection == Connection.OFFLINE
        previousConnection = connection
        if (reconnected) {
            showWelcomeBack = true
            delay(4_000)
        }
        showWelcomeBack = false
    }

    val dayKey = "$selectedClass#$selectedDay"
    val dayMarks = marks[dayKey] ?: emptyList<Mark?>()
    val updateMarks: (Int, Mark?) -> Unit = { index, mark ->
        marks[dayKey] = List(demoLearners.size) { position ->
            if (position == index) mark else dayMarks.getOrElse(position) { null }
        }
    }

    MaterialTheme(colorScheme = DemoColors) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.White) {
            SystemBarIcons(darkIcons = role == null || tab != Tab.HOME)
            BackHandler(enabled = tab != Tab.HOME || role != null || onExit != null) {
                when {
                    tab != Tab.HOME -> tab = Tab.HOME
                    role != null -> role = null
                    else -> onExit?.invoke()
                }
            }
            if (role == null) {
                RoleChooser(onChoose = { role = it })
            } else {
                when (tab) {
                    Tab.HOME -> DashboardScreen(
                        todayLabel = todayLabel,
                        snacks = snacks,
                        onOpenAttendance = { tab = Tab.ATTENDANCE },
                        onTabChange = { tab = it },
                        onNotAvailable = { name ->
                            scope.launch { snacks.showSnackbar("$name isn't part of this design yet.") }
                        },
                    )
                    Tab.ATTENDANCE -> AttendanceScreen(
                        days = days,
                        selectedDay = selectedDay,
                        onDaySelected = { selectedDay = it },
                        selectedClass = selectedClass,
                        onClassSelected = { selectedClass = it },
                        marks = dayMarks,
                        onMark = updateMarks,
                        onMarkAll = { marks[dayKey] = List(demoLearners.size) { Mark.PRESENT } },
                        connection = connection,
                        showWelcomeBack = showWelcomeBack,
                        onBack = { tab = Tab.HOME },
                        onTabChange = { tab = it },
                    )
                    Tab.CLASSES, Tab.REPORTS -> PlaceholderScreen(tab = tab, onTabChange = { tab = it })
                }
            }
        }
    }
}

@Composable
internal fun SystemBarIcons(darkIcons: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = view.context.activity()?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = true
        }
    }
}

private fun Context.activity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@Composable
private fun rememberConnection(): Connection {
    val context = LocalContext.current
    var connection by remember { mutableStateOf(currentConnection(context)) }
    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
            ?: return@DisposableEffect onDispose { }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                connection = Connection.ONLINE
            }

            override fun onLost(network: Network) {
                connection = Connection.OFFLINE
            }
        }
        runCatching { manager.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { manager.unregisterNetworkCallback(callback) } }
    }
    return connection
}

private fun currentConnection(context: Context): Connection {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return Connection.ONLINE
    val online = runCatching { manager.activeNetwork != null }.getOrDefault(true)
    return if (online) Connection.ONLINE else Connection.OFFLINE
}

@Composable
internal fun Label(
    text: String,
    color: Color,
    size: Int,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size.sp,
        lineHeight = (size * 1.35f).sp,
        fontWeight = weight,
        maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
    )
}

@Composable
internal fun Icon(drawing: IconDrawing, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val scale = minOf(size.width, size.height) / 24f
        withTransform({ scale(scale, scale, pivot = Offset.Zero) }) {
            drawing(color)
        }
    }
}

private fun Modifier.panel(shape: Shape = RoundedCornerShape(14.dp), color: Color = Color.White, elevation: Dp = 1.dp): Modifier =
    shadow(elevation, shape, clip = true).background(color, shape)

@Composable
private fun SolidButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Blue,
    contentColor: Color = Color.White,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(text, contentColor, 11, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun OutlineButton(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .border(1.dp, Color(0xFFC4CCD4), shape)
            .background(Color.White)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(text, Ink, 12)
    }
}

private enum class HairStyle { SHORT, LONG }

private enum class PersonDetail { NONE, STUDENT, TEACHER }

private fun DrawScope.drawPerson(hair: HairStyle, shirt: Color, detail: PersonDetail) {
    drawRoundRect(shirt, Offset(12f, 66f), Size(76f, 52f), CornerRadius(22f, 22f))
    drawRoundRect(Skin, Offset(43f, 52f), Size(14f, 18f), CornerRadius(5f, 5f))
    if (hair == HairStyle.LONG) {
        drawRoundRect(Hair, Offset(25f, 8f), Size(50f, 88f), CornerRadius(24f, 24f))
    } else {
        drawOval(Hair, Offset(29f, 7f), Size(42f, 44f))
    }
    drawOval(Skin, Offset(33f, 15f), Size(34f, 43f))
    if (hair == HairStyle.SHORT) {
        drawCircle(Skin, 3.5f, Offset(32f, 39f))
        drawCircle(Skin, 3.5f, Offset(68f, 39f))
    }
    drawCircle(Hair, 1.7f, Offset(43f, 36.5f))
    drawCircle(Hair, 1.7f, Offset(57f, 36.5f))
    drawLine(Hair, Offset(40f, 30f), Offset(45.5f, 29.5f), 1.6f, cap = StrokeCap.Round)
    drawLine(Hair, Offset(54.5f, 29.5f), Offset(60f, 30f), 1.6f, cap = StrokeCap.Round)
    drawArc(Hair, 25f, 130f, false, Offset(44.5f, 40f), Size(11f, 9f), style = Stroke(1.6f, cap = StrokeCap.Round))
    when (detail) {
        PersonDetail.STUDENT -> {
            val frame = Stroke(1.5f)
            drawCircle(Color(0xFF3B3530), 5.6f, Offset(43f, 36.5f), style = frame)
            drawCircle(Color(0xFF3B3530), 5.6f, Offset(57f, 36.5f), style = frame)
            drawLine(Color(0xFF3B3530), Offset(48.6f, 36.5f), Offset(51.4f, 36.5f), 1.5f)
            val strap = Color(0xFF3A5A85)
            drawRoundRect(strap, Offset(26f, 68f), Size(10f, 52f), CornerRadius(5f, 5f))
            drawRoundRect(strap, Offset(64f, 68f), Size(10f, 52f), CornerRadius(5f, 5f))
            drawRoundRect(Color(0xFFF2B84B), Offset(58f, 86f), Size(26f, 28f), CornerRadius(3f, 3f))
            drawRect(Color.White, Offset(60f, 88f), Size(3f, 24f))
            drawCircle(Skin, 6f, Offset(66f, 88f))
        }
        PersonDetail.TEACHER -> {
            drawPath(
                linePath(42f to 66f, 50f to 79f, 58f to 66f),
                Color(0xFFF4FBFF),
                style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawLine(Color(0xFF7FBCE6), Offset(50f, 80f), Offset(50f, 116f), 1.4f)
            drawCircle(Color(0xFF7FBCE6), 1.1f, Offset(54f, 92f))
            drawCircle(Color(0xFF7FBCE6), 1.1f, Offset(54f, 102f))
        }
        PersonDetail.NONE -> Unit
    }
}

@Composable
private fun PersonIllustration(role: Role, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val scale = size.width / 100f
        withTransform({
            translate(left = 0f, top = size.height - 112f * scale)
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            when (role) {
                Role.STUDENT -> drawPerson(HairStyle.SHORT, Color(0xFFBFE0F5), PersonDetail.STUDENT)
                Role.TEACHER -> drawPerson(HairStyle.SHORT, Color(0xFFA3D6F3), PersonDetail.TEACHER)
                Role.PARENT -> drawPerson(HairStyle.LONG, Color(0xFFD5EBF8), PersonDetail.NONE)
            }
        }
    }
}

@Composable
private fun Avatar(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.clip(CircleShape).background(Color(0xFFCFE6F8))) {
        val scale = size.width / 74f
        withTransform({
            translate(left = size.width / 2f - 50f * scale, top = size.height * 0.46f - 37f * scale)
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            drawPerson(HairStyle.SHORT, Color(0xFF2F6FB5), PersonDetail.NONE)
        }
    }
}

@Composable
private fun RoleChooser(onChoose: (Role) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp)
            .navigationBarsPadding()
            .padding(top = 24.dp, bottom = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Label("Hey! Choose", Muted, 16)
                Spacer(Modifier.height(2.dp))
                Label("Your Type", Ink, 32, weight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Avatar(Modifier.size(36.dp))
        }
        Spacer(Modifier.height(20.dp))
        Role.entries.forEach { role ->
            RoleCard(role, onClick = { onChoose(role) })
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun RoleCard(role: Role, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(152.dp)
            .shadow(2.dp, shape, clip = true)
            .background(Brush.linearGradient(listOf(Color(0xFFDCF1FD), Color(0xFFEEF9FF))), shape)
            .clickable(onClick = onClick)
            .padding(start = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(vertical = 16.dp)) {
            Label(role.title, Ink, 22, weight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Label(role.description, BodyText, 12)
        }
        PersonIllustration(role, Modifier.width(112.dp).fillMaxHeight())
    }
}

@Composable
private fun BottomNavigation(tab: Tab, onTabChange: (Tab) -> Unit) {
    Surface(color = Color.White, shadowElevation = 10.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().height(62.dp).padding(horizontal = 4.dp),
        ) {
            Tab.entries.forEach { item ->
                val color = if (item == tab) Blue else NavIdle
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight().clickable { onTabChange(item) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(item.drawing(), color, Modifier.size(22.dp))
                    Spacer(Modifier.height(3.dp))
                    Label(item.label, color, 10)
                }
            }
        }
    }
}

@Composable
private fun DashboardScreen(
    todayLabel: String,
    snacks: SnackbarHostState,
    onOpenAttendance: () -> Unit,
    onTabChange: (Tab) -> Unit,
    onNotAvailable: (String) -> Unit,
) {
    Scaffold(
        containerColor = Sheet,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snacks) },
        bottomBar = { BottomNavigation(Tab.HOME, onTabChange) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(232.dp)
                    .background(Brush.verticalGradient(listOf(Blue, BlueLight))),
            )
            Column(modifier = Modifier.fillMaxSize()) {
                DashboardHeader(Modifier.statusBarsPadding(), todayLabel) { onNotAvailable("Notifications") }
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        .background(Sheet)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp),
                ) {
                    Spacer(Modifier.height(14.dp))
                    ClassAttendanceCard(onMarkAttendance = onOpenAttendance)
                    Spacer(Modifier.height(18.dp))
                    QuickActions(onAttendance = onOpenAttendance, onNotAvailable = onNotAvailable)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SummaryCard(
                            modifier = Modifier.weight(1f),
                            title = "Today's",
                            subtitle = "Attendance",
                            value = "36/40",
                            footnote = null,
                        )
                        SummaryCard(
                            modifier = Modifier.weight(1f),
                            title = "Absent Notify",
                            subtitle = "Sent",
                            value = "4",
                            footnote = "View Status",
                            onClick = { onNotAvailable("Absent notifications") },
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    LeaveSummary(onNotAvailable)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun DashboardHeader(modifier: Modifier = Modifier, todayLabel: String, onBell: () -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(Modifier.size(46.dp).border(2.dp, Color.White, CircleShape))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Label("Hello, Rahul \uD83D\uDC4B", Color.White, 13)
            Label(todayLabel, Color.White, 15, weight = FontWeight.SemiBold)
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.22f))
                .clickable(onClick = onBell),
            contentAlignment = Alignment.Center,
        ) {
            Icon(BellIcon, Color.White, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ClassAttendanceCard(onMarkAttendance: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().panel(RoundedCornerShape(12.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Label("Class 5A \u2013 Attendance", Ink, 15, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("40 Students present ", Muted, 11)
                Label("\u00B7 4 Absent", Red, 11)
            }
        }
        Spacer(Modifier.width(8.dp))
        SolidButton("Mark Attendance", onClick = onMarkAttendance)
    }
}

@Composable
private fun QuickActions(onAttendance: () -> Unit, onNotAvailable: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        QuickAction("Attendance", AttendanceIcon, onAttendance)
        QuickAction("Homework", HomeworkIcon) { onNotAvailable("Homework") }
        QuickAction("Timetable", TimetableIcon) { onNotAvailable("Timetable") }
        QuickAction("Students", StudentsIcon) { onNotAvailable("Students") }
    }
}

@Composable
private fun QuickAction(label: String, drawing: IconDrawing, onClick: () -> Unit) {
    Column(
        modifier = Modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(54.dp).clip(CircleShape).background(PaleBlue),
            contentAlignment = Alignment.Center,
        ) {
            Icon(drawing, Ink, Modifier.size(26.dp))
        }
        Spacer(Modifier.height(6.dp))
        Label(label, Muted, 11)
    }
}

@Composable
private fun SummaryCard(
    modifier: Modifier,
    title: String,
    subtitle: String,
    value: String,
    footnote: String?,
    onClick: () -> Unit = {},
) {
    Column(modifier = modifier.panel(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Label(title, Ink, 13, weight = FontWeight.Medium)
                Label(subtitle, Muted, 11)
            }
            Icon(TrendUpIcon, Blue, Modifier.size(16.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Label(value, Ink, 18, weight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            if (footnote != null) Label(footnote, Blue, 10, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

@Composable
private fun LeaveSummary(onNotAvailable: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Leave Balance Summary", Ink, 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            SolidButton("Apply", onClick = { onNotAvailable("Applying for leave") }, color = PaleBlue, contentColor = Blue)
        }
        Spacer(Modifier.height(6.dp))
        listOf("Casual leave" to "5/12", "Sick leave" to "5/12", "Maternity leave" to "5/12").forEach { (title, balance) ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Label("$title:", Ink, 13, weight = FontWeight.Medium)
                    Label(balance, Muted, 10)
                }
                OutlineButton("View") { onNotAvailable(title) }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        }
    }
}

@Composable
private fun PlaceholderScreen(tab: Tab, onTabChange: (Tab) -> Unit) {
    Scaffold(
        containerColor = Color.White,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { BottomNavigation(tab, onTabChange) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Box(
                modifier = Modifier.fillMaxWidth().background(PaleBlue).statusBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Label(tab.label, Ink, 16, weight = FontWeight.SemiBold)
            }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier.size(64.dp).clip(CircleShape).background(PaleBlue),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(tab.drawing(), Blue, Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Label(tab.label, Ink, 17, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Label("This screen isn't part of the design yet.", Muted, 13)
                }
            }
        }
    }
}

@Composable
private fun AttendanceScreen(
    days: List<SchoolDay>,
    selectedDay: Int,
    onDaySelected: (Int) -> Unit,
    selectedClass: String,
    onClassSelected: (String) -> Unit,
    marks: List<Mark?>,
    onMark: (Int, Mark?) -> Unit,
    onMarkAll: () -> Unit,
    connection: Connection,
    showWelcomeBack: Boolean,
    onBack: () -> Unit,
    onTabChange: (Tab) -> Unit,
) {
    var showSummary by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = Color.White,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Column {
                AnimatedVisibility(
                    visible = connection == Connection.OFFLINE || showWelcomeBack,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    ConnectionBanner(offline = connection == Connection.OFFLINE)
                }
                BottomNavigation(Tab.ATTENDANCE, onTabChange)
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            WaveHeader(Modifier.fillMaxWidth().height(150.dp))
            Column(modifier = Modifier.fillMaxSize()) {
                AttendanceToolbar(
                    modifier = Modifier.statusBarsPadding(),
                    onBack = onBack,
                    onSummary = { showSummary = true },
                )
                DayStrip(days, selectedDay, onDaySelected)
                Spacer(Modifier.height(10.dp))
                ClassPicker(selectedClass, onClassSelected)
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(demoLearners.size) { index ->
                        LearnerCard(
                            learner = demoLearners[index],
                            mark = marks.getOrElse(index) { null },
                            onMark = { onMark(index, it) },
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .height(46.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Blue)
                        .clickable(onClick = onMarkAll),
                    contentAlignment = Alignment.Center,
                ) {
                    Label("MARK ALL PRESENT", Color.White, 13, weight = FontWeight.Bold)
                }
            }
        }
    }
    if (showSummary) {
        AttendanceSummaryDialog(marks, onDismiss = { showSummary = false })
    }
}

@Composable
private fun WaveHeader(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRect(PaleBlue)
        val wave = Path().apply {
            moveTo(0f, size.height * 0.66f)
            cubicTo(size.width * 0.42f, size.height * 0.72f, size.width * 0.5f, size.height * 0.2f, size.width, size.height * 0.22f)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(wave, Color.White)
    }
}

@Composable
private fun AttendanceToolbar(modifier: Modifier = Modifier, onBack: () -> Unit, onSummary: () -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(ArrowBackIcon, Ink, Modifier.size(22.dp))
        }
        Spacer(Modifier.width(4.dp))
        Label("Mark Attendance", Ink, 16, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onSummary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(DownloadIcon, Ink, Modifier.size(22.dp))
        }
    }
}

@Composable
private fun DayStrip(days: List<SchoolDay>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        days.forEachIndexed { index, day ->
            val active = index == selected
            val shape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .size(width = 54.dp, height = 70.dp)
                    .shadow(if (active) 0.dp else 1.5.dp, shape, clip = true)
                    .background(if (active) Blue else Color.White, shape)
                    .clickable { onSelect(index) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Label(day.month, if (active) Color.White else Muted, 11)
                Label(day.day, if (active) Color.White else Ink, 16, weight = FontWeight.Bold)
                Label(day.weekday, if (active) Color.White else Muted, 11)
            }
        }
    }
}

@Composable
private fun ClassPicker(selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(PaleBlue)
            .padding(10.dp),
    ) {
        Label("Select Class", Muted, 11, modifier = Modifier.padding(start = 4.dp))
        Spacer(Modifier.height(6.dp))
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White)
                    .clickable { expanded = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(selected, Ink, 13, modifier = Modifier.weight(1f))
                Icon(ChevronDownIcon, Ink, Modifier.size(18.dp))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                demoClasses.forEach { name ->
                    DropdownMenuItem(
                        text = { Label(name, Ink, 13) },
                        onClick = {
                            onSelect(name)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LearnerCard(learner: Learner, mark: Mark?, onMark: (Mark?) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().panel(RoundedCornerShape(14.dp)).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(38.dp).clip(CircleShape).background(Color(0xFFD9DDE2)))
            Spacer(Modifier.width(10.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(learner.name, BodyText, 13)
                    Label(" | Roll No: ${learner.roll}", BodyText, 13)
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(ClockIcon, Blue, Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Label("10:00 AM", Blue, 11)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Mark.entries.forEach { option ->
                StatusChip(
                    mark = option,
                    selected = mark == option,
                    onClick = { onMark(if (mark == option) null else option) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StatusChip(mark: Mark, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = mark.accent()
    Row(
        modifier = modifier
            .height(26.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) accent else mark.tint())
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(mark.drawing(), if (selected) Color.White else accent, Modifier.size(12.dp))
        Spacer(Modifier.width(3.dp))
        Label(mark.label, if (selected) Color.White else accent, 11, maxLines = 1)
    }
}

@Composable
private fun ConnectionBanner(offline: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().height(30.dp).background(if (offline) PaleRed else Color(0xFFDDF2FC)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (offline) WifiOffIcon else WifiIcon, if (offline) Red else Blue, Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Label(if (offline) "Oops! You are Offline" else "You are back!", Ink, 12)
    }
}

@Composable
private fun AttendanceSummaryDialog(marks: List<Mark?>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Label("Attendance Summary", Ink, 17, weight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Mark.entries.forEach { mark ->
                    SummaryRow(mark.label, marks.count { it == mark }.toString(), mark.drawing(), mark.accent())
                }
                SummaryRow("Not marked", marks.count { it == null }.toString(), DashIcon, Muted)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Label("Close", Blue, 14, weight = FontWeight.SemiBold) }
        },
        containerColor = Color.White,
        shape = RoundedCornerShape(18.dp),
    )
}

@Composable
private fun SummaryRow(label: String, count: String, drawing: IconDrawing, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier.size(28.dp).clip(CircleShape).background(color.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(drawing, color, Modifier.size(15.dp))
        }
        Spacer(Modifier.width(10.dp))
        Label(label, Ink, 14, modifier = Modifier.weight(1f))
        Label(count, Ink, 15, weight = FontWeight.SemiBold)
    }
}
