package dev.hypermind.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.hypot

private val MapInk = Color(0xFF202522)
private val MapMuted = Color(0xFF727A74)
private val MapGrid = Color(0xFFD8DAD5)
private val MapBackground = Color(0xFFFAF7F0)
private val ClusterPalette = listOf(
    Color(0xFF2460AD), Color(0xFF0098A8), Color(0xFF269FE0),
    Color(0xFF5576C8), Color(0xFF008577), Color(0xFF7867B5),
)

@Composable
fun TeamMapScreen(
    data: TeamMap?,
    loading: Boolean,
    error: String?,
    selectedPoint: MapPoint?,
    onRefresh: () -> Unit,
    onSelectPoint: (MapPoint?) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("VECTOR MAP", color = MapMuted, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text("Team memory", color = MapInk, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(onClick = onRefresh, enabled = !loading) { Text("Refresh") }
        }
        Text(
            "Related saved items sit near one another. Tap any point to inspect its item.",
            color = MapMuted,
            style = MaterialTheme.typography.bodyMedium,
        )

        when {
            loading && data == null -> Box(
                modifier = Modifier.fillMaxWidth().height(260.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            error != null -> {
                VectorPlanePreview(Modifier.fillMaxWidth().height(240.dp))
                MapMessageCard(
                    title = "Waiting for map data",
                    message = error,
                    action = "Try again",
                    onAction = onRefresh,
                )
            }
            data != null && data.points.isNotEmpty() -> {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MapBackground),
                ) {
                    EmbeddingPlot(
                        data = data,
                        modifier = Modifier.fillMaxWidth().height(330.dp).padding(10.dp),
                        onSelectPoint = onSelectPoint,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MapMetric("${data.points.size}", "mapped items")
                    MapMetric("${data.clusters.size}", "clusters")
                    if (data.pendingCount > 0) MapMetric("${data.pendingCount}", "waiting for map")
                }
                if (data.clusters.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("TOPIC CLUSTERS", color = MapMuted, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        data.clusters.take(8).forEachIndexed { index, cluster ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Surface(
                                    modifier = Modifier.size(12.dp),
                                    shape = RoundedCornerShape(50),
                                    color = ClusterPalette[index % ClusterPalette.size],
                                ) { }
                                Text(cluster.label, color = MapInk, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text("${cluster.size}", color = MapMuted, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                selectedPoint?.let { point ->
                    val cluster = data.clusters.firstOrNull { it.id == point.clusterId }
                    MapMessageCard(
                        title = point.title ?: point.type.replace('_', ' '),
                        message = buildString {
                            append(point.type.replace('_', ' ').uppercase())
                            if (cluster != null) append(" · ${cluster.label}")
                        },
                        action = "Close",
                        onAction = { onSelectPoint(null) },
                    )
                }
                if (data.pendingCount > 0) {
                    Text(
                        "${data.pendingCount} recent item(s) are waiting for vector coordinates.",
                        color = MapMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            data != null && data.pendingCount > 0 -> MapMessageCard(
                title = "Your map is being prepared",
                message = "${data.pendingCount} team item(s) are waiting for vector coordinates. Refresh later to see them here.",
                action = "Refresh",
                onAction = onRefresh,
            )
            else -> {
                VectorPlanePreview(Modifier.fillMaxWidth().height(240.dp))
                MapMessageCard(
                    title = "No vector map yet",
                    message = "The backend has not created a map layout for this team.",
                    action = "Refresh",
                    onAction = onRefresh,
                )
            }
        }
        Text("This is a 2D projection of team item vectors.", color = MapMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun VectorPlanePreview(modifier: Modifier = Modifier) {
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MapBackground)) {
        Canvas(modifier = modifier.padding(10.dp)) {
            val left = 24.dp.toPx()
            val right = size.width - 24.dp.toPx()
            val top = 16.dp.toPx()
            val bottom = size.height - 16.dp.toPx()
            val centerX = (left + right) / 2f
            val centerY = (top + bottom) / 2f
            val axisX = (right - left) * 0.43f
            val axisY = (bottom - top) * 0.23f
            fun project(x: Float, y: Float) = Offset(
                centerX + (x - y) * axisX,
                centerY + (x + y - 1f) * axisY,
            )
            for (index in 0..5) {
                val fraction = index / 5f
                drawLine(MapGrid, project(fraction, 0f), project(fraction, 1f), 1.dp.toPx())
                drawLine(MapGrid, project(0f, fraction), project(1f, fraction), 1.dp.toPx())
            }
            drawLine(MapInk, project(0f, 0f), project(1f, 0f), 2.dp.toPx())
            drawLine(MapInk, project(0f, 0f), project(0f, 1f), 2.dp.toPx())
        }
    }
}

@Composable
private fun EmbeddingPlot(data: TeamMap, modifier: Modifier, onSelectPoint: (MapPoint?) -> Unit) {
    val points = data.points
    val minX = points.minOf { it.x }
    val maxX = points.maxOf { it.x }
    val minY = points.minOf { it.y }
    val maxY = points.maxOf { it.y }
    val rangeX = (maxX - minX).takeIf { it > 0.0001f } ?: 1f
    val rangeY = (maxY - minY).takeIf { it > 0.0001f } ?: 1f
    Canvas(
        modifier = modifier.pointerInput(points) {
            detectTapGestures { tap ->
                val left = 34.dp.toPx()
                val top = 22.dp.toPx()
                val right = size.width - 20.dp.toPx()
                val bottom = size.height - 30.dp.toPx()
                val nearest = points.minByOrNull { point ->
                    val position = projectPoint(point, minX, rangeX, minY, rangeY, left, top, right, bottom)
                    hypot(position.x - tap.x, position.y - tap.y)
                }
                val position = nearest?.let { projectPoint(it, minX, rangeX, minY, rangeY, left, top, right, bottom) }
                if (nearest != null && position != null && hypot(position.x - tap.x, position.y - tap.y) <= 28.dp.toPx()) {
                    onSelectPoint(nearest)
                } else {
                    onSelectPoint(null)
                }
            }
        },
    ) {
        val left = 34.dp.toPx()
        val top = 22.dp.toPx()
        val right = size.width - 20.dp.toPx()
        val bottom = size.height - 30.dp.toPx()
        // Draw a perspective 2D projection plane. The API returns x/y coordinates,
        // so this keeps the familiar vector-space look without inventing a third axis.
        val centerX = (left + right) / 2f
        val centerY = (top + bottom) / 2f
        val axisX = (right - left) * 0.43f
        val axisY = (bottom - top) * 0.23f
        fun project(nx: Float, ny: Float) = Offset(
            x = centerX + (nx - ny) * axisX,
            y = centerY + (nx + ny - 1f) * axisY,
        )
        for (index in 0..5) {
            val fraction = index / 5f
            drawLine(MapGrid, project(fraction, 0f), project(fraction, 1f), strokeWidth = 1.dp.toPx())
            drawLine(MapGrid, project(0f, fraction), project(1f, fraction), strokeWidth = 1.dp.toPx())
        }
        drawLine(MapInk, project(0f, 0f), project(1f, 0f), strokeWidth = 2.dp.toPx())
        drawLine(MapInk, project(0f, 0f), project(0f, 1f), strokeWidth = 2.dp.toPx())

        points.forEach { point ->
            val nx = ((point.x - minX) / rangeX).coerceIn(0f, 1f)
            val ny = ((point.y - minY) / rangeY).coerceIn(0f, 1f)
            val location = project(nx, ny)
            val clusterIndex = point.clusterId?.let { id -> data.clusters.indexOfFirst { it.id == id } } ?: -1
            val color = if (clusterIndex < 0) Color(0xFF8C9290) else ClusterPalette[clusterIndex % ClusterPalette.size]
            drawCircle(color = color, radius = 6.dp.toPx(), center = location)
        }
    }
}

private fun projectPoint(
    point: MapPoint,
    minX: Float,
    rangeX: Float,
    minY: Float,
    rangeY: Float,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
): Offset {
    val nx = ((point.x - minX) / rangeX).coerceIn(0f, 1f)
    val ny = ((point.y - minY) / rangeY).coerceIn(0f, 1f)
    val centerX = (left + right) / 2f
    val centerY = (top + bottom) / 2f
    val axisX = (right - left) * 0.43f
    val axisY = (bottom - top) * 0.23f
    return Offset(
        x = centerX + (nx - ny) * axisX,
        y = centerY + (nx + ny - 1f) * axisY,
    )
}

@Composable
private fun MapMetric(value: String, label: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = Color.White) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(value, color = MapInk, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(label, color = MapMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MapMessageCard(title: String, message: String, action: String, onAction: () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
            Text(title, color = MapInk, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(message, color = MapMuted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Button(onClick = onAction) { Text(action) }
        }
    }
}
