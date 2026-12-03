package dev.hypermind.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

private val Ink = Color(0xFF202522)
private val Muted = Color(0xFF727A74)
private val Canvas = Color(0xFFF6F7F3)
private val Green = Color(0xFF2D6A4F)

private data class LibraryItem(
    val title: String,
    val source: String,
    val kind: String,
    val savedBy: String,
    val age: String,
    val status: ItemStatus,
    val mark: String,
    val markColor: Color,
)

private enum class ItemStatus(val label: String, val color: Color, val background: Color) {
    Ready("Ready", Color(0xFF286447), Color(0xFFE4F2E9)),
    Processing("Processing", Color(0xFF8A5A14), Color(0xFFFFF0D8)),
    Partial("Partial", Color(0xFF8A5A14), Color(0xFFFFF0D8)),
    Failed("Failed", Color(0xFF9D3F38), Color(0xFFFBE8E6)),
}

private val sampleItems = listOf(
    LibraryItem(
        title = "A practical guide to clean app architecture",
        source = "developer.android.com",
        kind = "DOCS",
        savedBy = "Asha",
        age = "12 min ago",
        status = ItemStatus.Ready,
        mark = "D",
        markColor = Color(0xFFE1EDE5),
    ),
    LibraryItem(
        title = "Dark pricing page with a clear feature comparison",
        source = "Dribbble · UI reference",
        kind = "UI REFERENCE",
        savedBy = "Ravi",
        age = "1 hour ago",
        status = ItemStatus.Processing,
        mark = "✳",
        markColor = Color(0xFFEDE5F5),
    ),
    LibraryItem(
        title = "Compose navigation patterns worth keeping",
        source = "medium.com",
        kind = "ARTICLE",
        savedBy = "You",
        age = "Yesterday",
        status = ItemStatus.Partial,
        mark = "A",
        markColor = Color(0xFFF7E8D8),
    ),
    LibraryItem(
        title = "Team conventions for polished launch screens",
        source = "Saved skill file",
        kind = "SKILL",
        savedBy = "Meera",
        age = "Yesterday",
        status = ItemStatus.Ready,
        mark = "S",
        markColor = Color(0xFFE5EAF5),
    ),
    LibraryItem(
        title = "A useful reference that needs to be saved again",
        source = "example.com",
        kind = "ARTICLE",
        savedBy = "Asha",
        age = "2 days ago",
        status = ItemStatus.Failed,
        mark = "!",
        markColor = Color(0xFFF6E3E0),
    ),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HyperMindApp() }
    }
}

@Composable
fun HyperMindApp() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = Canvas) {
            LibraryScreen(items = sampleItems)
        }
    }
}

@Composable
private fun LibraryScreen(items: List<LibraryItem>) {
    Scaffold(containerColor = Canvas) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("HYPERMIND", style = MaterialTheme.typography.labelMedium, color = Green, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text("Team library", style = MaterialTheme.typography.headlineMedium, color = Ink, fontWeight = FontWeight.SemiBold)
                }
                Surface(shape = CircleShape, color = Color(0xFFE5ECE5), modifier = Modifier.size(42.dp)) {
                    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                        Text("HM", color = Green, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("A shared space for everything your team wants to remember.", color = Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(22.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AssistChip(
                    onClick = {},
                    label = { Text("All items") },
                    colors = AssistChipDefaults.assistChipColors(containerColor = Green, labelColor = Color.White),
                    border = null,
                )
                AssistChip(onClick = {}, label = { Text("Links") })
                AssistChip(onClick = {}, label = { Text("References") })
            }

            Spacer(Modifier.height(10.dp))
            Text("RECENT SAVES", style = MaterialTheme.typography.labelMedium, color = Muted, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Sample items · backend connection coming later", style = MaterialTheme.typography.bodySmall, color = Muted)
            Spacer(Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items) { item -> LibraryItemCard(item) }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun LibraryItemCard(item: LibraryItem) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Surface(
                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(15.dp)),
                color = item.markColor,
                shape = RoundedCornerShape(15.dp),
            ) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                    Text(item.mark, color = Ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(item.kind, style = MaterialTheme.typography.labelSmall, color = Green, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Ink,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(item.source, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${item.savedBy} · ${item.age}", style = MaterialTheme.typography.labelSmall, color = Muted)
                    Spacer(Modifier.weight(1f))
                    Surface(color = item.status.background, shape = RoundedCornerShape(50)) {
                        Text(
                            item.status.label,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            color = item.status.color,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HyperMindAppPreview() = HyperMindApp()
